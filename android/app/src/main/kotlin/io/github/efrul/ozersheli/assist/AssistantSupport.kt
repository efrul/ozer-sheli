package io.github.efrul.ozersheli.assist

import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionFeed
import io.github.efrul.ozersheli.data.suggest.SuggestionRun
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.stt.CuedSpeech
import io.github.efrul.ozersheli.stt.SpeechInput
import io.github.efrul.ozersheli.stt.SpeechPort
import io.github.efrul.ozersheli.tts.AndroidSpeaker
import io.github.efrul.ozersheli.ui.AddressedStrings
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.first

/**
 * Builds the request flow for a window or screen of the app. [inSight] is false while it is behind something else: a
 * microphone does not open by itself there.
 */
fun AppGraph.newAssistantController(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    withSpeech: Boolean = true,
    inSight: () -> Boolean = { true },
): AssistantController = AssistantController(
    engine = engine,
    scope = scope,
    speech = if (withSpeech) speechInput(context) else null,
    clock = clock,
    otherLabel = context.getString(R.string.chip_other),
    failedSay = {
        val form = settings.appearance.first().addressForm
        context.getString(AddressedStrings.pick(R.string.assistant_failed, form))
    },
    biasing = ::speechBiasing,
    onHandled = ::recordHistory,
    speaker = if (withSpeech) AndroidSpeaker(context) else null,
    speakReplies = { settings.assistant.first().speakReplies },
    listenAfterQuestion = { settings.assistant.first().listenAfterQuestion && inSight() },
)

/** The microphone, with the sound and the vibration that say when it opens and closes (docs/platform/speech.md §4.1). */
fun AppGraph.speechInput(context: Context): SpeechPort = CuedSpeech(SpeechInput(context, speechEngines), listeningCue)

/** Words that help the speech engine (docs/platform/speech.md §3): list names now; contacts and apps later. */
suspend fun AppGraph.speechBiasing(): List<String> = lists.allLists().map { it.name }

/** Saves a handled request in history, unless history is off (docs/design/screens.md §13). */
suspend fun AppGraph.recordHistory(request: Request, response: Response) {
    if (!settings.assistant.first().historyEnabled) return
    val understood = engine.lastUnderstood()
    history.record(
        text = request.text,
        source = request.source.name.lowercase(),
        outcome = response.outcome(),
        toolId = response.toolId() ?: understood?.toolId,
        say = response.sayText(),
        understood = understood?.summary,
        score = understood?.score,
    )
}

/** How many suggested actions the command bar shows as chips (docs/design/screens.md §3). */
const val SUGGESTION_CHIPS = 5

/**
 * A ranked suggestion as a chip above the command bar: it sends its words or opens the keyboard with them, and
 * explains itself on long press ("למה זה מוצע?").
 */
fun RankedSuggestion.toChip(): ChipItem = ChipItem(
    label = action.label,
    icon = OzerIcons.byName(action.icon),
    key = when (val run = action.run) {
        is SuggestionRun.Say -> ChipKeys.say(run.text)
        is SuggestionRun.Type -> ChipKeys.type(run.prefill)
    },
    hint = explanation,
)

/**
 * Runs the suggested action [id] that a widget asked for, as its chip would: only an action the ranking offers now,
 * so an intent can never make the assistant run text of its own. Returns false, and does nothing, when [id] is no
 * longer suggested (the widget was drawn before the ranking changed).
 */
suspend fun AssistantController.runSuggestion(feed: SuggestionFeed, id: String?): Boolean {
    val suggestion = id?.let { feed.find(it) } ?: return false
    when (val run = suggestion.action.run) {
        is SuggestionRun.Say -> submitText(run.text, InputSource.WIDGET)
        is SuggestionRun.Type -> startTyping(run.prefill)
    }
    return true
}

/** The first [limit] suggestions as chips, without two chips that do the same. */
fun List<RankedSuggestion>.toChips(limit: Int = SUGGESTION_CHIPS): List<ChipItem> =
    map { it.toChip() }.distinctBy { it.key }.take(limit)

/**
 * The menu that "+" opens (docs/design/screens.md §2, the sketch's FAB menu), nearest to "+" last: a note and a
 * reminder start typing their request; a list opens the new-list dialog, since lists are named in the app; an
 * automation starts typing "כש", the way most of them are said ("כשמגיעים הביתה…").
 */
fun createMenuItems(context: Context): List<ChipItem> = listOf(
    ChipItem(
        context.getString(R.string.create_automation),
        OzerIcons.Bolt,
        ChipKeys.type(context.getString(R.string.suggest_automation_prefill)),
    ),
    ChipItem(context.getString(R.string.create_list), OzerIcons.Checklist, ChipKeys.NEW_LIST),
    ChipItem(
        context.getString(R.string.create_reminder),
        OzerIcons.Notifications,
        ChipKeys.type(context.getString(R.string.suggest_reminder_prefill)),
    ),
    ChipItem(
        context.getString(R.string.create_note),
        OzerIcons.Note,
        ChipKeys.type(context.getString(R.string.suggest_note_prefill)),
    ),
)

/**
 * Opens the app from the assistant window (docs/design/screens.md §3): what the answer changed on its screen, and any
 * other answer on the dashboard, which goes on showing it ([AnswerHandoff]).
 */
fun AssistantController.openAppIntent(context: Context): Intent {
    val result = state.value.result
    val changed = result?.actions?.contains(ResultAction.UNDO) == true
    val intent = openIntentFor(context, result?.toolId.takeIf { changed })
    if (intent.action == Intent.ACTION_MAIN) shownAnswer()?.let(AnswerHandoff::put)
    return intent
}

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

/** The lists screen with its new-list dialog open ("רשימה" in the "+" menu, from the assistant window). */
fun newListIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(MainActivity.ACTION_OPEN_LISTS)
    .putExtra(WidgetIntents.EXTRA_CREATE, true)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

fun speechSettingsIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(MainActivity.ACTION_OPEN_SETTINGS)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
