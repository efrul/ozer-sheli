package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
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
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch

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
 * under each. The pills on top go to one topic, and so does a swipe to the side. A tap opens the skill with all of its
 * sentences, and the button at the end of the row tries the one that is written there.
 */
@Composable
fun SkillsScreen(state: SkillsUiState, actions: SkillsActions, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val tries = rememberTries(actions.onTry)
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.skills_title), onBack = actions.onBack) },
    ) { padding ->
        val catalog = state.catalog
        if (catalog == null) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        // All of them first, and a page for each topic after it.
        val pages = rememberPagerState { catalog.topics.size + 1 }
        val show = { page: Int -> scope.launch { pages.animateScrollToPage(page) } }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PillRow(Modifier.padding(top = 6.dp, bottom = 4.dp), chosen = pages.targetPage) {
                item("all") {
                    FilterPill(stringResource(R.string.filter_all), pages.targetPage == 0, onClick = { show(0) })
                }
                itemsIndexed(catalog.topics, key = { _, topic -> topic.id }) { index, topic ->
                    FilterPill(topic.name, pages.targetPage == index + 1, onClick = { show(index + 1) })
                }
            }
            HorizontalPager(pages, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                val topics = if (page == 0) catalog.topics else listOf(catalog.topics[page - 1])
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(topics, key = { it.id }) { topic ->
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
                        painterResource(OzerIcons.Run),
                        contentDescription = stringResource(R.string.skills_try_named, it.text),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        onClick = onOpen,
    )
}
