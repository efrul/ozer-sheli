package io.github.efrul.ozersheli.ui.packs

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackSummary
import io.github.efrul.ozersheli.packs.SignatureStatus
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons

/**
 * What [PackInstaller] has to show: a file that is being read, what could not be read, the review of a pack before it is
 * added or updated, or a toast.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PackImportSheet(state: PackImportUi, onInstall: () -> Unit, onDismiss: () -> Unit) {
    when (state) {
        PackImportUi.Reading -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { LoadingIndicator() },
            title = { Text(stringResource(R.string.pack_reading)) },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        )

        is PackImportUi.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(painterResource(OzerIcons.Report), contentDescription = null) },
            title = { Text(stringResource(R.string.pack_error_title)) },
            text = { Text(addressedString(state.message)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        )

        is PackImportUi.Installed -> DoneToast(state, stringResource(R.string.pack_installed, state.name), onDismiss)

        is PackImportUi.Done -> DoneToast(state, state.message, onDismiss)

        is PackImportUi.Review -> PackReview(state, onInstall, onDismiss)
    }
}

@Composable
private fun DoneToast(key: PackImportUi, message: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(key) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        onDismiss()
    }
}

/**
 * The review of a pack (docs/design/screens.md §8), in the words of someone who will use it: who signed it, what can be
 * asked with it, and what it does on the phone. The ids it uses are at the end, for whoever wants them.
 */
@Composable
private fun PackReview(review: PackImportUi.Review, onInstall: () -> Unit, onDismiss: () -> Unit) {
    val candidate = review.candidate
    val summary = candidate.summary
    val version = stringResource(R.string.skills_version, ltr(summary.version))
    Panel(
        onDismiss = onDismiss,
        title = stringResource(
            when {
                !candidate.installable -> R.string.pack_cannot_title
                review.replacesVersion != null -> R.string.pack_replace_title
                else -> R.string.pack_add_title
            },
            summary.name,
        ),
        detail = review.replacesVersion
            ?.let { "$version · " + stringResource(R.string.pack_replaces_version, ltr(it)) }
            ?: version,
        full = true,
        footer = {
            PanelButtons(
                confirm = when {
                    !candidate.installable -> null
                    candidate.status == SignatureStatus.VERIFIED -> stringResource(R.string.pack_install)
                    else -> stringResource(R.string.pack_install_anyway)
                },
                dismiss = stringResource(if (candidate.installable) R.string.action_cancel else R.string.action_close),
                onConfirm = onInstall,
                onDismiss = onDismiss,
            )
        },
    ) {
        RowGroup { SignatureRow(candidate) }
        summary.description?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 12.dp),
            )
        }
        GroupTitle(stringResource(R.string.pack_review_say))
        RowGroup {
            val examples = summary.tools.filter { it.example != null }
            examples.take(EXAMPLES).forEach { tool ->
                GroupRow(stringResource(R.string.skills_quoted, tool.example.orEmpty()), plainIcon = OzerIcons.Chat)
            }
            // A pack of an old version may have tools without examples: their names are all there is to show.
            val rest = summary.tools.drop(if (examples.isEmpty()) 0 else EXAMPLES).mapNotNull { it.name }.distinct()
            if (rest.isNotEmpty()) {
                GroupRow(
                    title = stringResource(
                        if (examples.isEmpty()) R.string.pack_review_tools else R.string.pack_review_more,
                    ),
                    detail = rest.joinToString(" · "),
                    plainIcon = OzerIcons.List,
                )
            }
        }
        GroupTitle(stringResource(R.string.pack_review_does))
        RowGroup { phoneFacts(summary).forEach { GroupRow(it.title, detail = it.detail, plainIcon = it.icon) } }
        Spacer(Modifier.height(4.dp))
    }
}

private class PhoneFact(@DrawableRes val icon: Int, val title: String, val detail: String? = null)

@Composable
private fun phoneFacts(summary: PackSummary): List<PhoneFact> = buildList {
    val access = Access.of(summary.permissions)
    if (access.isEmpty()) {
        add(PhoneFact(OzerIcons.Check, stringResource(R.string.pack_review_no_access)))
    } else {
        val names = access.map { stringResource(it.label) }.joinToString(", ")
        add(PhoneFact(OzerIcons.Shield, stringResource(R.string.pack_review_access), names))
    }
    if (summary.intentTools > 0) {
        add(PhoneFact(OzerIcons.OpenInNew, stringResource(R.string.pack_review_intents), summary.components.lines()))
    }
    if (summary.queriedApps.isNotEmpty()) {
        add(PhoneFact(OzerIcons.Apps, stringResource(R.string.pack_review_queries), summary.queriedApps.lines()))
    }
    if (summary.providers.isNotEmpty()) {
        add(PhoneFact(OzerIcons.Storage, stringResource(R.string.pack_review_providers), summary.providers.lines()))
    }
    if (summary.overrides.isNotEmpty()) {
        add(PhoneFact(OzerIcons.Update, stringResource(R.string.pack_review_overrides), summary.overrides.lines()))
    }
    if (summary.builtins.isNotEmpty()) {
        add(PhoneFact(OzerIcons.Extension, stringResource(R.string.pack_review_builtins), summary.builtins.lines()))
    }
}

private fun List<String>.lines(): String? = joinToString(", ").takeIf { it.isNotEmpty() }?.let(::ltr)

/**
 * Who signed the pack, always shown: a clear warning when the app cannot tell, in the error colors when the pack will not
 * be installed at all.
 */
@Composable
fun SignatureRow(candidate: PackCandidate) {
    val text = if (candidate.claimsReservedId) {
        SignatureText(R.string.pack_sig_reserved, R.string.pack_sig_reserved_body)
    } else {
        signatureText(candidate.status)
    }
    GroupRow(
        title = stringResource(text.title),
        detail = stringResource(text.body),
        icon = OzerIcons.Shield,
        strong = true,
        tone = when {
            !candidate.installable -> RowTone.ERROR
            candidate.status == SignatureStatus.VERIFIED -> RowTone.HIGHLIGHT
            else -> RowTone.NOTICE
        },
    )
}

private class SignatureText(@StringRes val title: Int, @StringRes val body: Int)

private fun signatureText(status: SignatureStatus) = when (status) {
    SignatureStatus.VERIFIED -> SignatureText(R.string.pack_sig_verified, R.string.pack_sig_verified_body)
    SignatureStatus.UNSIGNED -> SignatureText(R.string.pack_sig_unsigned, R.string.pack_sig_unsigned_body)
    SignatureStatus.NO_KEY -> SignatureText(R.string.pack_sig_no_key, R.string.pack_sig_no_key_body)
    SignatureStatus.INVALID -> SignatureText(R.string.pack_sig_invalid, R.string.pack_sig_invalid_body)
}

/** Sentences the review shows in full; the rest are the names of what can be asked. */
private const val EXAMPLES = 4
