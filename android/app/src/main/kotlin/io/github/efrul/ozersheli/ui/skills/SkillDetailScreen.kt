@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowIcon
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.common.AccessRow
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.updates.PackUpdateItem

/** An app screen that a skill's sentences fill (docs/design/screens.md §8, [פתיחת המסך]). */
enum class SkillScreen { NOTES, REMINDERS, LISTS, AUTOMATIONS, CALENDAR, MINYANIM }

/** The screen of the pack [id], if it has one. */
fun screenOf(id: String): SkillScreen? = when (id) {
    "core.notes" -> SkillScreen.NOTES
    "core.reminders" -> SkillScreen.REMINDERS
    "core.lists" -> SkillScreen.LISTS
    "core.automation", "core.automation.device" -> SkillScreen.AUTOMATIONS
    "core.calendar" -> SkillScreen.CALENDAR
    "core.minyan" -> SkillScreen.MINYANIM
    else -> null
}

/** What can be done with an installed pack: it was added by the user, or it updates one that came with the app. */
data class PackManagement(
    /** The version in the app, that is back in use once this one is removed; null for a pack the app does not have. */
    val builtinVersion: String? = null,
    /** The version the last update replaced, that can be brought back. */
    val previousVersion: String? = null,
    /** Nobody signed it, or this build cannot tell who did. */
    val unsigned: Boolean = false,
    /** This version of the app does not run it. */
    val broken: Boolean = false,
)

/** A skill's page: null while it loads, and [missing] when no pack in use has the id. */
data class SkillDetailUiState(
    val skill: Skill? = null,
    val missing: Boolean = false,
    /** What the skill asks for, and whether it was given. */
    val access: List<Pair<Access, Boolean>> = emptyList(),
    val update: PackUpdateItem? = null,
    /** Null for a pack that came with the app and was never updated: there is nothing to manage. */
    val management: PackManagement? = null,
)

/** What a skill's page can do; the host runs sentences, opens the skill's screen and settings, and manages the pack. */
data class SkillDetailActions(
    val onBack: () -> Unit = {},
    val onTry: (SkillSentence) -> Unit = {},
    val onOpenScreen: (SkillScreen) -> Unit = {},
    /** "התאמה": opens the skill's topic in settings. */
    val onTune: (SettingsTopic) -> Unit = {},
    val onGrant: (Access) -> Unit = {},
    val onUpdate: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onRollback: () -> Unit = {},
)

/**
 * A skill's page (docs/design/screens.md §8): its name, where it comes from and what it does in one line; an update when
 * there is one; "אפשר לבקש", the sentences that pass its tests, each with what will happen; its own screen and settings;
 * and what it needs to be allowed. Removing a pack that was added is in the menu.
 */
@Composable
fun SkillDetailScreen(state: SkillDetailUiState, actions: SkillDetailActions, modifier: Modifier = Modifier) {
    val tries = rememberTries(actions.onTry)
    var all by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(title = "", onBack = actions.onBack) {
                val skill = state.skill
                if (skill != null && state.management != null) ManageMenu(skill, state.management, actions)
            }
        },
    ) { padding ->
        val skill = state.skill
        if (skill == null) {
            if (!state.missing) LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item("header") { Header(skill) }
            item("notices") { Notices(state, actions) }
            val sentences = if (all) skill.allSentences else skill.sentences
            if (sentences.isNotEmpty()) {
                item("say") {
                    GroupTitle(stringResource(R.string.skills_say))
                    RowGroup {
                        sentences.forEach { SentenceRow(it, tries::request) }
                        if (!all && skill.allSentences.size > skill.sentences.size) {
                            GroupRow(
                                title = stringResource(R.string.skills_say_all),
                                plainIcon = OzerIcons.ExpandMore,
                                tone = RowTone.ACTION,
                                onClick = { all = true },
                            )
                        }
                    }
                }
            }
            val screen = screenOf(skill.id)
            val topic = SettingsTopic.ofPack(skill.id)
            if (screen != null || topic != null) {
                item("open") {
                    RowGroup(Modifier.padding(top = 14.dp)) {
                        if (screen != null) {
                            GroupRow(
                                title = stringResource(R.string.skills_open_screen),
                                plainIcon = OzerIcons.OpenInNew,
                                trailingIcon = OzerIcons.Forward,
                                onClick = { actions.onOpenScreen(screen) },
                            )
                        }
                        if (topic != null) {
                            GroupRow(
                                title = stringResource(R.string.skills_tune, stringResource(topic.title)),
                                plainIcon = OzerIcons.Settings,
                                trailingIcon = OzerIcons.Forward,
                                onClick = { actions.onTune(topic) },
                            )
                        }
                    }
                }
            }
            if (state.access.isNotEmpty()) {
                item("access") {
                    GroupTitle(stringResource(R.string.skills_access))
                    RowGroup {
                        state.access.forEach { (access, granted) -> AccessRow(access, granted, actions.onGrant) }
                    }
                }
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
            .padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(skillIcon(skill), size = 56.dp)
        Column(Modifier.weight(1f)) {
            Text(
                skill.name,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.skills_version, ltr(skill.version)) + " · " +
                    stringResource(originText(skill.origin)),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (skill.summary.isNotEmpty()) {
        Text(
            skill.summary,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 8.dp),
        )
    }
}

/** An update that waits, and what is worth knowing about a pack that did not come with the app. */
@Composable
private fun Notices(state: SkillDetailUiState, actions: SkillDetailActions) {
    val update = state.update
    val management = state.management
    val absent = state.skill?.runsHere == false && management?.broken != true
    if (update == null && management?.broken != true && management?.unsigned != true && !absent) return
    RowGroup(Modifier.padding(top = 8.dp)) {
        if (update != null) {
            GroupRow(
                title = stringResource(R.string.pack_update_title),
                detail = if (update.failure != null && !update.busy) {
                    stringResource(R.string.packs_update_failed)
                } else {
                    stringResource(R.string.skills_version, ltr(update.version))
                },
                icon = OzerIcons.Download,
                tone = RowTone.HIGHLIGHT,
                strong = true,
                trailing = {
                    if (update.busy) {
                        LoadingIndicator()
                    } else {
                        RowButton(stringResource(R.string.updates_pack_update), RowTone.HIGHLIGHT)
                    }
                },
                onClick = { if (!update.busy) actions.onUpdate() },
            )
        }
        if (management?.broken == true) {
            GroupRow(
                title = stringResource(R.string.pack_broken),
                detail = stringResource(R.string.pack_broken_body),
                icon = OzerIcons.Report,
                tone = RowTone.ERROR,
            )
        }
        if (absent) {
            GroupRow(
                title = stringResource(R.string.skills_absent),
                detail = stringResource(R.string.skills_absent_body),
                icon = OzerIcons.Info,
                tone = RowTone.NOTICE,
            )
        }
        if (management?.unsigned == true) {
            GroupRow(
                title = stringResource(R.string.pack_unsigned),
                detail = stringResource(R.string.pack_unsigned_body),
                icon = OzerIcons.Shield,
                tone = RowTone.NOTICE,
            )
        }
    }
}

@Composable
private fun ManageMenu(skill: Skill, management: PackManagement, actions: SkillDetailActions) {
    var open by remember { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var confirmRollback by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(OzerIcons.More), contentDescription = stringResource(R.string.action_more))
        }
        OzerMenu(open = open, onDismiss = { open = false }) {
            if (management.previousVersion != null) {
                MenuItem(stringResource(R.string.pack_rollback), OzerIcons.History) {
                    open = false
                    confirmRollback = true
                }
            }
            MenuItem(stringResource(R.string.pack_remove), OzerIcons.Delete) {
                open = false
                confirmRemove = true
            }
        }
    }
    if (confirmRemove) {
        Confirmation(
            title = stringResource(R.string.pack_remove_title, skill.name),
            body = management.builtinVersion?.let { stringResource(R.string.pack_remove_body_builtin, ltr(it)) }
                ?: stringResource(R.string.pack_remove_body),
            confirm = stringResource(R.string.pack_remove),
            onConfirm = actions.onRemove,
            onDismiss = { confirmRemove = false },
        )
    }
    if (confirmRollback && management.previousVersion != null) {
        Confirmation(
            title = stringResource(R.string.pack_rollback_title, ltr(management.previousVersion), skill.name),
            body = stringResource(R.string.pack_rollback_body, ltr(skill.version)),
            confirm = stringResource(R.string.pack_rollback),
            onConfirm = actions.onRollback,
            onDismiss = { confirmRollback = false },
        )
    }
}

@Composable
private fun Confirmation(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private fun originText(origin: SkillOrigin): Int = when (origin) {
    SkillOrigin.BUILTIN -> R.string.skills_origin_builtin
    SkillOrigin.OFFICIAL -> R.string.skills_origin_official
    SkillOrigin.IMPORTED -> R.string.skills_origin_imported
}
