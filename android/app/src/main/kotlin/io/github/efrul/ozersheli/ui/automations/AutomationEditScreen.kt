package io.github.efrul.ozersheli.ui.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.AutomationEnd
import io.github.efrul.ozersheli.engine.AutomationParam
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SectionTitle
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What the editor's controls do; tests and screenshots leave out what they don't press. */
data class AutomationEditActions(
    val onChooseTrigger: (AutomationTool) -> Unit = {},
    val onValue: (String, JsonElement?) -> Unit = { _, _ -> },
    val onAddSwitch: (String, Boolean) -> Unit = { _, _ -> },
    val onAddRequest: (String) -> Unit = {},
    val onRemoveStep: (Int) -> Unit = {},
    val onAddCondition: (AutomationTool) -> Unit = {},
    val onConditionValue: (Int, String, JsonElement?) -> Unit = { _, _, _ -> },
    val onRemoveCondition: (Int) -> Unit = {},
    val onTryStep: (Int) -> Unit = {},
    val onTried: () -> Unit = {},
    val onEnd: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The manual automation editor (U18, docs/design/screens.md §7 "עורך ידני", sketches `auto-when` and `auto-then`):
 * "כאשר" with "מה מפעיל?" grouped as the sketch groups it, and only the values the chosen trigger needs; "אז" with the
 * steps in their order, from the app's switches or a request in words. "אם", with whether each condition holds now (U43), and "ניסיון" of a step. "בסיום" comes next (U42).
 */
@Composable
fun AutomationEditScreen(draft: AutomationDraft, actions: AutomationEditActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var conditioning by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(draft.tried) {
        val tried = draft.tried ?: return@LaunchedEffect
        snackbar.showSnackbar(tried)
        actions.onTried()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            OzerTopBar(
                title = stringResource(R.string.automation_edit_new),
                onBack = actions.onClose,
                actions = {
                    Button(
                        onClick = actions.onSave,
                        enabled = draft.canSave,
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            SectionTitle(stringResource(R.string.automation_edit_when))
            val trigger = draft.trigger
            if (trigger == null) {
                PickRow(stringResource(R.string.automation_edit_choose_trigger), "bolt") { choosing = true }
            } else {
                PickRow(trigger.text ?: trigger.tool.name, trigger.tool.icon ?: "bolt", trailing = {
                    TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.action_edit_change)) }
                }) { choosing = true }
                trigger.tool.params.forEach { param ->
                    ParamEditor(param, trigger.args[param.name], draft.choiceTexts, actions.onValue)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.automation_edit_if), Modifier.weight(1f))
                IconButton(onClick = { conditioning = true }, enabled = draft.conditionTools.isNotEmpty()) {
                    Icon(
                        painterResource(OzerIcons.Add),
                        contentDescription = stringResource(R.string.automation_edit_add_condition),
                    )
                }
            }
            draft.conditions.forEachIndexed { index, condition ->
                PickRow(condition.text ?: condition.tool.name, condition.tool.icon ?: "bolt", trailing = {
                    IconButton(onClick = { actions.onRemoveCondition(index) }) {
                        Icon(
                            painterResource(OzerIcons.Close),
                            contentDescription = stringResource(R.string.automation_edit_remove_step),
                        )
                    }
                }, below = conditionState(condition)) {}
                condition.tool.params.forEach { param ->
                    ParamEditor(param, condition.args[param.name], emptyMap()) { name, value ->
                        actions.onConditionValue(index, name, value)
                    }
                }
            }

            SectionTitle(stringResource(R.string.automation_edit_then))
            draft.steps.forEachIndexed { index, step ->
                PickRow(step.summary, "bolt", trailing = {
                    TextButton(onClick = { actions.onTryStep(index) }) {
                        Text(stringResource(R.string.action_edit_try))
                    }
                    IconButton(onClick = { actions.onRemoveStep(index) }) {
                        Icon(
                            painterResource(OzerIcons.Close),
                            contentDescription = stringResource(R.string.automation_edit_remove_step),
                        )
                    }
                }) {}
            }
            TextButton(
                onClick = { adding = true },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.automation_edit_add_step)) }

            draft.end?.let { end -> EndChoice(draft, end, actions.onEnd) }

            draft.problem?.let { problem ->
                Text(
                    problem,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
                )
            }
            Text(
                stringResource(R.string.automation_edit_later),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
            )
        }
    }
    if (choosing) {
        TriggerPicker(
            draft.triggers,
            onPick = {
                choosing = false
                actions.onChooseTrigger(it)
            },
            onDismiss = { choosing = false },
        )
    }
    if (conditioning) {
        ConditionPicker(
            draft.conditionTools,
            onPick = {
                conditioning = false
                actions.onAddCondition(it)
            },
            onDismiss = { conditioning = false },
        )
    }
    if (adding) {
        StepPicker(
            onSwitch = { id, on ->
                adding = false
                actions.onAddSwitch(id, on)
            },
            onRequest = {
                adding = false
                actions.onAddRequest(it)
            },
            onDismiss = { adding = false },
        )
    }
}

/** The groups of "מה מפעיל?", by the trigger's tags, as the sketch `auto-when` has them. */
internal enum class TriggerGroup(val label: Int, val tags: Set<String>) {
    TIME(R.string.automation_group_time, setOf("time", "shabbat", "hebcal")),
    PLACE(R.string.automation_group_place, setOf("place", "location")),
    CONNECTION(R.string.automation_group_connection, setOf("headphones", "car", "bluetooth", "wifi")),
    BATTERY(R.string.automation_group_battery, setOf("battery", "charging")),
    OTHER(R.string.automation_group_other, emptySet()),
    ;

    companion object {
        fun of(tool: AutomationTool): TriggerGroup =
            entries.firstOrNull { group -> tool.tags.any { it in group.tags } } ?: OTHER
    }
}

/** "מה מפעיל?": every trigger of the packs, in its group. */
@Composable
private fun TriggerPicker(triggers: List<AutomationTool>, onPick: (AutomationTool) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.automation_edit_what_triggers)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                triggers.groupBy(TriggerGroup::of).toSortedMap().forEach { (group, tools) ->
                    Text(
                        stringResource(group.label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    tools.forEach { tool -> PickRow(tool.name, tool.icon ?: "bolt", inset = false) { onPick(tool) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * "בסיום" (U42, sketch `auto-end`): shown when the trigger has an end. "להשאיר" or "להחזיר למה שהיה", and under them
 * what will happen ("כשמנתקים אוזניות, יחזרו למה שהיו: פנס: הדלקה") and which steps cannot be put back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EndChoice(draft: AutomationDraft, end: AutomationEnd, onEnd: (String) -> Unit) {
    val restore = draft.onEnd == SavedAutomation.END_RESTORE
    SectionTitle(stringResource(R.string.automation_edit_end))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
    ) {
        FilterChip(
            selected = !restore,
            onClick = { onEnd(SavedAutomation.END_KEEP) },
            label = { Text(stringResource(R.string.automation_edit_end_keep)) },
        )
        FilterChip(
            selected = restore,
            onClick = { onEnd(SavedAutomation.END_RESTORE) },
            label = { Text(stringResource(R.string.automation_edit_end_restore)) },
        )
    }
    fun said(ids: List<String>) = draft.steps.filter { it.step.id in ids }.joinToString(", ") { it.summary }
    val back = said(end.restorable)
    val stays = said(end.notRestorable)
    val lines = buildList {
        add(
            when {
                !restore -> stringResource(R.string.automation_edit_end_keeps, end.text)
                back.isEmpty() -> stringResource(R.string.automation_edit_end_nothing, end.text)
                else -> stringResource(R.string.automation_edit_end_restores, end.text, back)
            },
        )
        if (restore && stays.isNotEmpty()) add(stringResource(R.string.automation_edit_end_cannot, stays))
    }
    Text(
        lines.joinToString(" "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    )
}

/** "מתקיים עכשיו", "לא מתקיים עכשיו", or "אי אפשר לבדוק" under a condition (U43); nothing before it is checked. */
@Composable
private fun conditionState(condition: ChosenCondition): String? = when {
    !condition.checked -> null
    condition.holds == true -> stringResource(R.string.automation_edit_holds)
    condition.holds == false -> stringResource(R.string.automation_edit_holds_not)
    else -> stringResource(R.string.automation_edit_holds_unknown)
}

/** "אם": the conditions of the packs, in the groups of the triggers. */
@Composable
private fun ConditionPicker(tools: List<AutomationTool>, onPick: (AutomationTool) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.automation_edit_which_condition)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                tools.forEach { tool -> PickRow(tool.name, tool.icon ?: "bolt", inset = false) { onPick(tool) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "מה לעשות?": the app's switches, turned on or off, or a request in words. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepPicker(onSwitch: (String, Boolean) -> Unit, onRequest: (String) -> Unit, onDismiss: () -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.automation_edit_what_to_do)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it },
                    label = { Text(stringResource(R.string.action_edit_request_title)) },
                    supportingText = { Text(stringResource(R.string.automation_edit_request_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { onRequest(words) }, enabled = words.isNotBlank()) {
                    Text(stringResource(R.string.automation_edit_add_request))
                }
                ActionCatalog.all.filter { it.does is ActionDoes.Toggle }.forEach { action ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(painterResource(OzerIcons.byName(action.icon)), contentDescription = null)
                        Text(
                            action.label,
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                        )
                        TextButton(onClick = { onSwitch(action.id, true) }) {
                            Text(stringResource(R.string.action_edit_switch_on))
                        }
                        TextButton(onClick = { onSwitch(action.id, false) }) {
                            Text(stringResource(R.string.action_edit_switch_off))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * What the chosen trigger asks for, by the type of [param]: choices as chips (each said as the trigger says it, when
 * [texts] has it), an hour with the time picker, a number, or words. Other types keep their default for now.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamEditor(
    param: AutomationParam,
    value: JsonElement?,
    texts: Map<String, String>,
    onValue: (String, JsonElement?) -> Unit,
) {
    val current = value?.jsonPrimitive?.contentOrNull
    val label = param.ask
    when (param.type) {
        "enum" -> {
            if (label != null) ParamLabel(label)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            ) {
                param.choices.forEach { choice ->
                    FilterChip(
                        selected = current == choice.id,
                        onClick = { onValue(param.name, JsonPrimitive(choice.id).takeIf { current != choice.id }) },
                        label = { Text(texts[choice.id] ?: choice.label) },
                    )
                }
            }
        }

        "time" -> if (param.required || label != null) {
            var picking by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            ) {
                Text(label ?: stringResource(R.string.automation_edit_time), Modifier.weight(1f))
                TextButton(onClick = { picking = true }) {
                    Text(current ?: stringResource(R.string.action_edit_pick))
                }
            }
            if (picking) {
                val start = (current ?: param.suggest.firstOrNull() ?: DEFAULT_TIME).split(':')
                val state = rememberTimePickerState(
                    start.getOrNull(0)?.toIntOrNull() ?: 7,
                    start.getOrNull(1)?.toIntOrNull() ?: 0,
                    is24Hour = true,
                )
                AlertDialog(
                    onDismissRequest = { picking = false },
                    confirmButton = {
                        TextButton(onClick = {
                            onValue(param.name, JsonPrimitive("%02d:%02d".format(state.hour, state.minute)))
                            picking = false
                        }) { Text(stringResource(R.string.action_ok)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { picking = false }) { Text(stringResource(R.string.action_cancel)) }
                    },
                    text = { TimePicker(state = state) },
                )
            }
        }

        "percent", "number", "integer" -> if (label != null) {
            OutlinedTextField(
                value = current.orEmpty(),
                onValueChange = { text ->
                    onValue(param.name, text.filter(Char::isDigit).toIntOrNull()?.let(::JsonPrimitive))
                },
                label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OzerTheme.spacing.screen),
            )
        }

        "text" -> if (label != null) {
            OutlinedTextField(
                value = current.orEmpty(),
                onValueChange = { text -> onValue(param.name, text.ifBlank { null }?.let(::JsonPrimitive)) },
                label = { Text(label) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OzerTheme.spacing.screen),
            )
        }

        else -> Unit
    }
}

@Composable
private fun ParamLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
    )
}

@Composable
private fun PickRow(
    label: String,
    icon: String,
    inset: Boolean = true,
    trailing: @Composable () -> Unit = {},
    below: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (inset) OzerTheme.spacing.screen else 0.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Icon(painterResource(OzerIcons.byName(icon)), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(label)
                if (below != null) {
                    Text(
                        below,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trailing()
        }
    }
}

private const val DEFAULT_TIME = "07:00"
