package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager

/** The call that goes on now, and ending it: the phone's, or a fake in tests. */
interface OngoingCall {
    enum class State { NONE, RINGING, TALKING }

    fun state(): State

    /** Whether the assistant may end a call now, by the permission or as root. */
    suspend fun allowed(): Boolean

    /** Ends the call, or turns down the one that rings; whether Android did it. */
    suspend fun end(): Boolean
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
    /** By the sound of the phone, which needs no permission, and tells of a call in another app too. */
    override fun state(): OngoingCall.State = when (sound()) {
        AudioManager.MODE_RINGTONE -> OngoingCall.State.RINGING
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> OngoingCall.State.TALKING
        else -> OngoingCall.State.NONE
    }

    /** Before Android 9 no permission would do, so none is asked for, and [end] says that it did not work. */
    override suspend fun allowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.P || byTelecom() || asRoot()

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
        if (sound() == AudioManager.MODE_IN_COMMUNICATION) return false
        return asRoot() && root.run(PhoneKeys.END_CALL).ok
    }

    private fun sound(): Int = context.getSystemService(AudioManager::class.java).mode

    private fun byTelecom() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        capabilities.hasPermission(Manifest.permission.ANSWER_PHONE_CALLS)

    private suspend fun asRoot() = rootEnabled() && root.available()
}

/** The keys of the phone that root presses for the assistant (ADR-0017), and no others. */
object PhoneKeys {
    /** KEYCODE_ENDCALL */
    const val END_CALL = "input keyevent 6"

    /** KEYCODE_SLEEP: turns the screen off, and never on, as the power button would. */
    const val SCREEN_OFF = "input keyevent 223"
}
