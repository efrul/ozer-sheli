@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.updates

import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.common.ConnectedChoice
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import io.github.efrul.ozersheli.ui.settings.SettingRow
import io.github.efrul.ozersheli.ui.settings.SwitchRow
import io.github.efrul.ozersheli.updates.AppFailure
import io.github.efrul.ozersheli.updates.AppUpdate
import io.github.efrul.ozersheli.updates.AppUpdateStatus
import io.github.efrul.ozersheli.updates.CheckError
import io.github.efrul.ozersheli.updates.CheckErrorKind
import io.github.efrul.ozersheli.updates.PackRejection
import io.github.efrul.ozersheli.updates.PackUpdateItem
import io.github.efrul.ozersheli.updates.UpdateOwner
import io.github.efrul.ozersheli.updates.UpdateSources
import io.github.efrul.ozersheli.updates.UpdatesState
import java.time.Instant
import java.time.ZoneId

/** What [UpdatesScreen] shows. */
@Immutable
data class UpdatesUiState(
    /** False until [settings] were read: with the defaults first, the choices changed by themselves on every opening. */
    val loaded: Boolean = false,
    val version: String = "",
    val settings: UpdateSettings = UpdateSettings(),
    val updates: UpdatesState = UpdatesState(),
    /** For "נבדק לאחרונה"; tests pin it. */
    val zone: ZoneId = ZoneId.systemDefault(),
)

@Immutable
data class UpdatesActions(
    val onCheckNow: () -> Unit = {},
    /** [force]: download now even on a metered network. */
    val onDownload: (force: Boolean) -> Unit = {},
    val onInstall: () -> Unit = {},
    val onNotes: (String) -> Unit = {},
    val onUpdatePack: (String) -> Unit = {},
    val onMode: (UpdateMode) -> Unit = {},
    val onChannel: (UpdateChannel) -> Unit = {},
    val onWifiOnly: (Boolean) -> Unit = {},
    val onSource: (String?) -> Unit = {},
)

/**
 * Updates (docs/design/screens.md §12, docs/platform/updates.md): the installed version and the last check, a newer
 * app version, newer versions of installed packs, and the checker's settings.
 */
@Composable
fun UpdatesScreen(state: UpdatesUiState, actions: UpdatesActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var editSource by remember { mutableStateOf(false) }
    val updates = state.updates
    val off = state.settings.mode == UpdateMode.OFF
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.updates_title), onBack = onBack) },
    ) { padding ->
        if (!state.loaded) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item("status") { StatusCard(state, actions.onCheckNow) }
            updates.app?.let { app ->
                item("app") { AppUpdateCard(app, updates.owner, actions) }
            }
            val packsChecked = updates.lastCheckAt != null && updates.error == null
            if (!off && (updates.packs.isNotEmpty() || packsChecked)) {
                item("packs-title") { SectionTitle(stringResource(R.string.updates_packs)) }
                item("packs") {
                    RowGroup {
                        if (updates.packs.isEmpty()) {
                            GroupRow(title = stringResource(R.string.updates_packs_none), icon = OzerIcons.Check)
                        }
                        updates.packs.forEach { pack ->
                            PackUpdateRow(pack, onUpdate = { actions.onUpdatePack(pack.id) })
                        }
                    }
                }
            }
            item("settings-title") { SectionTitle(stringResource(R.string.updates_settings)) }
            item("mode") {
                Choice(
                    title = stringResource(R.string.updates_mode),
                    options = UpdateMode.entries,
                    selected = state.settings.mode,
                    label = { stringResource(modeLabel(it)) },
                    body = stringResource(modeBody(state.settings.mode)),
                    onSelect = actions.onMode,
                )
            }
            item("channel") {
                Choice(
                    title = stringResource(R.string.updates_channel_title),
                    options = UpdateChannel.entries,
                    selected = state.settings.channel,
                    label = { stringResource(channelLabel(it)) },
                    body = null,
                    onSelect = actions.onChannel,
                )
            }
            item("more") {
                RowGroup(Modifier.padding(top = 8.dp)) {
                    SwitchRow(
                        title = stringResource(R.string.updates_wifi_only),
                        body = stringResource(R.string.updates_wifi_only_body),
                        checked = state.settings.wifiOnly,
                        onChange = actions.onWifiOnly,
                    )
                    SettingRow(
                        title = stringResource(R.string.updates_source),
                        body = state.settings.sourceUrl ?: stringResource(R.string.updates_source_default),
                        onClick = { editSource = true },
                    )
                }
            }
        }
    }
    if (editSource) {
        SourceDialog(
            current = state.settings.sourceUrl,
            onSave = {
                editSource = false
                actions.onSource(it)
            },
            onDismiss = { editSource = false },
        )
    }
}

@Composable
private fun StatusCard(state: UpdatesUiState, onCheckNow: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val updates = state.updates
    val off = state.settings.mode == UpdateMode.OFF
    Surface(
        shape = OzerTheme.shapes.cardLarge,
        color = colors.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconContainer(
                    icon = OzerIcons.Update,
                    size = 48.dp,
                    iconSize = 24.dp,
                    containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.updates_current, ltr(state.version)),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        stringResource(R.string.updates_channel, stringResource(channelLabel(state.settings.channel))) +
                            " · " + lastCheck(updates.lastCheckAt, state.zone),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            when {
                off -> Text(stringResource(R.string.updates_off_body), style = MaterialTheme.typography.bodyMedium)

                updates.checking -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LoadingIndicator(Modifier.size(32.dp))
                    Text(stringResource(R.string.updates_checking), style = MaterialTheme.typography.bodyMedium)
                }

                updates.error != null -> ErrorNotice(updates.error)

                updates.lastCheckAt != null && updates.app == null ->
                    Text(stringResource(R.string.updates_up_to_date), style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = onCheckNow,
                enabled = !off && !updates.checking,
                modifier = Modifier.align(Alignment.End),
            ) { Text(stringResource(R.string.updates_check_now)) }
        }
    }
}

@Composable
private fun lastCheck(at: Long?, zone: ZoneId): String {
    if (at == null) return stringResource(R.string.updates_never_checked)
    val time = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()
    return stringResource(
        R.string.updates_last_check,
        HebrewDates.dayMonth(time.toLocalDate()) + ", " + HebrewDates.time(time.toLocalTime()),
    )
}

@Composable
private fun ErrorNotice(error: CheckError) {
    val colors = MaterialTheme.colorScheme
    // A channel with nothing in it yet is expected (stable before the first final release, docs/platform/updates.md
    // §2): information, not an alarm.
    val expected = error.kind == CheckErrorKind.PRIVATE_REPOSITORY
    Notice(
        icon = if (expected) OzerIcons.Info else OzerIcons.Report,
        text = errorText(error),
        container = if (expected) colors.secondaryContainer else colors.errorContainer,
        content = if (expected) colors.onSecondaryContainer else colors.onErrorContainer,
    )
}

@Composable
private fun errorText(error: CheckError): String = when (error.kind) {
    CheckErrorKind.NETWORK -> stringResource(R.string.updates_error_network)
    CheckErrorKind.PRIVATE_REPOSITORY -> stringResource(R.string.updates_error_no_feed)
    CheckErrorKind.NOT_FOUND -> stringResource(R.string.updates_error_not_found)
    CheckErrorKind.HTTP -> stringResource(R.string.updates_error_http, error.code ?: 0)
    CheckErrorKind.BAD_FEED -> stringResource(R.string.updates_error_feed)
    CheckErrorKind.UNSUPPORTED_FORMAT -> stringResource(R.string.updates_error_format)
    CheckErrorKind.BAD_CATALOG -> stringResource(R.string.updates_error_catalog)
    CheckErrorKind.BAD_SOURCE -> stringResource(R.string.updates_error_source)
}

@Composable
private fun Notice(@DrawableRes icon: Int, text: String, container: Color, content: Color) {
    Surface(shape = OzerTheme.shapes.card, color = container, contentColor = content) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AppUpdateCard(app: AppUpdate, owner: UpdateOwner, actions: UpdatesActions) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    Surface(
        shape = OzerTheme.shapes.cardLarge,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconContainer(
                    icon = OzerIcons.Sparkle,
                    size = 48.dp,
                    iconSize = 24.dp,
                    index = 1,
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.updates_app_available, ltr(app.version)),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        stringResource(R.string.updates_app_size, Formatter.formatShortFileSize(context, app.size)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            when (owner) {
                UpdateOwner.Obtainium -> ManagedElsewhere(
                    "Obtainium",
                    stringResource(R.string.updates_managed_obtainium),
                )

                is UpdateOwner.OtherInstaller ->
                    ManagedElsewhere(owner.label, stringResource(R.string.updates_managed_other, owner.label))

                is UpdateOwner.InApp -> AppStatus(app.status)
            }
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.notesUrl?.let { url ->
                    TextButton(onClick = { actions.onNotes(url) }) {
                        Icon(
                            painterResource(OzerIcons.OpenInNew),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(18.dp),
                        )
                        Text(stringResource(R.string.updates_notes))
                    }
                }
                if (owner is UpdateOwner.InApp) AppAction(app.status, actions)
            }
        }
    }
}

@Composable
private fun ManagedElsewhere(installer: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.updates_managed_by, installer), style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AppStatus(status: AppUpdateStatus) {
    val text = when (status) {
        AppUpdateStatus.Available -> null

        AppUpdateStatus.WaitingForWifi -> stringResource(R.string.updates_waiting_wifi)

        is AppUpdateStatus.Downloading -> {
            LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
            stringResource(R.string.updates_downloading, (status.progress * 100).toInt())
        }

        AppUpdateStatus.Ready -> stringResource(R.string.updates_ready)

        AppUpdateStatus.Installing -> stringResource(R.string.updates_installing)

        is AppUpdateStatus.NeedsNewerAndroid -> stringResource(R.string.updates_needs_android, status.minSdk)

        AppUpdateStatus.SignedByAnotherKey -> stringResource(R.string.updates_other_key)

        is AppUpdateStatus.Failed -> stringResource(
            when (status.reason) {
                AppFailure.DOWNLOAD -> R.string.updates_failed_download
                AppFailure.NOT_FOUND -> R.string.updates_failed_not_found
                AppFailure.VERIFICATION -> R.string.updates_failed_verification
                AppFailure.INSTALL -> R.string.updates_failed_install
            },
        )
    }
    text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun AppAction(status: AppUpdateStatus, actions: UpdatesActions) {
    when (status) {
        AppUpdateStatus.Available -> Button(onClick = { actions.onDownload(false) }) {
            Text(stringResource(R.string.updates_download))
        }

        AppUpdateStatus.WaitingForWifi -> Button(onClick = { actions.onDownload(true) }) {
            Text(stringResource(R.string.updates_download_now))
        }

        AppUpdateStatus.Ready -> Button(onClick = actions.onInstall) { Text(stringResource(R.string.updates_install)) }

        is AppUpdateStatus.Failed -> Button(
            onClick = if (status.reason == AppFailure.INSTALL) actions.onInstall else ({ actions.onDownload(true) }),
        ) { Text(stringResource(R.string.updates_retry)) }

        AppUpdateStatus.Installing -> LoadingIndicator(Modifier.size(40.dp))

        is AppUpdateStatus.Downloading, is AppUpdateStatus.NeedsNewerAndroid, AppUpdateStatus.SignedByAnotherKey -> Unit
    }
}

@Composable
private fun PackUpdateRow(pack: PackUpdateItem, onUpdate: () -> Unit) {
    val details = buildList {
        add(stringResource(R.string.updates_pack_versions, ltr(pack.version), ltr(pack.installedVersion)))
        if (!pack.signed) add(stringResource(R.string.updates_pack_unsigned))
        pack.failure?.let { add(stringResource(rejectionText(it))) }
    }.joinToString(" · ")
    val description = stringResource(R.string.updates_pack_update_named, pack.title)
    GroupRow(
        title = pack.title,
        detail = details,
        icon = OzerIcons.Extension,
        detailColor = if (pack.failure != null) MaterialTheme.colorScheme.error else Color.Unspecified,
        trailing = {
            if (pack.busy) {
                LoadingIndicator(Modifier.size(40.dp))
            } else {
                FilledTonalButton(
                    onClick = onUpdate,
                    modifier = Modifier.semantics { contentDescription = description },
                ) {
                    Text(stringResource(R.string.updates_pack_update))
                }
            }
        },
    )
}

private fun rejectionText(reason: PackRejection): Int = when (reason) {
    PackRejection.DOWNLOAD -> R.string.updates_pack_failed_download
    PackRejection.MISMATCH -> R.string.updates_pack_failed_mismatch
    PackRejection.SIGNATURE -> R.string.updates_pack_failed_signature
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    body: String?,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        ConnectedChoice(options = options, selected = selected, label = label, onSelect = onSelect)
        body?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun modeLabel(mode: UpdateMode): Int = when (mode) {
    UpdateMode.AUTOMATIC -> R.string.updates_mode_automatic
    UpdateMode.ASK -> R.string.updates_mode_ask
    UpdateMode.OFF -> R.string.updates_mode_off
}

private fun modeBody(mode: UpdateMode): Int = when (mode) {
    UpdateMode.AUTOMATIC -> R.string.updates_mode_automatic_body
    UpdateMode.ASK -> R.string.updates_mode_ask_body
    UpdateMode.OFF -> R.string.updates_mode_off_body
}

private fun channelLabel(channel: UpdateChannel): Int = when (channel) {
    UpdateChannel.STABLE -> R.string.settings_channel_stable
    UpdateChannel.BETA -> R.string.settings_channel_beta
}

/** The update source: empty for the project's GitHub Releases; `{channel}` stands for stable or beta. */
@Composable
private fun SourceDialog(current: String?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val valid = text.isBlank() || UpdateSources.isAllowed(UpdateSources.feedUrl(UpdateChannel.STABLE, text))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.updates_source)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.updates_source_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = !valid,
                    supportingText = if (valid) null else ({ Text(stringResource(R.string.updates_error_source)) }),
                    placeholder = { Text("https://…/{channel}/update.json") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    // A URL reads left to right, also inside a right-to-left screen.
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim().ifEmpty { null }) }, enabled = valid) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (current != null) {
                    TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.updates_source_reset)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
