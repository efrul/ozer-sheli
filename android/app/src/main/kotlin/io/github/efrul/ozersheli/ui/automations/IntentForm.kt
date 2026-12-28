package io.github.efrul.ozersheli.ui.automations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupCodeRow
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.executors.IntentSend
import io.github.efrul.ozersheli.ui.automations.IntentDraft.Extra
import io.github.efrul.ozersheli.ui.automations.IntentDraft.Kind
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu

/**
 * An intent written by hand, for what no other row offers: a screen, a broadcast or a service, with every part that an
 * intent has. [given] is the one being changed. [onMade] gets the step as it is now, or null while it is not whole, and
 * [failed] is why the last try did not work.
 */
@Composable
internal fun ColumnScope.IntentForm(given: PlanCall?, picks: AppPicks, failed: String?, onMade: (PlanCall?) -> Unit) {
    val start = remember { given?.let(IntentDraft::of) ?: IntentDraft() }
    var draft by rememberSaveable { mutableStateOf(start) }
    var more by rememberSaveable {
        mutableStateOf(listOf(start.type, start.categories, start.flags).any(String::isNotEmpty))
    }
    val screen = draft.how == IntentSend.SCREEN
    // What it opens on this phone; null until that is known.
    val opens by produceState<Pair<IntentDraft, String?>?>(null, draft) {
        value = draft.intent()?.takeIf { screen }?.let { draft to picks.opens(it) }
    }
    val found = opens?.takeIf { it.first == draft }?.second
    LaunchedEffect(draft, found) { onMade(draft.call(name = found ?: draft.action.ifBlank { draft.data })) }

    Quiet(stringResource(R.string.intent_about), Modifier.padding(bottom = 12.dp))
    Choices(HOWS.keys.toList(), draft.how, { stringResource(HOWS.getValue(it)) }) { draft = draft.copy(how = it) }
    TitleField(draft.label, stringResource(R.string.intent_label), { draft = draft.copy(label = it) })
    RowGroup(Modifier.padding(top = 10.dp)) {
        GroupCodeRow(
            value = draft.action,
            label = stringResource(R.string.intent_action),
            onChange = { draft = draft.copy(action = it) },
            example = "android.intent.action.VIEW",
        )
        GroupCodeRow(
            value = draft.data,
            label = stringResource(R.string.intent_data),
            onChange = { draft = draft.withData(it) },
            example = "https://…",
        )
        GroupCodeRow(
            value = draft.app,
            label = stringResource(R.string.intent_app),
            onChange = { draft = draft.copy(app = it) },
            example = "com.example.app",
        )
        GroupCodeRow(
            value = draft.part,
            label = stringResource(R.string.intent_part),
            onChange = { draft = draft.copy(part = it) },
            example = ".MainActivity",
        )
        if (more) {
            GroupCodeRow(
                value = draft.type,
                label = stringResource(R.string.intent_type),
                onChange = { draft = draft.copy(type = it) },
                example = "text/plain",
            )
            GroupCodeRow(
                value = draft.categories,
                label = stringResource(R.string.intent_categories),
                onChange = { draft = draft.copy(categories = it) },
                example = "DEFAULT BROWSABLE",
            )
            GroupCodeRow(
                value = draft.flags,
                label = stringResource(R.string.intent_flags),
                onChange = { draft = draft.copy(flags = it) },
                example = "NEW_TASK CLEAR_TOP",
            )
        } else {
            GroupRow(
                title = stringResource(R.string.intent_more),
                plainIcon = OzerIcons.ExpandMore,
                tone = RowTone.ACTION,
                onClick = { more = true },
            )
        }
    }
    Extras(draft.extras) { draft = draft.copy(extras = it) }

    val problem = draft.problem
    val said = when {
        failed != null -> failed
        problem == R.string.intent_empty && draft == start -> null
        problem != null -> stringResource(problem)
        !screen || opens?.first != draft -> null
        found == null -> stringResource(R.string.intent_opens_nothing)
        else -> stringResource(R.string.intent_opens, found)
    }
    val wrong = failed != null || (said != null && found == null)
    Quiet(
        text = said.orEmpty(),
        modifier = Modifier
            .padding(top = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        error = wrong,
    )
}

/** The extras, one under another, and a row that adds one. */
@Composable
private fun Extras(extras: List<Extra>, onExtras: (List<Extra>) -> Unit) {
    fun with(index: Int, extra: Extra) = extras.mapIndexed { i, old -> if (i == index) extra else old }
    GroupTitle(stringResource(R.string.intent_extras))
    RowGroup {
        extras.forEachIndexed { index, extra ->
            Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
                GroupCodeRow(
                    value = extra.name,
                    label = stringResource(R.string.intent_extra_name),
                    onChange = { onExtras(with(index, extra.copy(name = it))) },
                    example = "android.intent.extra.TEXT",
                    trailing = {
                        ActionIcon(
                            OzerIcons.Close,
                            stringResource(R.string.intent_extra_remove),
                            { onExtras(extras.filterIndexed { i, _ -> i != index }) },
                        )
                    },
                )
                KindRow(extra.kind) { onExtras(with(index, extra.copy(kind = it))) }
                if (extra.kind == Kind.BOOLEAN) {
                    BooleanRow(extra.value.toBoolean()) { onExtras(with(index, extra.copy(value = it.toString()))) }
                } else {
                    GroupCodeRow(
                        value = extra.value,
                        label = stringResource(R.string.intent_extra_value),
                        onChange = { onExtras(with(index, extra.copy(value = it))) },
                        keyboardType = if (extra.kind == Kind.TEXT) KeyboardType.Text else KeyboardType.Decimal,
                    )
                }
            }
        }
        GroupRow(
            title = stringResource(R.string.intent_extra_add),
            plainIcon = OzerIcons.Add,
            tone = RowTone.ACTION,
            onClick = { onExtras(extras + Extra()) },
        )
    }
}

/** The type of an extra, and a menu of the others. */
@Composable
private fun KindRow(kind: Kind, onKind: (Kind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GroupRow(
            title = stringResource(R.string.intent_extra_kind),
            value = stringResource(kind.label),
            trailingIcon = OzerIcons.ExpandMore,
            onClick = { open = true },
        )
        OzerMenu(open, onDismiss = { open = false }) {
            Kind.entries.forEach { each ->
                MenuItem(stringResource(each.label), if (each == kind) OzerIcons.Check else OzerIcons.Code) {
                    open = false
                    onKind(each)
                }
            }
        }
    }
}

@Composable
private fun BooleanRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val label = stringResource(R.string.intent_extra_value)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OzerTheme.spacing.listItemMinHeight)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(on.toString(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        Switch(on, onChange, Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(
        text,
        style = rowDetailStyle,
        color = MaterialTheme.colorScheme.run { if (error) this.error else onSurfaceVariant },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen + 6.dp),
    )
}

/** How an intent goes, with the names of the pills. */
private val HOWS = mapOf(
    IntentSend.SCREEN to R.string.intent_screen,
    IntentSend.BROADCAST to R.string.intent_broadcast,
    IntentSend.SERVICE to R.string.intent_service,
)
