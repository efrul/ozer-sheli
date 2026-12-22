@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** What "מה אפשר לבקש" shows: null while the packs are read, and skills without sentences while those are tested. */
data class SkillsUiState(val catalog: SkillsCatalog? = null)

/** What the screen can do. The host runs a sentence in the assistant and opens the skill's page. */
data class SkillsActions(
    val onBack: () -> Unit = {},
    val onOpenSkill: (Skill) -> Unit = {},
    /** Try a sentence: one that changes something was confirmed by then. */
    val onTry: (SkillSentence) -> Unit = {},
)

/**
 * "מה אפשר לבקש" (docs/design/screens.md §8): one list of everything that can be asked, by topic, with one real sentence
 * under each. Chips on top keep one topic. A tap opens the skill with all of its sentences, and the button at the end of
 * the row tries the one that is written there.
 */
@Composable
fun SkillsScreen(state: SkillsUiState, actions: SkillsActions, modifier: Modifier = Modifier) {
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    val tries = rememberTries(actions.onTry)
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.skills_title), onBack = actions.onBack) },
    ) { padding ->
        val catalog = state.catalog
        if (catalog == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) { LoadingIndicator() }
            return@Scaffold
        }
        val chosen = catalog.topics.firstOrNull { it.id == topicId }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PillRow(Modifier.padding(top = 6.dp, bottom = 4.dp)) {
                item("all") {
                    FilterPill(stringResource(R.string.filter_all), chosen == null, onClick = { topicId = null })
                }
                items(catalog.topics, key = { it.id }) { topic ->
                    FilterPill(topic.name, chosen?.id == topic.id, onClick = { topicId = topic.id })
                }
            }
            // A topic starts from its first row, wherever the list was scrolled to.
            key(chosen?.id) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(if (chosen == null) catalog.topics else listOf(chosen), key = { it.id }) { topic ->
                        GroupTitle(topic.name)
                        RowGroup {
                            catalog.inTopic(topic.id).forEach { skill ->
                                SkillAskRow(skill, onOpen = { actions.onOpenSkill(skill) }, onTry = tries::request)
                            }
                        }
                    }
                }
            }
        }
    }
    tries.Dialog()
}

/** A skill and one sentence to say, with a button that tries it. Without a sentence yet, what the skill does. */
@Composable
private fun SkillAskRow(skill: Skill, onOpen: () -> Unit, onTry: (SkillSentence) -> Unit) {
    val sentence = skill.sentences.firstOrNull()
    GroupRow(
        title = skill.name,
        detail = sentence?.let { stringResource(R.string.skills_quoted, it.text) } ?: skill.summary,
        icon = skillIcon(skill),
        trailing = sentence?.let {
            {
                IconButton(onClick = { onTry(it) }) {
                    Icon(
                        painterResource(OzerIcons.Play),
                        contentDescription = stringResource(R.string.skills_try_named, it.text),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        onClick = onOpen,
    )
}
