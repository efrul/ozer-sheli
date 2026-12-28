package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import kotlinx.coroutines.delay

/** The call that goes on now, and ending it: the phone's, or a fake in tests. */
interface OngoingCall {
    /** [UNHEARD] is a phone on silent or vibrate, where a call may ring with no sound to tell of it. */
    enum class State { NONE, RINGING, TALKING, UNHEARD }

    fun state(): State

    /** Whether the assistant may end a call now, by the permission or as root. */
    suspend fun allowed(): Boolean

    /** Ends the call, or turns down the one that rings; whether Android did it. */
    suspend fun end(): Boolean

    /** Answers the call that rings; whether it was answered. */
    suspend fun answer(): Boolean
}

/**
 * [OngoingCall] of the phone. `TelecomManager.endCall` is open to apps from Android 9, with ANSWER_PHONE_CALLS. Before
 * it, and without the permission, root presses the key that ends a call ([PhoneKeys]), once "פעולות רוט" is on.
 */
class PhoneCall(
    private val context: Context,
    private val root: RootShell,
    private val rootEnabled: suspend () -> Boolean,
    private val capabilities: CapabilityChecker = CapabilityChecker(context),
) : OngoingCall {
    /**
     * By the sound of the phone, which needs no permission, and tells of a call in another app too. But a call that
     * rings without a sound leaves it as it was. Then the state of the calls tells, where an automation of a call was
     * given access to it, and without that it is not known.
     */
    override fun state(): OngoingCall.State = when (sound()) {
        AudioManager.MODE_RINGTONE -> OngoingCall.State.RINGING

        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> OngoingCall.State.TALKING

        else -> when {
            capabilities.hasPermission(Manifest.permission.READ_PHONE_STATE) -> ofCalls()
            isQuiet() -> OngoingCall.State.UNHEARD
            else -> OngoingCall.State.NONE
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // The state of one SIM alone is no answer.
    private fun ofCalls(): OngoingCall.State = try {
        when (context.getSystemService(TelephonyManager::class.java)?.callState) {
            TelephonyManager.CALL_STATE_RINGING -> OngoingCall.State.RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> OngoingCall.State.TALKING
            else -> OngoingCall.State.NONE
        }
    } catch (_: SecurityException) {
        OngoingCall.State.NONE
    }

    private fun isQuiet(): Boolean {
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        return context.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            (filter != null && filter > NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    /** Before Android 9 no permission would do, so none is asked for, and [end] says that it did not work. */
    override suspend fun allowed(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.P || byTelecom() || asRoot()

    @SuppressLint("MissingPermission")
    override suspend fun end(): Boolean {
        if (byTelecom()) {
            val ended = try {
                @Suppress("DEPRECATION") // Its replacement is only for the phone app itself.
                context.getSystemService(TelecomManager::class.java)?.endCall() == true
            } catch (_: SecurityException) {
                false
            }
            if (ended) return true
        }
        // The key ends a call of the phone alone. In a call of another app it only turns the screen off, and "works".
        if (sound() == AudioManager.MODE_IN_COMMUNICATION || state() == OngoingCall.State.UNHEARD) return false
        return asRoot() && root.run(PhoneKeys.END_CALL).ok
    }

    @SuppressLint("MissingPermission")
    override suspend fun answer(): Boolean {
        if (capabilities.hasPermission(Manifest.permission.ANSWER_PHONE_CALLS)) {
            try {
                @Suppress("DEPRECATION") // Its replacement is only for the phone app itself.
                context.getSystemService(TelecomManager::class.java)?.acceptRingingCall()
            } catch (_: SecurityException) {
                return false
            }
            if (answered()) return true
        }
        // With no call the key opens the phone app.
        if (state() == OngoingCall.State.UNHEARD) return false
        return asRoot() && root.run(PhoneKeys.ANSWER_CALL).ok && answered()
    }

    /** Android does not say whether it answered; the phone's sound does, a moment later. */
    private suspend fun answered(): Boolean {
        repeat(ANSWER_STEPS) {
            if (state() == OngoingCall.State.TALKING) return true
            delay(ANSWER_STEP_MS)
        }
        return state() == OngoingCall.State.TALKING
    }

    private fun sound(): Int = context.getSystemService(AudioManager::class.java).mode

    private fun byTelecom() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        capabilities.hasPermission(Manifest.permission.ANSWER_PHONE_CALLS)

    private suspend fun asRoot() = rootEnabled() && root.available()

    private companion object {
        const val ANSWER_STEPS = 15
        const val ANSWER_STEP_MS = 200L
    }
}

/** The keys of the phone that root presses for the assistant (ADR-0017), and no others. */
object PhoneKeys {
    /** KEYCODE_ENDCALL */
    const val END_CALL = "input keyevent 6"

    /** KEYCODE_CALL: answers the call that rings. */
    const val ANSWER_CALL = "input keyevent 5"

    /** KEYCODE_SLEEP: turns the screen off, and never on, as the power button would. */
    const val SCREEN_OFF = "input keyevent 223"
}
