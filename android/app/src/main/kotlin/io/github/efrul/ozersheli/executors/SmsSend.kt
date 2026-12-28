package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.SmsChannel
import io.github.efrul.ozersheli.platform.SmsOutcome

/**
 * `sms.send`: `number`, `text`, and `name` (the contact, for the answer) → `sent`, `opened` and `text`. It sends by
 * itself when it may (`SEND_SMS`), and waits a few seconds for the phone to say the message went out ("שלחתי לאמא: אני
 * בדרך."). Without the permission, or when sending fails, it opens the message ready in the messaging app instead, for
 * a tap on send. The tool that calls it confirms first (`confirm: always`): a message that went out cannot be undone.
 */
class SmsSend(private val sms: SmsChannel) : Builtin {
    override val id = "sms.send"
    override val permissions: Set<String> = setOf(Manifest.permission.SEND_SMS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val raw = Args.field(args, "number", "phone")?.toString() ?: Args.string(args, "number")
            ?: return BuiltinResult.fail("missing number")
        // "*2700" is not 2700, which may be another service; and what a contact has after a pause is an extension.
        if (raw.any { it == '*' || it == '#' }) return BuiltinResult.fail("bad number")
        val number = raw.substringBefore(',').substringBefore(';').filter { it.isDigit() || it == '+' }
        if (number.isEmpty()) return BuiltinResult.fail("bad number")
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        val to = hebrewPrefix("ל", Args.string(args, "name") ?: CallLines.number(number))
        if (context.dryRun) return result(sent = true, opened = false, "שלחתי $to: $text")
        if (!sms.canSend()) {
            return opened(
                sms.compose(number, text),
                "פתחתי את ההודעה $to באפליקציית ההודעות. כדי לשלוח, לוחצים שליחה.",
                failure = "cannot send and no app takes a ready message",
            )
        }
        return when (sms.send(number, text)) {
            SmsOutcome.SENT -> result(sent = true, opened = false, "שלחתי $to: $text")

            SmsOutcome.PENDING -> result(
                sent = true,
                opened = false,
                "העברתי את ההודעה $to לשליחה, ועוד אין אישור שיצאה.",
            )

            SmsOutcome.FAILED -> opened(
                sms.compose(number, text),
                "השליחה $to לא הצליחה, ולכן פתחתי את ההודעה באפליקציית ההודעות.",
                failure = "sending failed",
            )
        }
    }

    private fun opened(opened: Screens.Opened, text: String, failure: String): BuiltinResult = when (opened) {
        Screens.Opened.NOW -> result(sent = false, opened = true, text)
        Screens.Opened.BY_TAP -> result(sent = false, opened = true, text).copy(waiting = true)
        Screens.Opened.NO -> BuiltinResult.fail(failure)
    }

    private fun result(sent: Boolean, opened: Boolean, text: String) =
        BuiltinResult(data = mapOf("sent" to sent, "opened" to opened, "text" to text))
}
