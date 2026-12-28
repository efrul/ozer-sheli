package io.github.efrul.ozersheli.platform

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** What an app answered a query in the inter-app contract (docs/skills-system/app-query.md), or why there is none. */
sealed interface AppAnswer {
    /** The `data` object of a successful answer. */
    data class Ok(val data: JSONObject) : AppAnswer

    /**
     * [error] is the app's own code (`denied`, `not_found`, `rate_limited`, `not_ready`, `bad_request`…), or one of
     * [AppQueryChannel.NOT_INSTALLED], [AppQueryChannel.NOT_SUPPORTED] and [AppQueryChannel.TIMEOUT].
     */
    data class Failed(val error: String) : AppAnswer
}

/** Apps that answer queries in the `ozer-app-query/1` contract: the phone's apps, or fakes in tests. */
interface AppQueries {
    /** Whether [app] answered before, so the user has approved the assistant there and no dialog will show. */
    fun approved(app: String): Boolean

    suspend fun query(app: String, query: JSONObject): AppAnswer
}

/**
 * The assistant's side of the inter-app query contract (`ozer-app-query/1`, docs/skills-system/app-query.md): the
 * query goes to the app's `<package>.action.QUERY` activity, and the JSON answer comes back as an extra on a
 * `PendingIntent` broadcast to this app, so a builtin can ask without an activity of its own. The answering app knows
 * the assistant by the `PendingIntent`'s creator, and asks the user once whether to give it its data. Everything stays
 * on the phone.
 */
class AppQueryChannel(private val context: Context) : AppQueries {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun approved(app: String): Boolean = prefs.getBoolean(app, false)

    private fun installed(app: String): Boolean = try {
        context.packageManager.getPackageInfo(app, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Whether [app] has an activity for the contract's action: a version that answers queries. */
    private fun answers(app: String): Boolean = context.packageManager
        .queryIntentActivities(Intent(action(app)).setPackage(app), PackageManager.MATCH_DEFAULT_ONLY)
        .isNotEmpty()

    override suspend fun query(app: String, query: JSONObject): AppAnswer {
        if (!installed(app)) return AppAnswer.Failed(NOT_INSTALLED)
        if (!answers(app)) return AppAnswer.Failed(NOT_SUPPORTED)
        // A fresh action per query: the reply can only be this query's, and the PendingIntent is never reused.
        val action = "${context.packageName}.QUERY_REPLY.${UUID.randomUUID()}"
        val reply = CompletableDeferred<String?>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                reply.complete(intent.getStringExtra(EXTRA_RESULT))
            }
        }
        // The broadcast is sent through this app's own PendingIntent, so a receiver that is not exported gets it.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val window = OtherWindow(context.applicationContext as? Application)
        try {
            // Mutable, so that the app can add the result; explicit, as Android 14 requires of a mutable one.
            val callback = PendingIntentCompat.getBroadcast(
                context,
                0,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_ONE_SHOT,
                true,
            ) ?: return AppAnswer.Failed(TIMEOUT)
            val ask = Intent(action(app))
                .setPackage(app)
                .putExtra(EXTRA_QUERY, query.toString())
                .putExtra(EXTRA_REPLY, callback)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(ask)
            } catch (_: ActivityNotFoundException) {
                return AppAnswer.Failed(NOT_SUPPORTED)
            } catch (_: SecurityException) {
                return AppAnswer.Failed(NOT_SUPPORTED)
            }
            val text = withTimeoutOrNull(WAIT_MS) {
                val closed = launch { window.closed() }
                select<String?> {
                    reply.onAwait { it }
                    closed.onJoin { null }
                }.also { closed.cancel() }
            } ?: return AppAnswer.Failed(TIMEOUT)
            return parse(text).also { remember(app, it) }
        } finally {
            window.leave()
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    /**
     * The other app's window over ours: it has [closed] when a screen of ours that it covered is in front again, and
     * stays there. An app that closes it and answers nothing (it crashed, or does not know who asks) is not waited for
     * until [WAIT_MS]. Nothing closes when nothing of ours was in front: an automation.
     */
    private class OtherWindow(private val app: Application?) : Application.ActivityLifecycleCallbacks {
        private val inFront = MutableStateFlow(false)
        private var covered = false

        init {
            app?.registerActivityLifecycleCallbacks(this)
        }

        /**
         * Returns once the window is gone, and an answer that was on its way would be here by now. When the phone turns,
         * Android builds the screen under the window anew, and that one is in front for a moment: it closes nothing.
         */
        suspend fun closed() {
            do {
                inFront.first { it }
                val coveredAgain = withTimeoutOrNull(LATE_MS) { inFront.first { !it } } != null
            } while (coveredAgain)
        }

        fun leave() {
            app?.unregisterActivityLifecycleCallbacks(this)
        }

        override fun onActivityPaused(activity: Activity) {
            covered = true
            inFront.value = false
        }

        override fun onActivityResumed(activity: Activity) {
            if (covered) inFront.value = true
        }

        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private fun remember(app: String, answer: AppAnswer) {
        when {
            answer is AppAnswer.Ok -> prefs.edit().putBoolean(app, true).apply()
            answer is AppAnswer.Failed && answer.error == "denied" -> prefs.edit().putBoolean(app, false).apply()
        }
    }

    companion object {
        const val EXTRA_QUERY = "query"
        const val EXTRA_REPLY = "reply"
        const val EXTRA_RESULT = "result"

        const val NOT_INSTALLED = "not_installed"

        /** The app is installed but has no `<package>.action.QUERY` activity: a version without the contract. */
        const val NOT_SUPPORTED = "not_supported"
        const val TIMEOUT = "timeout"

        /** Long enough for the user to answer the app's dialog the first time. */
        private const val WAIT_MS = 45_000L

        /** How long an answer can still be on its way after the app's window closed. */
        private const val LATE_MS = 2_000L
        private const val PREFS = "app_queries"

        /** The contract's action for [app]: `<package>.action.QUERY`. */
        fun action(app: String) = "$app.action.QUERY"

        /** `{"ok":true,"data":{…}}` → [AppAnswer.Ok]; `{"ok":false,"error":"…"}` → [AppAnswer.Failed]. */
        fun parse(text: String?): AppAnswer {
            val json = try {
                JSONObject(text ?: return AppAnswer.Failed("internal"))
            } catch (_: JSONException) {
                return AppAnswer.Failed("internal")
            }
            return if (json.optBoolean("ok")) {
                AppAnswer.Ok(json.optJSONObject("data") ?: JSONObject())
            } else {
                AppAnswer.Failed(json.optString("error").ifBlank { "internal" })
            }
        }
    }
}
