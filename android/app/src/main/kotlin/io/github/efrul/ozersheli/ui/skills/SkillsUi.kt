package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/** The line under a sentence (docs/design/screens.md §8, "מה יקרה"): the answer itself, or what will change. */
@Composable
fun outcomeOf(sentence: SkillSentence): String = when (sentence.effect) {
    SentenceEffect.ANSWER -> sentence.answer ?: sentence.toolName
    SentenceEffect.CHANGE -> stringResource(R.string.skills_effect_change, sentence.toolName)
}

/**
 * A sentence to say, in quotes, with what will happen under it and a play button. A tap anywhere tries it; one that
 * changes something asks first ([TryConfirmation]). [skillName], when given, follows the outcome.
 */
@Composable
fun SentenceRow(
    sentence: SkillSentence,
    index: Int,
    count: Int,
    onTry: (SkillSentence) -> Unit,
    modifier: Modifier = Modifier,
    skillName: String? = null,
) {
    val label = stringResource(R.string.skills_try_named, sentence.text)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = 2.dp),
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .clickable(onClickLabel = label) { onTry(sentence) }
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.skills_quoted, sentence.text),
                    style = MaterialTheme.typography.bodyLarge,
                )
                val outcome = outcomeOf(sentence)
                Text(
                    if (skillName == null) outcome else "$outcome · $skillName",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onTry(sentence) }) {
                Icon(
                    painterResource(OzerIcons.Play),
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** A skill in a list: its icon, name and one line. */
@Composable
fun SkillRow(skill: Skill, index: Int, count: Int, onOpen: (Skill) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = 2.dp),
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .clickable { onOpen(skill) }
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconContainer(icon = OzerIcons.byName(skill.icon), index = index)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(skill.name, style = MaterialTheme.typography.titleMedium)
                if (skill.summary.isNotEmpty()) {
                    Text(
                        skill.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                painterResource(OzerIcons.Forward),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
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
