package io.github.efrul.ozersheli.platform

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** What Moovidos answered a query, or why there is no answer. */
sealed interface TransitAnswer {
    /** The `data` object of a successful answer. */
    data class Ok(val data: JSONObject) : TransitAnswer

    /**
     * [error] is Moovidos's own (`denied`, `not_found`, `to_not_found`, `not_ready`, `rate_limited`…), or one of
     * [MoovidosApi.NOT_INSTALLED], [MoovidosApi.OLD_VERSION] and [MoovidosApi.TIMEOUT].
     */
    data class Failed(val error: String) : TransitAnswer
}

/** Public transport data from Moovidos, offline: the phone's app, or a fake in tests. */
interface TransitApi {
    /** Whether Moovidos answered before, so the user has approved the assistant there and no dialog will show. */
    val approved: Boolean

    suspend fun query(query: JSONObject): TransitAnswer
}

/**
 * Moovidos's API for other apps (its interface version 1): the query goes in an `ari.moovidos.com.action.QUERY`
 * intent, and the JSON answer comes back as an extra on a `PendingIntent` broadcast to this app, so a builtin can ask
 * without an activity of its own. The first time, Moovidos asks the user whether to give the assistant its data;
 * the answer is remembered there. Everything is on the phone, without internet.
 */
class MoovidosApi(private val context: Context) : TransitApi {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override val approved: Boolean get() = prefs.getBoolean(KEY_APPROVED, false)

    private fun installed(): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override suspend fun query(query: JSONObject): TransitAnswer {
        if (!installed()) return TransitAnswer.Failed(NOT_INSTALLED)
        // A fresh action per query: the reply can only be this query's, and the PendingIntent is never reused.
        val action = "${context.packageName}.MOOVIDOS_REPLY.${UUID.randomUUID()}"
        val reply = CompletableDeferred<String?>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                reply.complete(intent.getStringExtra(EXTRA_RESULT))
            }
        }
        // The broadcast is sent through this app's own PendingIntent, so a receiver that is not exported gets it.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            // Mutable, so that Moovidos can add the result; explicit, as Android 14 requires of a mutable one.
            val callback = PendingIntentCompat.getBroadcast(
                context,
                0,
                Intent(action).setPackage(context.packageName),
                android.app.PendingIntent.FLAG_ONE_SHOT,
                true,
            ) ?: return TransitAnswer.Failed(TIMEOUT)
            val ask = Intent(ACTION_QUERY)
                .setPackage(PACKAGE)
                .putExtra(EXTRA_QUERY, query.toString())
                .putExtra(EXTRA_REPLY, callback)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(ask)
            } catch (_: ActivityNotFoundException) {
                return TransitAnswer.Failed(OLD_VERSION)
            } catch (_: SecurityException) {
                return TransitAnswer.Failed(OLD_VERSION)
            }
            val text = withTimeoutOrNull(WAIT_MS) { reply.await() } ?: return TransitAnswer.Failed(TIMEOUT)
            return parse(text).also(::remember)
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun remember(answer: TransitAnswer) {
        when {
            answer is TransitAnswer.Ok -> prefs.edit().putBoolean(KEY_APPROVED, true).apply()

            answer is TransitAnswer.Failed && answer.error == "denied" ->
                prefs.edit().putBoolean(KEY_APPROVED, false).apply()
        }
    }

    companion object {
        const val PACKAGE = "ari.moovidos.com"
        const val ACTION_QUERY = "ari.moovidos.com.action.QUERY"
        const val EXTRA_QUERY = "query"
        const val EXTRA_REPLY = "reply"
        const val EXTRA_RESULT = "result"

        const val NOT_INSTALLED = "not_installed"

        /** Moovidos is installed but does not take queries: a version from before its API. */
        const val OLD_VERSION = "old_version"
        const val TIMEOUT = "timeout"

        /** Long enough for the user to answer Moovidos's dialog the first time. */
        private const val WAIT_MS = 45_000L
        private const val PREFS = "moovidos"
        private const val KEY_APPROVED = "approved"

        /** `{"ok":true,"data":{…}}` → [TransitAnswer.Ok]; `{"ok":false,"error":"…"}` → [TransitAnswer.Failed]. */
        fun parse(text: String?): TransitAnswer {
            val json = try {
                JSONObject(text ?: return TransitAnswer.Failed("internal"))
            } catch (_: JSONException) {
                return TransitAnswer.Failed("internal")
            }
            return if (json.optBoolean("ok")) {
                TransitAnswer.Ok(json.optJSONObject("data") ?: JSONObject())
            } else {
                TransitAnswer.Failed(json.optString("error").ifBlank { "internal" })
            }
        }
    }
}
