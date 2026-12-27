package io.github.efrul.ozersheli.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.wiki.WikiFile
import java.time.format.DateTimeFormatter

/**
 * The files of the Hebrew Wikipedia that Kiwix makes, from the smallest. Each address leads to the newest file of its
 * kind, and is opened in the browser: the app itself downloads nothing (ADR-0023).
 */
enum class WikiDownload(@StringRes val title: Int, @StringRes val body: Int, val url: String) {
    TOP(R.string.wiki_top, R.string.wiki_top_body, "https://download.kiwix.org/zim/wikipedia_he_top_mini.zim"),
    OPENINGS(
        R.string.wiki_openings,
        R.string.wiki_openings_body,
        "https://download.kiwix.org/zim/wikipedia_he_all_mini.zim",
    ),
    FULL(R.string.wiki_full, R.string.wiki_full_body, "https://download.kiwix.org/zim/wikipedia_he_all_nopic.zim"),
}

/** "ויקיפדיה בלי רשת" (docs/design/screens.md §12): the file on the phone that answers are read from, and where one is. */
@Composable
internal fun WikiPage(state: SettingsUiState, actions: SettingsActions) {
    RowGroup {
        when (val file = state.wiki) {
            WikiFile.None -> SettingRow(
                title = stringResource(R.string.wiki_pick),
                body = stringResource(R.string.wiki_pick_body),
                onClick = actions.onPickWiki,
            )

            is WikiFile.Ready -> {
                GroupRow(
                    icon = OzerIcons.Book,
                    title = file.title ?: stringResource(R.string.wiki_untitled),
                    detail = listOfNotNull(
                        file.date?.let { stringResource(R.string.wiki_date, MONTH.format(it)) },
                        fileSize(file.bytes),
                    ).joinToString(" · "),
                )
                SettingRow(
                    title = stringResource(R.string.wiki_replace),
                    body = stringResource(R.string.wiki_replace_body),
                    onClick = actions.onPickWiki,
                )
                SettingRow(
                    title = stringResource(R.string.wiki_forget),
                    body = stringResource(R.string.wiki_forget_body),
                    onClick = actions.onForgetWiki,
                )
            }

            else -> {
                ProblemRow(file, actions.onPickWiki)
                SettingRow(
                    title = stringResource(R.string.wiki_forget),
                    body = stringResource(R.string.wiki_forget_body),
                    onClick = actions.onForgetWiki,
                )
            }
        }
        state.wikiRefused?.let { ProblemRow(it, actions.onPickWiki, refused = true) }
    }
    GroupTitle(stringResource(R.string.wiki_download))
    RowGroup {
        WikiDownload.entries.forEach { file ->
            GroupRow(
                title = stringResource(file.title),
                detail = stringResource(file.body),
                trailingIcon = OzerIcons.OpenInNew,
                onClick = { actions.onDownloadWiki(file) },
            )
        }
    }
}

/**
 * A file that is not where it was, or does not open, with a button that picks another. One that was [refused] was only
 * just picked, and is not the one in use.
 */
@Composable
private fun ProblemRow(file: WikiFile, onPick: () -> Unit, refused: Boolean = false) {
    val gone = file == WikiFile.Gone
    GroupRow(
        title = stringResource(
            when {
                refused -> R.string.wiki_refused
                gone -> R.string.wiki_gone
                else -> R.string.wiki_damaged
            },
        ),
        detail = stringResource(if (gone) R.string.wiki_gone_body else R.string.wiki_damaged_body),
        tone = RowTone.ERROR,
        trailing = {
            RowButton(
                stringResource(if (refused) R.string.wiki_pick_other else R.string.wiki_pick_again),
                RowTone.ERROR,
            )
        },
        onClick = onPick,
    )
}

/** A size as the phone writes it: "820 MB". */
@Composable
internal fun fileSize(bytes: Long): String =
    HebrewLocale.ltr(Formatter.formatShortFileSize(LocalContext.current, bytes))

/**
 * Opens the system's picker of files, for a file of Wikipedia that is on the phone itself. Android has no type for `.zim`,
 * so it shows every file; a file that is only in a cloud is not offered, since it would be downloaded for each answer.
 */
@Composable
fun rememberWikiPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val picker = rememberLauncherForActivityResult(OpenLocalDocument()) { uri -> uri?.let(onPicked) }
    return { picker.launch(arrayOf("*/*")) }
}

private class OpenLocalDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", HebrewLocale.locale)
