@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.settings

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackCandidate
import io.github.efrul.ozersheli.packs.PackTrust
import io.github.efrul.ozersheli.packs.SignatureStatus
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.addressedString

@Composable
internal fun InstalledPackRow(pack: InstalledPack, onRemove: () -> Unit, onRollback: (() -> Unit)? = null) {
    val trust = stringResource(
        if (pack.trust ==
            PackTrust.OFFICIAL
        ) {
            R.string.pack_trust_official
        } else {
            R.string.pack_trust_imported
        },
    )
    ListItem(
        supportingContent = { Text(stringResource(R.string.pack_row_body, ltr(pack.version), trust)) },
        trailingContent = {
            Row {
                if (onRollback != null) {
                    IconButton(onClick = onRollback) {
                        Icon(
                            painterResource(OzerIcons.History),
                            contentDescription = stringResource(R.string.pack_rollback_named, pack.name),
                        )
                    }
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        painterResource(OzerIcons.Delete),
                        contentDescription = stringResource(R.string.pack_remove_named, pack.name),
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(pack.name) }
}

/** The import review (docs/design/screens.md §8): what the pack adds, what it may do, and what its signature says. */
@Composable
fun PackImportDialog(state: PackImportUi, onInstall: () -> Unit, onDismiss: () -> Unit) {
    when (state) {
        PackImportUi.Reading -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { LoadingIndicator(Modifier.size(48.dp)) },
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

        is PackImportUi.Installed -> {
            val context = LocalContext.current
            val message = stringResource(R.string.pack_installed, state.name)
            LaunchedEffect(state) {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }

        is PackImportUi.Done -> {
            val context = LocalContext.current
            LaunchedEffect(state) {
                Toast.makeText(context, state.message, Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }

        is PackImportUi.Review -> ReviewDialog(state, onInstall, onDismiss)
    }
}

@Composable
private fun ReviewDialog(review: PackImportUi.Review, onInstall: () -> Unit, onDismiss: () -> Unit) {
    val candidate = review.candidate
    val summary = candidate.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(summary.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.pack_review_id, summary.id, summary.version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                summary.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                SignatureNotice(candidate)
                ReviewFact(
                    stringResource(R.string.pack_review_tools, summary.tools.size),
                    summary.tools.joinToString(", ") { it.name ?: it.id },
                )
                if (summary.builtins.isNotEmpty()) {
                    ReviewFact(stringResource(R.string.pack_review_builtins), summary.builtins.joinToString(", "))
                }
                if (summary.queriedApps.isNotEmpty()) {
                    ReviewFact(stringResource(R.string.pack_review_queries), summary.queriedApps.joinToString(", "))
                }
                if (summary.providers.isNotEmpty()) {
                    ReviewFact(stringResource(R.string.pack_review_providers), summary.providers.joinToString(", "))
                }
                if (summary.components.isNotEmpty()) {
                    ReviewFact(stringResource(R.string.pack_review_components), summary.components.joinToString(", "))
                }
                if (summary.intentTools > 0) {
                    ReviewFact(
                        stringResource(R.string.pack_review_intents),
                        stringResource(R.string.pack_review_intents_body),
                    )
                }
                if (summary.permissions.isNotEmpty()) {
                    ReviewFact(
                        stringResource(R.string.pack_review_permissions),
                        summary.permissions.joinToString(", ") { it.substringAfterLast('.') },
                    )
                }
                if (summary.overrides.isNotEmpty()) {
                    ReviewFact(stringResource(R.string.pack_review_overrides), summary.overrides.joinToString(", "))
                }
                review.replacesVersion?.let {
                    Text(
                        stringResource(R.string.pack_review_replaces, ltr(it)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            if (candidate.installable) {
                Button(onClick = onInstall) {
                    Text(
                        stringResource(
                            if (candidate.status ==
                                SignatureStatus.VERIFIED
                            ) {
                                R.string.pack_install
                            } else {
                                R.string.pack_install_anyway
                            },
                        ),
                    )
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
        dismissButton = if (candidate.installable) {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
        } else {
            null
        },
    )
}

@Composable
private fun ReviewFact(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Signature status, always shown: a clear warning when the app cannot vouch for the pack, in the error container when
 * the pack will not be installed at all.
 */
@Composable
fun SignatureNotice(candidate: PackCandidate, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (container, content, iconTint) = when {
        !candidate.installable -> Triple(colors.errorContainer, colors.onErrorContainer, colors.onErrorContainer)

        candidate.status == SignatureStatus.VERIFIED ->
            Triple(colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer)

        // Not tertiary: its hue changes with the preset, and in some (Expressive) it is green, which reads as "safe".
        // The caution is the error color on the icon, over a neutral surface.
        else -> Triple(colors.surfaceContainerHighest, colors.onSurface, colors.error)
    }
    val notice = if (candidate.claimsReservedId) {
        SignatureText(OzerIcons.Report, R.string.pack_sig_reserved, R.string.pack_sig_reserved_body)
    } else {
        signatureText(candidate.status)
    }
    Surface(
        shape = OzerTheme.shapes.card,
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(painterResource(notice.icon), contentDescription = null, Modifier.size(24.dp), tint = iconTint)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(notice.title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(notice.body), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private class SignatureText(@DrawableRes val icon: Int, @StringRes val title: Int, @StringRes val body: Int)

private fun signatureText(status: SignatureStatus) = when (status) {
    SignatureStatus.VERIFIED -> SignatureText(
        OzerIcons.CheckCircle,
        R.string.pack_sig_verified,
        R.string.pack_sig_verified_body,
    )

    SignatureStatus.UNSIGNED -> SignatureText(
        OzerIcons.Report,
        R.string.pack_sig_unsigned,
        R.string.pack_sig_unsigned_body,
    )

    SignatureStatus.NO_KEY -> SignatureText(OzerIcons.Report, R.string.pack_sig_no_key, R.string.pack_sig_no_key_body)

    SignatureStatus.INVALID -> SignatureText(
        OzerIcons.Report,
        R.string.pack_sig_invalid,
        R.string.pack_sig_invalid_body,
    )
}
