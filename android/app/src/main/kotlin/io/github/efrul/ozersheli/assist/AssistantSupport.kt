package io.github.efrul.ozersheli.assist

import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.stt.SpeechInput
import kotlinx.coroutines.flow.first

/** Builds the request flow for a window or screen of the app. */
fun AppGraph.newAssistantController(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    withSpeech: Boolean = true,
): AssistantController = AssistantController(
    engine = engine,
    scope = scope,
    speech = if (withSpeech) SpeechInput(context, speechEngines) else null,
    clock = clock,
    otherLabel = context.getString(R.string.chip_other),
    biasing = ::speechBiasing,
    onHandled = ::recordHistory,
)

/** Words that help the speech engine (docs/platform/speech.md §3): list names now; contacts and apps later. */
suspend fun AppGraph.speechBiasing(): List<String> = lists.allLists().map { it.name }

/** Saves a handled request in history, unless history is off (docs/design/screens.md §13). */
suspend fun AppGraph.recordHistory(request: Request, response: Response) {
    if (!settings.assistant.first().historyEnabled) return
    history.record(
        text = request.text,
        source = request.source.name.lowercase(),
        outcome = response.outcome(),
        toolId = response.toolId(),
        say = response.sayText(),
    )
}

/** Suggestions above an idle command bar. Some send a request, others open the keyboard with a start. */
fun defaultSuggestions(context: Context): List<ChipItem> = listOf(
    ChipItem(
        context.getString(R.string.suggest_note),
        OzerIcons.Note,
        ChipKeys.type(context.getString(R.string.suggest_note_prefill)),
    ),
    ChipItem(
        context.getString(R.string.suggest_reminder),
        OzerIcons.Alarm,
        ChipKeys.type(context.getString(R.string.suggest_reminder_prefill)),
    ),
    ChipItem(
        context.getString(R.string.suggest_shopping),
        OzerIcons.Cart,
        ChipKeys.say(context.getString(R.string.suggest_shopping_text)),
    ),
    ChipItem(
        context.getString(R.string.suggest_torch),
        OzerIcons.Torch,
        ChipKeys.say(context.getString(R.string.suggest_torch_text)),
    ),
    ChipItem(
        context.getString(R.string.suggest_battery),
        OzerIcons.Battery,
        ChipKeys.say(context.getString(R.string.suggest_battery_text)),
    ),
)

/** Quick-create choices behind "+" (docs/design/screens.md §1). */
fun createSuggestions(context: Context): List<ChipItem> = listOf(
    ChipItem(
        context.getString(R.string.create_note),
        OzerIcons.Note,
        ChipKeys.type(context.getString(R.string.suggest_note_prefill)),
    ),
    ChipItem(
        context.getString(R.string.create_reminder),
        OzerIcons.Alarm,
        ChipKeys.type(context.getString(R.string.suggest_reminder_prefill)),
    ),
    ChipItem(
        context.getString(R.string.create_list_item),
        OzerIcons.PlaylistAdd,
        ChipKeys.type(context.getString(R.string.create_list_item_prefill)),
    ),
)

/** The app screen that shows what a tool changed ("פתח" on a result card). */
fun openIntentFor(context: Context, toolId: String?): Intent {
    val action = when (toolId?.substringBefore('.')) {
        "notes" -> MainActivity.ACTION_OPEN_NOTES
        "reminders", "reminder" -> MainActivity.ACTION_OPEN_REMINDERS
        "lists", "list" -> MainActivity.ACTION_OPEN_LISTS
        else -> Intent.ACTION_MAIN
    }
    return Intent(context, MainActivity::class.java)
        .setAction(action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

fun speechSettingsIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(MainActivity.ACTION_OPEN_SETTINGS)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
