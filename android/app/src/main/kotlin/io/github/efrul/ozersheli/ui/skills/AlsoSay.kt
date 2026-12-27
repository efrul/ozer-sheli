package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * "אפשר גם לומר: „…”" (docs/design/screens.md §8, "ליד מה שעושים"): one sentence that fits what the screen shows, and that
 * passes its pack's tests ([SkillsIndex.sentenceFor]). Nothing when there is none.
 */
@Composable
fun AlsoSay(sentence: String?, modifier: Modifier = Modifier) {
    if (sentence.isNullOrBlank()) return
    Text(
        stringResource(R.string.skills_also_say, sentence),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 12.dp),
    )
}

/**
 * The tool whose sentence each screen shows. Settings by topic (by the topic's name), and the skills screen: things a
 * person looking at them may want to say instead.
 */
object AlsoSayTools {
    const val SKILLS = "assistant.help"

    val SETTINGS: Map<String, String> = mapOf(
        "VOICE" to "assistant.repeat",
        "DEFAULTS" to "navigate.to",
        "CALENDAR" to "zmanim.get",
        "AUTOMATIONS" to "automations.list",
        "WIKI" to "wiki.ask",
        "SKILLS" to "skills.open",
        "PRIVACY" to "notifications.read",
    )
}
