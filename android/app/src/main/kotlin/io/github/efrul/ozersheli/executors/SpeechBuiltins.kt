package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.tts.Voice
import io.github.efrul.ozersheli.tts.VoiceSpeed

/** Says [text] and answers with it, so that it is on the card too, also when it was not [Voice.Said.SPOKEN]. */
private suspend fun Voice.answer(text: String, dryRun: Boolean, more: Map<String, Any?> = emptyMap()): BuiltinResult {
    val said = if (dryRun) Voice.Said.SPOKEN else say(text)
    if (said == Voice.Said.NO_VOICE) return BuiltinResult.fail("no_voice")
    return BuiltinResult(data = more + mapOf("spoken" to (said == Voice.Said.SPOKEN), "text" to text))
}

/** `speech.say { text }` → `spoken`, `text`: says the text aloud, and goes on once it was said ([Voice]). */
class SpeechSay(private val voice: Voice) : Builtin {
    override val id = "speech.say"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        return voice.answer(text, context.dryRun)
    }
}

/**
 * `notifications.aloud {}` → `spoken`, `from`, `text`: reads aloud what came ("אמא: אני בדרך"). In an automation that
 * runs on a notification, that one ([BuiltinContext.trigger]); otherwise the newest on the phone. Without notification
 * access it fails with [AndroidNotifications.ACCESS], and with `notifications.aloud: not_found` when there is none.
 */
class NotificationsAloud(private val voice: Voice, private val source: NotificationSource) : Builtin {
    override val id = "notifications.aloud"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val came = context.trigger["from"].text() to context.trigger["message"].text()
        val (from, message) = if (came.second != null) {
            came
        } else {
            if (!source.allowed()) return BuiltinResult.fail(MissingAccess.reason(AndroidNotifications.ACCESS))
            val all = source.active() ?: return BuiltinResult.fail("notifications.aloud: not_ready")
            val newest = all.firstOrNull() ?: return BuiltinResult.fail("notifications.aloud: not_found")
            newest.title to newest.text
        }
        val text = listOfNotNull(from, message).joinToString(": ")
        return voice.answer(text, context.dryRun, mapOf("from" to from))
    }

    private fun Any?.text(): String? = this?.toString()?.trim()?.ifEmpty { null }
}

/**
 * `assistant.voice { speed? | replies? }` → `text`: how fast the assistant speaks (`slower`, `faster`, `normal`), and
 * when it answers aloud (`always`, `spoken`: to what was said to it, `never`), as "תשובה בקול" of the settings.
 */
class AssistantVoice(private val speed: VoiceSpeed, private val setReplies: suspend (VoiceReplies) -> Unit) : Builtin {
    override val id = "assistant.voice"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = when (val asked = Args.string(args, "speed") ?: Args.string(args, "replies")) {
            "slower", "faster" -> change(asked == "faster", context.dryRun)

            "normal" -> {
                if (!context.dryRun) speed.factor = VoiceSpeed.NORMAL
                "חזרתי למהירות הדיבור הרגילה."
            }

            else -> {
                val replies = VoiceReplies.entries.firstOrNull { it.name.equals(asked, ignoreCase = true) }
                val said = REPLIES[replies] ?: return BuiltinResult.fail("assistant.voice: unknown '$asked'")
                if (!context.dryRun) setReplies(replies!!)
                said
            }
        }
        return BuiltinResult(data = mapOf("text" to text))
    }

    private fun change(faster: Boolean, dryRun: Boolean): String {
        val before = speed.factor
        val after = (before + if (faster) VoiceSpeed.STEP else -VoiceSpeed.STEP)
            .coerceIn(VoiceSpeed.SLOWEST, VoiceSpeed.FASTEST)
        if (after == before) return if (faster) "מהר יותר מזה אי אפשר." else "לאט יותר מזה אי אפשר."
        if (!dryRun) speed.factor = after
        return if (faster) "הגברתי את מהירות הדיבור." else "האטתי את הדיבור."
    }

    private companion object {
        val REPLIES = mapOf(
            VoiceReplies.ALWAYS to "מעכשיו אענה תמיד בקול, גם על בקשה שהוקלדה.",
            VoiceReplies.SPOKEN to "מעכשיו אענה בקול על בקשה שנאמרה בקול.",
            VoiceReplies.NEVER to "מעכשיו אענה רק בכתב.",
        )
    }
}
