package io.github.efrul.ozersheli.assist

import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.runAction
import io.github.efrul.ozersheli.actions.runByName
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.platform.voiceReplies
import io.github.efrul.ozersheli.stt.CuedSpeech
import io.github.efrul.ozersheli.stt.LongSpeech
import io.github.efrul.ozersheli.stt.SpeechHints
import io.github.efrul.ozersheli.stt.SpeechInput
import io.github.efrul.ozersheli.stt.SpeechPort
import io.github.efrul.ozersheli.tts.AndroidSpeaker
import io.github.efrul.ozersheli.ui.AddressedStrings
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Builds the request flow for a window or screen of the app. */
fun AppGraph.newAssistantController(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    withSpeech: Boolean = true,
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
    speakReplies = ::voiceReplies,
    listenAfterQuestion = { settings.assistant.first().listenAfterQuestion },
    byName = { runByName(context, it) },
    hearing = hearing::all,
)

/** The microphone, with the sound and the vibration that say when it opens and closes (docs/platform/speech.md §4.1). */
fun AppGraph.speechInput(context: Context, long: Boolean = false): SpeechPort {
    val speech = SpeechInput(context, speechEngines)
    return CuedSpeech(if (long) LongSpeech(speech) else speech, listeningCue)
}

/**
 * Words that help the speech engine (docs/platform/speech.md §3): the user's own commands and actions, list names, saved
 * places, contacts when they may be read, and app names, at most [SpeechHints.MAX] (U77). Each source that cannot be
 * read is left out, not the rest.
 */
suspend fun AppGraph.speechBiasing(): List<String> = SpeechHints.merge(
    own = hint {
        saidCommands.all().flatMap { it.phrases } + personalActions.all().map { it.label } +
            hearing.all().map { it.meant }
    },
    lists = hint { lists.allLists().map { it.name }.filter { it.isNotBlank() } },
    places = hint { settings.places.first().filter { it.isKnown }.map { it.words.name } },
    contacts = hint { SpeechHints.contactNames(context) },
    apps = hint { appIndex.all().flatMap { listOf(it.label) + it.aliases } },
)

private suspend fun hint(read: suspend () -> List<String>): List<String> = try {
    read()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}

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
 * A ranked suggestion as a chip above the command bar: words go as words (sent, or opened in the keyboard), and any
 * other action by its id ([ChipKeys.action], run by [runChipAction]). It explains itself on long press ("למה זה מוצע?").
 */
fun RankedSuggestion.toChip(): ChipItem = ChipItem(
    label = action.label,
    icon = OzerIcons.byName(action.icon),
    key = when (val does = action.does) {
        is ActionDoes.Say -> ChipKeys.say(does.text)
        is ActionDoes.Type -> ChipKeys.type(does.prefill)
        else -> ChipKeys.action(action.id)
    },
    hint = explanation,
)

/**
 * Runs the suggested action [id] that a widget or a chip asked for ([runAction]): only an action the ranking offers
 * now, so an intent can never make the assistant run text of its own. A screen opens in the app. Returns false, and
 * does nothing, when [id] is no longer suggested (the widget was drawn before the ranking changed).
 */
suspend fun AppGraph.runSuggestion(
    controller: AssistantController,
    context: Context,
    id: String?,
    source: InputSource = InputSource.WIDGET,
    opened: () -> Unit = {},
): Boolean {
    val suggestion = id?.let { suggestions.find(it) } ?: return false
    runAction(controller, suggestion.action, source) { screen ->
        context.startActivity(WidgetIntents.openScreen(context, screen))
        opened()
    }
    return true
}

/** A chip that names an action ([ChipKeys.ACTION]) runs it; false for any other chip. [opened] after a screen opened. */
suspend fun AppGraph.runChipAction(
    controller: AssistantController,
    context: Context,
    chip: ChipItem,
    opened: () -> Unit = {},
): Boolean {
    if (!chip.key.startsWith(ChipKeys.ACTION)) return false
    runSuggestion(controller, context, chip.key.removePrefix(ChipKeys.ACTION), InputSource.TYPED, opened)
    return true
}

/** The first [limit] suggestions as chips, without two chips that do the same. */
fun List<RankedSuggestion>.toChips(limit: Int = SUGGESTION_CHIPS): List<ChipItem> =
    map { it.toChip() }.distinctBy { it.key }.take(limit)

/**
 * The menu that "+" opens (docs/design/screens.md §2, the sketch's FAB menu), nearest to "+" last. Each opens the screen
 * in the app where it is made ([openIntent]); a request in words is for the bar itself.
 */
fun createMenuItems(context: Context): List<ChipItem> = listOf(
    ChipItem(context.getString(R.string.create_automation), OzerIcons.Bolt, ChipKeys.CREATE_AUTOMATION),
    ChipItem(context.getString(R.string.create_command), OzerIcons.Voice, ChipKeys.CREATE_COMMAND),
    ChipItem(context.getString(R.string.create_list), OzerIcons.Checklist, ChipKeys.CREATE_LIST),
    ChipItem(context.getString(R.string.create_event), OzerIcons.Event, ChipKeys.CREATE_EVENT),
    ChipItem(context.getString(R.string.create_reminder), OzerIcons.Notifications, ChipKeys.CREATE_REMINDER),
    ChipItem(context.getString(R.string.create_note), OzerIcons.Note, ChipKeys.CREATE_NOTE),
)

/**
 * What [chip] opens, when it opens something and is not a request: the screen of the app where what the "+" menu names
 * is made, or what an answer shows ([AgendaKeys]), which an event of the phone's calendar does in another app. Null for
 * any other chip.
 */
fun openIntent(context: Context, chip: ChipItem): Intent? {
    if (chip.key.startsWith(ChipKeys.OPEN)) return AgendaKeys.intent(context, chip.key)
    val action = when (chip.key) {
        ChipKeys.CREATE_AUTOMATION -> MainActivity.ACTION_OPEN_AUTOMATIONS

        ChipKeys.CREATE_COMMAND -> MainActivity.ACTION_NEW_ACTION

        ChipKeys.CREATE_LIST -> MainActivity.ACTION_OPEN_LISTS

        ChipKeys.CREATE_EVENT -> MainActivity.ACTION_OPEN_CALENDAR

        ChipKeys.CREATE_REMINDER -> MainActivity.ACTION_OPEN_REMINDERS

        // Without an id, a new one.
        ChipKeys.CREATE_NOTE -> WidgetIntents.ACTION_OPEN_NOTE

        else -> return null
    }
    return Intent(context, MainActivity::class.java)
        .setAction(action)
        .putExtra(WidgetIntents.EXTRA_CREATE, true)
        .toScreen()
}

/**
 * Opens the app from the assistant window (docs/design/screens.md §3): what the answer changed on its screen, and any
 * other answer on the dashboard, which goes on showing it ([AnswerHandoff]).
 */
fun AssistantController.openAppIntent(context: Context): Intent {
    val result = state.value.result
    val changed = result?.actions?.contains(ResultAction.UNDO) == true
    val intent = openIntentFor(context, result?.place.takeIf { changed })
    if (intent.action == Intent.ACTION_MAIN) shownAnswer()?.let(AnswerHandoff::put)
    return intent
}

/** The app screen that shows what a tool changed, and there the very note, list, reminder or event ("פתח" on a result card). */
fun openIntentFor(context: Context, place: AnswerPlace?): Intent {
    val id = place?.id
    fun screen(action: String) = Intent(context, MainActivity::class.java).setAction(action).toScreen()
    return when (place?.screen) {
        AnswerPlace.Screen.NOTES ->
            if (id == null) screen(MainActivity.ACTION_OPEN_NOTES) else WidgetIntents.openNote(context, id)

        AnswerPlace.Screen.LISTS ->
            if (id == null) screen(MainActivity.ACTION_OPEN_LISTS) else WidgetIntents.openList(context, id)

        AnswerPlace.Screen.REMINDERS -> screen(MainActivity.ACTION_OPEN_REMINDERS)
            .apply { if (id != null) putExtra(WidgetIntents.EXTRA_REMINDER_ID, id) }

        AnswerPlace.Screen.CALENDAR ->
            screen(MainActivity.ACTION_OPEN_CALENDAR).putExtra(WidgetIntents.EXTRA_EVENT_ID, id ?: 0L)

        AnswerPlace.Screen.MINYANIM -> screen(MainActivity.ACTION_OPEN_MINYANIM)

        null -> screen(Intent.ACTION_MAIN)
    }
}

/** Where the saved places are, and where a place is added. */
fun placesIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(MainActivity.ACTION_OPEN_SETTINGS)
    .putExtra(MainActivity.EXTRA_TOPIC, SettingsTopic.DEFAULTS.name)
    .toScreen()

/** The editor with the automation that [asked] ([AssistantController.lastAsked]) waits to save under [token]. */
fun editAutomationIntent(context: Context, token: String?, asked: String?): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(MainActivity.ACTION_OPEN_AUTOMATIONS)
        .putExtra(WidgetIntents.EXTRA_CREATE, true)
        .putExtra(MainActivity.EXTRA_WAITING, token)
        .putExtra(MainActivity.EXTRA_TEXT, asked)
        .toScreen()

fun speechSettingsIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(MainActivity.ACTION_OPEN_SETTINGS)
    .toScreen()
