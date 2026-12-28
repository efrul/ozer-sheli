package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.OngoingCall
import io.github.efrul.ozersheli.platform.PhoneKeys
import io.github.efrul.ozersheli.platform.RootShell

/**
 * `phone.end`: ends the call that goes on, or turns down the one that rings → `done` and `text` ("סיימתי את השיחה.").
 * With no call it says so, and that is no failure. Without ANSWER_PHONE_CALLS it fails, and the card asks for it. A call
 * of another app, such as WhatsApp, may not let others end it: then the answer says to end it there.
 */
class PhoneEnd(private val call: OngoingCall) : Builtin {
    override val id = "phone.end"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (context.dryRun) return result(true, ENDED)
        val state = call.state()
        return when {
            state == OngoingCall.State.NONE -> result(false, "אין שיחה עכשיו.")
            !call.allowed() -> BuiltinResult.fail(MissingAccess.reason(Manifest.permission.ANSWER_PHONE_CALLS))
            !call.end() -> result(false, "לא הצלחתי לסיים את השיחה. שיחה באפליקציה כמו וואטסאפ מסיימים במסך שלה.")
            state == OngoingCall.State.RINGING -> result(true, "דחיתי את השיחה.")
            else -> result(true, ENDED)
        }
    }

    private fun result(done: Boolean, text: String) = BuiltinResult(data = mapOf("done" to done, "text" to text))

    private companion object {
        const val ENDED = "סיימתי את השיחה."
    }
}

/**
 * `phone.answer`: answers the call that rings → `done` and `text` ("עניתי לשיחה."). With nothing ringing it says so.
 * Without ANSWER_PHONE_CALLS it fails, and the card asks for it.
 */
class PhoneAnswer(private val call: OngoingCall) : Builtin {
    override val id = "phone.answer"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (context.dryRun) return result(true, ANSWERED)
        return when {
            call.state() != OngoingCall.State.RINGING -> result(false, "אין שיחה שמצלצלת עכשיו.")
            !call.allowed() -> BuiltinResult.fail(MissingAccess.reason(Manifest.permission.ANSWER_PHONE_CALLS))
            !call.answer() -> result(false, "לא הצלחתי לענות. לשיחה באפליקציה כמו וואטסאפ עונים במסך שלה.")
            else -> result(true, ANSWERED)
        }
    }

    private fun result(done: Boolean, text: String) = BuiltinResult(data = mapOf("done" to done, "text" to text))

    private companion object {
        const val ANSWERED = "עניתי לשיחה."
    }
}

/**
 * `screen.off`: turns the screen off, and the phone locks as after its power button. Android leaves that to the user, to
 * the phone itself and to root, so it needs "פעולות רוט"; without it, it fails with [NEEDS_ROOT]. A device administrator
 * may lock the phone too, but then no fingerprint opens it, only the code (ADR-0017).
 */
class ScreenOff(private val root: RootShell, private val rootEnabled: suspend () -> Boolean) : Builtin {
    override val id = "screen.off"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!context.dryRun) {
            if (!rootEnabled() || !root.available()) return BuiltinResult.fail(NEEDS_ROOT)
            if (!root.run(PhoneKeys.SCREEN_OFF).ok) return BuiltinResult.fail("screen.off: root_failed")
        }
        return BuiltinResult(data = mapOf("text" to "כיביתי את המסך."))
    }

    companion object {
        const val NEEDS_ROOT = "screen.off: needs root"
    }
}
