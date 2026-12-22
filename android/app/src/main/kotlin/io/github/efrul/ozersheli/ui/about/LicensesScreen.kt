package io.github.efrul.ozersheli.ui.about

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "רישיונות קוד פתוח" (docs/design/screens.md §12): what others made and is in the app, each with what it is for and its
 * license. A tap opens the license.
 */
@Composable
fun LicensesScreen(onOpen: (Component) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.licenses_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item(key = "intro") { Explanation(stringResource(R.string.licenses_intro)) }
            items(COMPONENTS, key = { (title, _) -> title }) { (title, components) ->
                GroupTitle(stringResource(title))
                RowGroup {
                    components.forEach { component ->
                        GroupRow(
                            title = ltr(component.name),
                            detail = stringResource(component.use) + "\n" + ltr(component.license),
                            trailingIcon = OzerIcons.Forward,
                            onClick = { onOpen(component) },
                        )
                    }
                }
            }
        }
    }
}

/** One component: who made it, a link to it, and the full text of its license, in the language it is written in. */
@Composable
fun LicenseScreen(component: Component, onSite: (String) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val text by produceState(emptyList(), component) {
        value = withContext(Dispatchers.IO) { paragraphs(licenseText(context, component)) }
    }
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.licenses_one), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item(key = "component") {
                RowGroup(Modifier.padding(top = 6.dp)) {
                    GroupRow(
                        title = ltr(component.name),
                        detail = stringResource(component.use) + "\n" + ltr(component.by),
                    )
                    GroupRow(
                        title = stringResource(R.string.licenses_site),
                        detail = ltr(component.site.removePrefix("https://")),
                        trailingIcon = OzerIcons.OpenInNew,
                        onClick = { onSite(component.site) },
                    )
                }
                component.note?.let { Explanation(stringResource(it)) }
                GroupTitle(ltr(component.license))
            }
            items(text) { paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    textAlign = TextAlign.Left,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                        .padding(bottom = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun Explanation(text: String) = Text(
    text = text,
    style = rowDetailStyle,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier
        .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
        .padding(top = 8.dp),
)

internal fun licenseText(context: Context, component: Component): String =
    context.assets.open("licenses/${component.text}").bufferedReader().use { it.readText() }

/**
 * The paragraphs of a license, to be broken into lines by the width of the screen: in the file, a long line is broken
 * at 80 columns or so. A short line (a heading, a line of its own) stays one, and a line of dashes is left out.
 */
internal fun paragraphs(text: String): List<String> = text.split(EMPTY_LINE).map { paragraph ->
    val lines = paragraph.lines().map { it.trim().replace(SPACES, " ") }.filterNot { line -> line.all { it == '-' } }
    buildString {
        lines.forEachIndexed { index, line ->
            append(line)
            if (index < lines.lastIndex) append(if (line.length < BROKEN_LINE) '\n' else ' ')
        }
    }
}.filter { it.isNotEmpty() }

private val EMPTY_LINE = Regex("""\R\s*\R""")
private val SPACES = Regex(" +")
private const val BROKEN_LINE = 50
