package io.github.efrul.ozersheli.ui.skills

import androidx.annotation.DrawableRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/**
 * The icon of a skill: the packs that come with the app have one each, so that a list of them can be scanned; any other
 * has its category's. A pack has no icon of its own in its file.
 */
@DrawableRes
fun skillIcon(skill: Skill): Int = when (skill.id) {
    "core.calls" -> OzerIcons.Call
    "core.messages" -> OzerIcons.Chat
    "core.notifications" -> OzerIcons.Notifications
    "app.contacts" -> OzerIcons.PersonAdd
    "app.moovidos" -> OzerIcons.Bus
    "core.navigation" -> OzerIcons.Navigation
    "app.maps" -> OzerIcons.Map
    "core.calendar" -> OzerIcons.Month
    "core.hebcal" -> OzerIcons.Candle
    "core.time.alarms" -> OzerIcons.Alarm
    "core.notes" -> OzerIcons.Note
    "core.lists" -> OzerIcons.Checklist
    "core.reminders" -> OzerIcons.ReminderAdd
    "core.device" -> OzerIcons.Smartphone
    "core.apps" -> OzerIcons.Apps
    "app.agui.pedometer" -> OzerIcons.Walk
    "core.music" -> OzerIcons.Music
    "app.players" -> OzerIcons.PlayCircle
    "core.camera" -> OzerIcons.Camera
    "core.recorder" -> OzerIcons.Voice
    "core.calc" -> OzerIcons.Calculate
    "app.translate" -> OzerIcons.Translate
    "core.web" -> OzerIcons.Search
    "core.wiki" -> OzerIcons.Book
    "app.sources" -> OzerIcons.Document
    "app.ankidroid" -> OzerIcons.Learn
    "core.automation" -> OzerIcons.Schedule
    "core.automation.device" -> OzerIcons.Bolt
    "app.macrodroid" -> OzerIcons.Run
    "core.assistant" -> OzerIcons.Sparkle
    else -> if (skill.icon == null) OzerIcons.Extension else OzerIcons.byName(skill.icon)
}

/** The line under a sentence (docs/design/screens.md §8, "מה יקרה"): the answer itself, or what will change. */
@Composable
fun outcomeOf(sentence: SkillSentence): String = when (sentence.effect) {
    SentenceEffect.ANSWER -> sentence.answer ?: sentence.toolName
    SentenceEffect.CHANGE -> stringResource(R.string.skills_effect_change, sentence.toolName)
}

/** A sentence to say, in quotes, with what will happen under it. A tap tries it ([Tries]). */
@Composable
fun SentenceRow(sentence: SkillSentence, onTry: (SkillSentence) -> Unit, modifier: Modifier = Modifier) {
    GroupRow(
        title = stringResource(R.string.skills_quoted, sentence.text),
        detail = outcomeOf(sentence),
        plainIcon = OzerIcons.Chat,
        onClick = { onTry(sentence) },
        modifier = modifier,
    )
}

/**
 * Asks before a sentence that changes something runs (docs/design/screens.md §8): trying it from the skills screen is
 * a request like any other, and it should not set an alarm or call someone by surprise.
 */
@Composable
fun TryConfirmation(sentence: SkillSentence, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.skills_confirm_title, sentence.text)) },
        text = { Text(stringResource(R.string.skills_confirm_body, sentence.toolName)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.skills_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Tries sentences: at once, or, for one that changes something, after [TryConfirmation]. */
class Tries internal constructor(private val onTry: () -> (SkillSentence) -> Unit) {
    private var pending by mutableStateOf<SkillSentence?>(null)

    fun request(sentence: SkillSentence) {
        if (sentence.effect == SentenceEffect.CHANGE) pending = sentence else onTry()(sentence)
    }

    /** The confirmation, while a sentence waits for one. */
    @Composable
    fun Dialog() {
        val sentence = pending ?: return
        TryConfirmation(
            sentence = sentence,
            onConfirm = {
                pending = null
                onTry()(sentence)
            },
            onDismiss = { pending = null },
        )
    }
}

@Composable
fun rememberTries(onTry: (SkillSentence) -> Unit): Tries {
    val current by rememberUpdatedState(onTry)
    return remember { Tries { current } }
}
