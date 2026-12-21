@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.skills

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** The skills screen's data: null while the packs are being tested. */
data class SkillsUiState(val catalog: SkillsCatalog? = null)

/** What the skills screens can do. The host runs a sentence in the assistant and opens the screens. */
data class SkillsActions(
    val onBack: () -> Unit = {},
    val onOpenSkill: (Skill) -> Unit = {},
    /** Try a sentence: one that changes something was confirmed by then. */
    val onTry: (SkillSentence) -> Unit = {},
    val onShowAll: (SkillsList) -> Unit = {},
)

/** A list the skills screen opens in full: "הצגת הכול" of a row, or a topic. */
sealed interface SkillsList {
    data object Featured : SkillsList

    data object Untried : SkillsList

    data class Topic(val id: String) : SkillsList
}

/**
 * The skills screen (docs/design/screens.md §8, "מסך שמלמד"): it answers "מה אפשר לעשות?" before anything else. From
 * the top: the search, "שווה לנסות" (big cards with one sentence and [ניסיון]), "עוד לא נוסו" (skills no request in
 * history used), and "לפי נושא". The rows that scroll sideways have "הצגת הכול". A search shows the skills that match.
 */
@Composable
fun SkillsScreen(
    state: SkillsUiState,
    actions: SkillsActions,
    modifier: Modifier = Modifier,
    initialQuery: String = "",
) {
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val tries = rememberTries(actions.onTry)
    Scaffold(
        modifier = modifier,
        topBar = { SearchTopBar(query, { query = it }, actions.onBack) },
    ) { padding ->
        val catalog = state.catalog
        when {
            catalog == null -> Loading(Modifier.padding(padding))
            query.isNotBlank() -> SearchResults(catalog.search(query), actions, Modifier.padding(padding))
            else -> Store(catalog, actions, tries::request, Modifier.padding(padding))
        }
    }
    tries.Dialog()
}

@Composable
private fun SearchTopBar(query: String, onQuery: (String) -> Unit, onBack: () -> Unit) {
    TopAppBar(
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.skills_search)) },
                leadingIcon = { Icon(painterResource(OzerIcons.Search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) {
                            Icon(
                                painterResource(OzerIcons.Close),
                                contentDescription = stringResource(R.string.skills_search_clear),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                    unfocusedIndicatorColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(OzerIcons.Back), contentDescription = stringResource(R.string.nav_back))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
private fun Loading(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { LoadingIndicator() }
}

@Composable
private fun Store(catalog: SkillsCatalog, actions: SkillsActions, onTry: (SkillSentence) -> Unit, modifier: Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (catalog.featured.isNotEmpty()) {
            item("featured-title") {
                RowTitle(stringResource(R.string.skills_featured)) { actions.onShowAll(SkillsList.Featured) }
            }
            item("featured") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(catalog.featured.take(ROW_ITEMS), key = { it.skill.id }) { featured ->
                        FeaturedCard(featured, onTry)
                    }
                }
            }
        }
        if (catalog.untried.isNotEmpty()) {
            item("untried-title") {
                RowTitle(stringResource(R.string.skills_untried)) { actions.onShowAll(SkillsList.Untried) }
            }
            item("untried") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(catalog.untried.take(ROW_ITEMS), key = { _, skill -> skill.id }) { index, skill ->
                        SkillTile(skill, index, actions.onOpenSkill)
                    }
                }
            }
        }
        if (catalog.topics.isNotEmpty()) {
            item("topics-title") { RowTitle(stringResource(R.string.skills_topics), onAll = null) }
            catalog.topics.chunked(2).forEach { pair ->
                item("topics-" + pair.first().id) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { topic ->
                            TopicButton(topic, { actions.onShowAll(SkillsList.Topic(topic.id)) }, Modifier.weight(1f))
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item("also-say") { AlsoSay(catalog.sentenceFor(AlsoSayTools.SKILLS)?.text) }
    }
}

/** A row's title, with "הצגת הכול" at its end. */
@Composable
private fun RowTitle(title: String, onAll: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = OzerTheme.spacing.screen, end = 4.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (onAll != null) {
            TextButton(onClick = onAll) { Text(stringResource(R.string.skills_all)) }
        }
    }
}

/** "שווה לנסות": one sentence in large type, the skill's name, and [ניסיון]. */
@Composable
private fun FeaturedCard(featured: FeaturedSentence, onTry: (SkillSentence) -> Unit) {
    Surface(
        shape = OzerTheme.shapes.cardLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.width(FEATURED_WIDTH),
    ) {
        Column(
            modifier = Modifier
                .heightIn(min = 168.dp)
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.skills_quoted, featured.sentence.text),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    featured.skill.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onTry(featured.sentence) }) {
                    Icon(painterResource(OzerIcons.Play), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.skills_try))
                }
            }
        }
    }
}

/** "עוד לא נוסו": a skill's icon and name; a tap opens its page. */
@Composable
private fun SkillTile(skill: Skill, index: Int, onOpen: (Skill) -> Unit) {
    Column(
        modifier = Modifier
            .width(TILE_WIDTH)
            .clickable { onOpen(skill) }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconContainer(
            icon = OzerIcons.byName(skill.icon),
            index = index,
            size = 88.dp,
            iconSize = 36.dp,
            shape = OzerTheme.shapes.card,
        )
        Text(skill.name, style = MaterialTheme.typography.titleSmall)
    }
}

/** "לפי נושא": a topic as a tonal button with its icon. */
@Composable
private fun TopicButton(topic: SkillTopic, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painterResource(OzerIcons.byName(topic.icon)),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(topic.name, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun SearchResults(skills: List<Skill>, actions: SkillsActions, modifier: Modifier) {
    if (skills.isEmpty()) {
        EmptyState(
            icon = OzerIcons.Search,
            title = stringResource(R.string.skills_none_title),
            body = stringResource(R.string.skills_none_body),
            modifier = modifier,
        )
        return
    }
    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        itemsIndexed(skills, key = { _, skill -> skill.id }) { index, skill ->
            SkillRow(skill, index, skills.size, actions.onOpenSkill)
        }
    }
}

/**
 * A list in full (docs/design/screens.md §8): every sentence worth trying, every skill not tried yet, or the skills of a
 * topic. [title] is the row's or the topic's.
 */
@Composable
fun SkillsListScreen(
    title: String,
    list: SkillsList,
    state: SkillsUiState,
    actions: SkillsActions,
    modifier: Modifier = Modifier,
) {
    val tries = rememberTries(actions.onTry)
    Scaffold(modifier = modifier, topBar = { OzerTopBar(title = title, onBack = actions.onBack) }) { padding ->
        val catalog = state.catalog
        if (catalog == null) {
            Loading(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            if (list == SkillsList.Featured) {
                val featured = catalog.featured
                itemsIndexed(featured, key = { _, it -> it.skill.id }) { index, item ->
                    SentenceRow(item.sentence, index, featured.size, tries::request, skillName = item.skill.name)
                }
            } else {
                val skills = when (list) {
                    SkillsList.Untried -> catalog.untried
                    is SkillsList.Topic -> catalog.inTopic(list.id)
                    SkillsList.Featured -> emptyList()
                }
                itemsIndexed(skills, key = { _, skill -> skill.id }) { index, skill ->
                    SkillRow(skill, index, skills.size, actions.onOpenSkill)
                }
            }
        }
    }
    tries.Dialog()
}

/** The title of [list]: its row's name, or the topic's. */
@Composable
fun titleOf(list: SkillsList, catalog: SkillsCatalog?): String = when (list) {
    SkillsList.Featured -> stringResource(R.string.skills_featured)

    SkillsList.Untried -> stringResource(R.string.skills_untried)

    is SkillsList.Topic -> catalog?.topics?.firstOrNull { it.id == list.id }?.name
        ?: stringResource(R.string.skills_title)
}

private const val ROW_ITEMS = 8
private val FEATURED_WIDTH = 280.dp
private val TILE_WIDTH = 104.dp
