package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** What the phone said about an SMS handed to it. */
enum class SmsOutcome {
    SENT,
    FAILED,

    /** No answer from the radio in time: it may still go out. */
    PENDING,
}

/** How `sms.send` reaches the phone: sending itself, or opening the message ready in the messaging app. */
interface SmsChannel {
    fun canSend(): Boolean

    /** Sends [text] to [number] and waits for the radio's answer, a few seconds at most. */
    suspend fun send(number: String, text: String): SmsOutcome

    /** Opens the messaging app with the message ready, for a tap on send; [Screens.Opened.NO] when no app takes it. */
    suspend fun compose(number: String, text: String): Screens.Opened
}

/**
 * Sends with `SmsManager` (`SEND_SMS`, which the assistant role grants on Android 10 and later; AOSP `roles.xml`).
 * Sending does not depend on the messaging app: on the tested phone the SMS role was held by a backup app, and
 * `smsto:` opened an empty screen (docs/research/app-integrations.md §10). A message an app that is not the SMS app
 * sends is written to the messages by the system, so it shows in the conversation.
 */
class AndroidSms(
    private val context: Context,
    private val screens: Screens = Screens(context),
) : SmsChannel {
    override fun canSend(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    override suspend fun send(number: String, text: String): SmsOutcome {
        val manager = smsManager() ?: return SmsOutcome.FAILED
        val parts = manager.divideMessage(text)
        val action = "$ACTION_SENT.${UUID.randomUUID()}"
        val answers = Channel<Int>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                answers.trySend(resultCode)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val sent = ArrayList(
                parts.indices.map { i ->
                    PendingIntent.getBroadcast(
                        context,
                        i,
                        Intent(action).setPackage(context.packageName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                    )
                },
            )
            try {
                manager.sendMultipartTextMessage(number, null, parts, sent, null)
            } catch (_: SecurityException) {
                return SmsOutcome.FAILED
            } catch (_: IllegalArgumentException) {
                return SmsOutcome.FAILED
            }
            return withTimeoutOrNull(ANSWER_MS) {
                var outcome = SmsOutcome.SENT
                repeat(parts.size) { if (answers.receive() != Activity.RESULT_OK) outcome = SmsOutcome.FAILED }
                outcome
            } ?: SmsOutcome.PENDING
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    override suspend fun compose(number: String, text: String): Screens.Opened {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) return Screens.Opened.NO
        return try {
            screens.open(intent)
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            Screens.Opened.NO
        }
    }

    private fun smsManager(): SmsManager? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(SmsManager::class.java)
    } else {
        @Suppress("DEPRECATION")
        SmsManager.getDefault()
    }

    private companion object {
        const val ACTION_SENT = "io.github.efrul.ozersheli.action.SMS_SENT"
        const val ANSWER_MS = 20_000L
    }
}
