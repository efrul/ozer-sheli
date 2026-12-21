@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.settings.SettingsTopic

/** An app screen that a skill's sentences fill (docs/design/screens.md §8, [פתיחת המסך]). */
enum class SkillScreen { NOTES, REMINDERS, LISTS, AUTOMATIONS }

/** The screen of the pack [id], if it has one. */
fun screenOf(id: String): SkillScreen? = when (id) {
    "core.notes" -> SkillScreen.NOTES
    "core.reminders" -> SkillScreen.REMINDERS
    "core.lists" -> SkillScreen.LISTS
    "core.automation", "core.automation.device" -> SkillScreen.AUTOMATIONS
    else -> null
}

/** A skill's page: null while it loads, and [missing] when no pack in use has the id. */
data class SkillDetailUiState(val skill: Skill? = null, val missing: Boolean = false)

/** What a skill's page can do; the host runs sentences, opens the skill's screen and settings. */
data class SkillDetailActions(
    val onBack: () -> Unit = {},
    val onTry: (SkillSentence) -> Unit = {},
    val onOpenScreen: (SkillScreen) -> Unit = {},
    val onManage: () -> Unit = {},
    /** "התאמה": opens the skill's topic in settings. */
    val onTune: (SettingsTopic) -> Unit = {},
)

/**
 * A skill's page (docs/design/screens.md §8, `skill-detail`): its name, where it comes from and what it does in one
 * line; three facts; [פתיחת המסך] when it has a screen; "אפשר לומר", the sentences that pass its tests, each with what
 * will happen; and, at the end, "גרסה וניהול".
 */
@Composable
fun SkillDetailScreen(state: SkillDetailUiState, actions: SkillDetailActions, modifier: Modifier = Modifier) {
    val tries = rememberTries(actions.onTry)
    Scaffold(modifier = modifier, topBar = { OzerTopBar(title = "", onBack = actions.onBack) }) { padding ->
        val skill = state.skill
        if (skill == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) { if (!state.missing) LoadingIndicator() }
            return@Scaffold
        }
        val rows = manageRows(skill)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item("header") { Header(skill) }
            item("facts") { Facts(skill) }
            screenOf(skill.id)?.let { screen ->
                item("open") {
                    Button(
                        onClick = { actions.onOpenScreen(screen) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp)
                            .heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.skills_open_screen)) }
                }
            }
            SettingsTopic.ofPack(skill.id)?.let { topic ->
                item("tune") {
                    FilledTonalButton(
                        onClick = { actions.onTune(topic) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp)
                            .heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.skills_tune, stringResource(topic.title))) }
                }
            }
            if (skill.sentences.isNotEmpty()) {
                item("say-title") { Title(stringResource(R.string.skills_say)) }
                itemsIndexed(skill.sentences, key = { _, it -> it.toolId }) { index, sentence ->
                    SentenceRow(sentence, index, skill.sentences.size, tries::request)
                }
            }
            item("manage-title") { Title(stringResource(R.string.skills_manage)) }
            itemsIndexed(rows, key = { i, _ -> "manage-$i" }) { index, row ->
                ManageRow(row, index, rows.size, if (row.manage) actions.onManage else null)
            }
        }
    }
    tries.Dialog()
}

@Composable
private fun Header(skill: Skill) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconContainer(
            icon = OzerIcons.byName(skill.icon),
            size = 64.dp,
            iconSize = 32.dp,
            shape = OzerTheme.shapes.card,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                skill.name,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(originText(skill.origin)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (skill.summary.isNotEmpty()) {
        Text(
            skill.summary,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
        )
    }
}

/** Three facts, side by side: what it can do, sentences to try, and permissions. */
@Composable
private fun Facts(skill: Skill) {
    val permissions = skill.permissions.size
    val facts = listOf(
        skill.tools.size.toString() to stringResource(R.string.skills_fact_tools),
        skill.sentences.size.toString() to stringResource(R.string.skills_fact_sentences),
        (if (permissions == 0) stringResource(R.string.skills_fact_no_permissions) else permissions.toString()) to
            stringResource(R.string.skills_fact_permissions),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 12.dp),
    ) {
        facts.forEachIndexed { index, (value, label) ->
            if (index > 0) VerticalDivider(Modifier.fillMaxHeight())
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(value, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLargeEmphasized,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = OzerTheme.spacing.screen, end = OzerTheme.spacing.screen, top = 20.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

private class ManageText(val title: String, val body: String, val manage: Boolean = false)

@Composable
private fun manageRows(skill: Skill): List<ManageText> = buildList {
    add(ManageText(stringResource(R.string.skills_version, skill.version), stringResource(originText(skill.origin))))
    add(ManageText(stringResource(R.string.skills_tools), skill.tools.joinToString(" · ")))
    val permissions = skill.permissions.size
    add(
        ManageText(
            stringResource(R.string.skills_fact_permissions),
            if (permissions == 0) {
                stringResource(R.string.skills_permissions_none)
            } else {
                stringResource(R.string.skills_permissions_body, permissions)
            },
        ),
    )
    if (skill.origin != SkillOrigin.BUILTIN) {
        add(
            ManageText(
                stringResource(R.string.skills_manage_settings),
                stringResource(R.string.skills_manage_settings_body),
                manage = true,
            ),
        )
    }
}

@Composable
private fun ManageRow(row: ManageText, index: Int, count: Int, onClick: (() -> Unit)?) {
    val shape = segmentShape(index, count)
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(row.title, style = MaterialTheme.typography.titleMedium)
            Text(
                row.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = OzerTheme.spacing.screen)
        .padding(bottom = 2.dp)
    if (onClick == null) {
        Surface(modifier = modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) { content() }
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) { content() }
    }
}

private fun originText(origin: SkillOrigin): Int = when (origin) {
    SkillOrigin.BUILTIN -> R.string.skills_origin_builtin
    SkillOrigin.OFFICIAL -> R.string.skills_origin_official
    SkillOrigin.IMPORTED -> R.string.skills_origin_imported
}
