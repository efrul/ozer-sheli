package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewDates
import io.github.efrul.ozersheli.nlu.slots.HebrewDurations
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewWeekdays
import io.github.efrul.ozersheli.nlu.slots.HouseNumbers
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.skills.ConfirmPolicy
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.Tool
import io.github.efrul.ozersheli.skills.ToolKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Turns the reply to a pending question ("לאיזו שעה?") into a slot value when the NLU cannot. */
fun interface AnswerParser {
    /** The value of [text] for a param of [spec], or null. [list] are the entries of an enum param's list. */
    fun parse(text: String, spec: ParamSpec, list: List<ListEntry>, now: LocalDateTime): SlotValue?
}

/** Stores a confirmed automation plan, so the app can schedule it (docs/platform/automation.md). */
fun interface AutomationSink {
    /** True when the plan was saved. */
    suspend fun save(plan: Plan): Boolean

    /**
     * [save] with [text], what the user confirmed in words, to show the automation by. It says nothing relative to the
     * moment it was saved ("מחר"). The engine calls this one; by default the text is not kept.
     */
    suspend fun save(plan: Plan, text: AutomationText): Boolean = save(plan)

    /** [save], with [how] it was said to run. */
    suspend fun save(plan: Plan, text: AutomationText, how: AutomationHow): Boolean = save(plan, text)
}

/**
 * How a request said that its automation runs. [putBack]: what it changes goes back when its trigger is over ("ותחזיר
 * כשאני יוצא"). [askFirst]: it asks each time before it runs ("תשאל אותי אם להדליק את הפנס").
 */
data class AutomationHow(val putBack: Boolean = false, val askFirst: Boolean = false)

/** Keeps the steps of a request that come after a long wait, and runs them then (ADR-0027). */
fun interface LaterSink {
    /**
     * Keeps [later], of the request that is called [label] in the undo ("פנס, ואז פנס"). Returns what takes them back
     * ("בטל"), or null when they could not be kept.
     */
    suspend fun keep(later: LaterSteps, label: String): (suspend () -> Unit)?
}

/**
 * A confirmed automation in words, in the parts its card shows (docs/design/screens.md §7): when it fires ([trigger]:
 * "כל יום ב-07:00", "בכל פעם שמחברים אוזניות"), its conditions ([conditions]: "רק בימי חול, לא בלילה", null without
 * any), and what it does ([steps]: "פנס: תדליק, ואז תזכורת חדשה: לקנות חלב"). [triggerTool] is the id of the trigger's
 * tool ("trigger.time"), which the app picks an icon by; null without a trigger.
 */
data class AutomationText(
    val trigger: String,
    val conditions: String?,
    val steps: String,
    val triggerTool: String? = null,
) {
    /** All of it in one line, as the confirmation said it: "כל יום ב-07:00, רק בסופי שבוע: פנס: תדליק". */
    val title: String
        get() = buildString {
            append(trigger)
            if (conditions != null) append(", ").append(conditions)
            append(": ").append(steps)
        }
}

/**
 * Holds the user's own data back while whoever asks may be someone else: on a locked phone (docs/platform/assistant.md
 * §3.1). A request that would show some fails with [LOCKED] instead of running, before it asks for anything, and
 * changes nothing: handled again once the phone is unlocked, it is understood as it was the first time, also when it
 * was the answer to a question.
 */
interface PrivacyGate {
    /** Whether the tool or builtin [id] shows what the user wrote or received, or sends something in their name. */
    fun isPrivate(id: String): Boolean

    /** Whether private requests wait now. Asked for each one: the phone, or the user's setting, may have changed. */
    suspend fun isClosed(): Boolean

    companion object {
        /** The [Response.Failed.reason] of a request that waits for the phone to be unlocked. */
        const val LOCKED = "locked"
    }
}

/**
 * Settings of [DefaultAssistantEngine]. The defaults suit tests and the CLI.
 *
 * @property filters template filters; core:builtins adds `hebdate` (`PureBuiltins.filters()`).
 * @property dryRun passed to builtins in [BuiltinContext.dryRun].
 * @property fields value fields; their `zone` is also the [BuiltinContext.zone] builtins get.
 * @property dialogTimeout how long a pending question, a "did you mean" and the last tool (for follow-ups) live.
 * @property confirmationTimeout how long a confirmation token stays valid.
 * @property undo what can be undone; engines that follow one another in one app share it.
 * @property answers parses replies to questions when re-recognizing the request with the reply does not work.
 * @property automations saves confirmed automations; null means automations cannot be saved yet.
 * @property entities resolves entity params (saved places, apps, lists) when a tool runs; null leaves only `query`.
 * @property apps the apps installed now, asked for every request: a request that is only one's name opens it
 *   (docs/nlu/stage1-rules.md §2.3). The app returns the same [InstalledApps] until its apps change.
 * @property choices the answers the user asked to keep ("תמיד בפרדס"); the app stores them.
 * @property privacy what does not run on a locked phone; null runs everything. Saved automations are not asked about:
 *   what they do was confirmed when they were saved, which also takes an unlocked phone.
 * @property guesser which tools a request may be about in words that no sentence has (docs/nlu/learned-layer.md §4). It
 *   never runs a tool: it adds tools to "did you mean", and stops one that it is sure was not meant. Null when there is
 *   none.
 */
data class EngineOptions(
    val filters: TemplateFilters = TemplateFilters.STANDARD,
    val fields: ValueFields = ValueFields(),
    val dryRun: Boolean = false,
    val dialogTimeout: Duration = Duration.ofSeconds(60),
    val confirmationTimeout: Duration = Duration.ofMinutes(5),
    val undo: UndoStack = UndoStack(),
    val answers: AnswerParser = SimpleAnswerParser(),
    val automations: AutomationSink? = null,
    val later: LaterSink? = null,
    val listener: InvocationListener? = null,
    val entities: EntityResolver? = null,
    val apps: () -> InstalledApps = { InstalledApps.NONE },
    /** Other names the device knows, by kind (`Known`): the saved automations (U64). The same instances until they change. */
    val known: () -> Map<String, InstalledApps> = { emptyMap() },
    /**
     * When the zmanim are where the user is, for times that are said by them ("מחר עשרים דקות לפני השקיעה"). Asked only
     * when a zman is named. Null when it is not known: such words then say no time.
     */
    val zmanim: suspend () -> Zmanim? = { null },
    val choices: ChoiceStore = MemoryChoiceStore(),
    /**
     * What was picked from "did you mean", by the words it was asked about ([said]), so that the same words are not
     * asked about again. Null remembers nothing.
     */
    val picks: ChoiceStore? = null,
    val privacy: PrivacyGate? = null,
    val guesser: ToolGuesser? = null,
    /**
     * Where a request is read: by default where the call came from. On a phone it takes a moment, in which the screen
     * would stand still, so the app gives a dispatcher in the background. The tools always run where the call came from.
     */
    val reading: CoroutineContext = EmptyCoroutineContext,
)

/**
 * The key of [words] in [EngineOptions.picks]: the same for the same request, and not the words themselves, which may
 * be private and are kept only in the request log.
 */
internal fun said(words: String): String = MessageDigest.getInstance("SHA-256")
    .digest(ParamValues.normalizeText(words).toByteArray())
    .take(KEY_BYTES).joinToString("") { "%02x".format(it) }

private const val KEY_BYTES = 8

/**
 * The assistant (docs/architecture.md §3–4): recognizes a request, decides whether to run it, ask for a missing
 * value, ask "did you mean" or confirm, runs the plan and answers in Hebrew.
 *
 * - The best reading among [Request.text] and its speech [Request.alternatives] wins; the hypotheses are ranked by
 *   0.8 × NLU score + 0.2 × rank weight (1.0, 0.8, 0.6…). The thresholds of [config] apply to the NLU score.
 * - Score ≥ execute with a margin ≥ marginThreshold over the next tool, or a smaller lead by a more specific reading
 *   ([NluConfig.isClearWinner]): run. Between suggest and execute, or a small margin: one candidate is confirmed
 *   (`NeedsConfirmation`), several become `DidYouMean`. Below suggest: `NotUnderstood`.
 * - [EngineOptions.guesser] knows more words than the sentences do: what it thinks was meant joins the "did you mean", also
 *   when nothing was read ([NluConfig.offers]), and when it is sure of another tool than the one that would run, the
 *   assistant asks which of the two it is ([NluConfig.doubts]).
 * - A missing required value gives `NeedsInput` with the param's `ask` and `suggest`; the next request answers it
 *   within [EngineOptions.dialogTimeout]. "בטל" or "עזוב" drops the question. An answer from a list may be kept
 *   ("תמיד בפרדס"), and is then not asked for again ([EngineOptions.choices]).
 * - `confirm: always` tools and automations give `NeedsConfirmation`; [confirm] runs or saves them, and "כן" or "לא"
 *   answers the last one asked.
 * - Undo: every undoable run is pushed on a stack, with what it was. [undo] (the card's button) pops it. "בטל" undoes it
 *   at once only while it is the last thing that happened, within [EngineOptions.confirmationTimeout]: after any other
 *   request, a question or a failure, it asks first which action it would undo. Either says what was undone.
 * - Within [EngineOptions.dialogTimeout] of a single action, a correction ("לא, בתשע") undoes it and runs it again
 *   with the value changed, and a continuation ("ותוסיף גם לחם", "וגם ביצים") runs the same tool again with the
 *   values it does not say taken from the last run ([DialogWords]).
 *
 * Calls are serialized; the engine can be shared.
 *
 * @param builtins pure builtins (core:builtins) and platform builtins (the app). `assistant.undo` is the engine's
 *   own; `assistant.help` falls back to a list of examples from the [registry].
 */
class DefaultAssistantEngine(
    private val recognizer: Recognizer,
    private val registry: SkillRegistry,
    builtins: List<Builtin>,
    launcher: IntentLauncher,
    private val capabilities: CapabilityChecker = AllCapabilities,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val config: NluConfig = NluConfig(),
    private val options: EngineOptions = EngineOptions(),
) : AssistantEngine {
    private val mutex = Mutex()
    private val texts = Summaries(registry)
    private val invoker: ToolInvoker
    private val availability: Availability
    private val runner: PlanRunner
    private val automationRunner: AutomationRunner
    private val confirmations = LinkedHashMap<String, Pending>()
    private val undoStack = options.undo
    private var question: Question? = null

    /** The choice an automation's trigger is asked for ("כשמתחילים לטעון, או כשהסוללה מלאה?"), while it is open. */
    private var compoundQuestion: CompoundQuestion? = null
    private var planQuestion: PlanQuestion? = null
    private var choice: Choice? = null

    /** The words that were last read by what was picked for them before ([EngineOptions.picks]), and when. */
    private var byPick: Pair<String, LocalDateTime>? = null

    /** The rows that the last answer asked to choose from ("לאיזה נועם?"), while it is open. */
    private var rowChoice: RowChoice? = null
    private var lastTool: Pair<String, LocalDateTime>? = null
    private var lastRun: LastRun? = null

    /** A question that closed with no answer, and what it asked for may still be said ([lateAnswer]). */
    private var late: Question? = null
    private var lastUndo: UndoStack.Entry? = null

    /** The last single action, done or not, until something else runs: what "שוב פעם" and "עוד קצת" are about ([again]). */
    private var lastAction: LastRun? = null

    /** Whether the last thing heard did [lastAction]; not when a request that did nothing came after it ([again]). */
    private var heardLastAction = false

    /** [UndoStack.justDone] as the call that is being handled found it: what "בטל" in it may undo at once. */
    private var undoWindow: UndoStack.Entry? = null

    /** The question a kept answer last answered, for "תשאלו אותי בכל פעם" when no action is open any more. */
    private var lastKept: String? = null

    private val decisions = Decisions(recognizer, registry, config, options.guesser)

    /** What the assistant last said or asked, for `assistant.repeat` ("חזור על זה"). */
    private var lastSaid: String? = null

    /** Whether that is about something private ([PrivacyGate]): said again, it is as private. */
    private var lastSaidPrivate = false

    /** Whether what runs now does something with [lastSaid] ("תעתיקו את התשובה"), which stays the answer after it. */
    private var aboutSaid = false

    /** The last question, confirmation or choice while it is open: "מה אמרת?" asks it again, and it stays open. */
    private var lastOpen: Response? = null

    /** Whether that is about something private: "לשלוח לאבא …?" says to whom, and what. */
    private var lastOpenPrivate = false

    /** Whether the request that is being handled is about something private: it runs it, or asks before it does. */
    private var aboutPrivate = false

    /** When the zmanim are, for the request that is read now: null when it names none ([listenFor]). */
    private var zmanim: Zmanim? = null

    init {
        val all = LinkedHashMap<String, Builtin>()
        all[HELP] = HelpBuiltin(registry)
        builtins.forEach { all[it.id] = it }
        all[UNDO] = UndoBuiltin()
        all[REPEAT] = RepeatBuiltin()
        invoker = ToolInvoker(
            registry,
            all,
            launcher,
            capabilities,
            options.filters,
            options.fields,
            SayRenderer(options.filters),
            options.listener,
            options.entities,
            options.zmanim,
        )
        availability = Availability(registry, all.keys, capabilities, launcher, options.filters)
        runner = PlanRunner(invoker, options.fields)
        automationRunner = AutomationRunner(invoker, runner, options.fields)
    }

    /** Saved automations run with the same tools as requests, but not under [mutex]: they hold no dialog state. */
    override suspend fun automations(): AutomationRunner = automationRunner

    override suspend fun handle(request: Request): Response = mutex.withLock {
        val now = request.now ?: LocalDateTime.now(clock)
        understood = null
        aboutPrivate = false
        openUndoWindow()
        expire(now)
        val actionBefore = lastAction
        val before =
            OpenDialog(question, choice, confirmations.toMap(), lastRun, compoundQuestion, rowChoice, planQuestion)
        val text = DialogWords.withoutWhat(request.text.trim())
        // An answer is read together with what was asked about: the hour may be there, and what to do here.
        listenFor(listOf(text) + request.alternatives + listOfNotNull(question?.utterance))
        val response = when {
            text.isEmpty() && request.alternatives.isEmpty() -> Response.NotUnderstood(Texts.EMPTY)

            // "בטל" after "הוספתי: חלב. עוד משהו?" is about the milk; "די" only ends it ([oneMore]).
            question?.goesOn == true && Words.isCancel(text) && !Words.isEnough(text) -> {
                clearPending()
                undoByWords(now)
            }

            hasPending() && Words.isCancel(text) && question?.goesOn != true -> {
                clearPending()
                Response.Done(Texts.CANCELLED)
            }

            hasPending() && lastOpen != null && isRepeat(text, now) -> askAgain(lastOpen!!)

            request.tool != null -> picked(request.tool, text, now) ?: understandFor(request.tool, request, text, now)

            else -> pickedRow(request, text, now)
                ?: pendingReply(text, now)
                // "לא תודה" with nothing asked declines, and is no request to undo or to turn something off (U13).
                // It ends the context, as a new request would.
                ?: declined(text)
                ?: again(text, now)
                ?: followUp(request, text, now)
                ?: lateAnswer(text, now)
                ?: understand(request, text, now)
        }
        heardLastAction = lastAction !== actionBefore
        if (response.isLockedOut()) reopen(before, now)
        // "תודה" after an action is about it: "בטל" right after still undoes it.
        if (Words.isThanks(text) && undoStack.justDone == null) undoStack.justDone = undoWindow
        response.also { rememberSaid(it, now) }
    }

    override suspend fun confirm(token: String): Response = mutex.withLock {
        val now = LocalDateTime.now(clock)
        aboutPrivate = false
        openUndoWindow()
        expire(now)
        val pending = confirmations.remove(token) ?: return@withLock Response.Failed(Texts.EXPIRED, "unknown token")
        val actionBefore = lastAction
        runPending(pending, now).also {
            heardLastAction = lastAction !== actionBefore
            rememberSaid(it, now)
        }
    }

    /** True when [text] asks to hear the last answer again ("מה אמרת?"), and nothing else. */
    private suspend fun isRepeat(text: String, now: LocalDateTime): Boolean {
        val top = recognize(text, recognition(now, maxResults = 1)).firstOrNull() ?: return false
        return top.toolId == REPEAT && top.score >= config.executeThreshold
    }

    /** The [open] question again, unless it is about something private and the phone was locked meanwhile. */
    private suspend fun askAgain(open: Response): Response {
        aboutPrivate = lastOpenPrivate
        return (if (lastOpenPrivate) lockedOut() else null) ?: open
    }

    /** Keeps what [response] says for `assistant.repeat`; a choice between options has nothing to say again. */
    private fun rememberSaid(response: Response, now: LocalDateTime) {
        // "הטלפון נעול" is no answer: once unlocked, "מה אמרת?" is about what was said or asked before it.
        if (response.isLockedOut()) return
        val said = when (response) {
            is Response.Done -> response.say
            is Response.Failed -> response.say
            is Response.NotUnderstood -> response.say
            is Response.NeedsInput -> response.question
            is Response.NeedsConfirmation -> response.summary
            is Response.DidYouMean -> null
        }
        val kept = aboutSaid && response is Response.Done
        aboutSaid = false
        if (!said.isNullOrBlank() && !kept) {
            lastSaid = said
            lastSaidPrivate = aboutPrivate
        }
        val rows = (response as? Response.Done)?.takeIf { it.asksWhich }
        // What asks for one thing more ("עוד משהו?") waits for it, and not for a row ([goOnWith]).
        rowChoice = rows?.takeIf { question?.goesOn != true }?.let { RowChoice.of(it, now) }
        // "לא הבנתי" answers nothing: "כן" after a cough is still about what was asked before it.
        if (response is Response.NotUnderstood && openConfirmation() != null) return
        lastOpen = response.takeIf {
            it is Response.NeedsInput || it is Response.NeedsConfirmation || it is Response.DidYouMean || rows != null
        }
        lastOpenPrivate = aboutPrivate
    }

    override suspend fun undo(): Response = mutex.withLock {
        openUndoWindow()
        // "עוד משהו?" was about what is undone now.
        question = question?.takeUnless { it.goesOn }
        rowChoice = null
        undoLast()
    }

    /** What the last call did can be undone by words in this one, and in no later one ([undoByWords]). */
    private fun openUndoWindow() {
        undoWindow = undoStack.justDone
        undoStack.justDone = null
    }

    override suspend fun holds(plan: Plan): Boolean? {
        if (plan.conditions == null) return true
        val context = BuiltinContext(LocalDateTime.now(clock), options.dryRun, options.fields.zone)
        val report = runner.run(plan.copy(steps = emptyList()), context)
        return if (report.error != null) null else report.conditionsMet
    }

    override suspend fun automationTools(): List<AutomationTool> = registry.tools.mapNotNull { registered ->
        val tool = registered.tool
        val kind = when (tool.kind) {
            ToolKind.TRIGGER -> AutomationTool.Kind.TRIGGER
            ToolKind.CONDITION -> AutomationTool.Kind.CONDITION
            else -> return@mapNotNull null
        }
        // An internal tool, without sentences, is not one to choose.
        if (registered.pack == null || tool.sentences == null) return@mapNotNull null
        AutomationTool(
            id = tool.id,
            kind = kind,
            name = tool.name.text,
            icon = texts.icon(tool.id),
            tags = tool.tags,
            params = tool.params.map { (name, spec) ->
                AutomationParam(
                    name = name,
                    type = spec.type.name.lowercase(),
                    required = spec.required,
                    ask = spec.ask?.text?.ifBlank { null },
                    suggest = spec.suggest,
                    choices = registry.listEntries(tool.id, name).orEmpty().map { entry ->
                        AutomationParam.Choice(entry.id, entry.synonyms.firstOrNull() ?: entry.id)
                    },
                )
            },
        )
    }

    override suspend fun step(text: String, open: Boolean): AutomationStep? = mutex.withLock {
        val now = LocalDateTime.now(clock)
        listenFor(listOf(text))
        val results = steps(text.trim(), recognition(now, null))
            .filter {
                registry.tool(it.toolId)?.tool?.kind?.let { k -> k == ToolKind.ACTION || k == ToolKind.QUERY } ==
                    true
            }
        val top = results.firstOrNull() ?: return@withLock null
        val runnerUp = results.drop(1).firstOrNull { it.toolId != top.toolId }
        // "תזכיר לי לקחת כביסה" without a time is a whole step: it reminds when the automation runs ([whenFired]).
        val without = top.missing.filter { !isSaidByTheTrigger(top.toolId, it) }
        if (without.any { !open || !isOpen(params(top.toolId).getValue(it)) }) return@withLock null
        if (!config.isClearWinner(top, runnerUp)) return@withLock null
        val step = whenFired(PlanBuilder.single(top, text), listOf(top), now).steps.singleOrNull()
            ?: return@withLock null
        AutomationStep(step, texts.named(told(top, now), now))
    }

    override suspend fun draft(text: String): AutomationDraftParts? = mutex.withLock {
        val now = LocalDateTime.now(clock)
        listenFor(listOf(text))
        val context = recognition(now, null)
        // As a request "שעה לפני הדלקת נרות תזכיר לי לכבות את הדוד" is one reminder. Here an automation is asked for, so
        // its hour is not worked out, and is left to the trigger.
        val read = recognizeCompound(text, context)
            ?: zmanim?.let { recognizeCompound(text, context.copy(zmanim = null)) }
            ?: return@withLock null
        val compound = whileSo(read) ?: read
        if (compound.kind != CompoundKind.AUTOMATION || compound.steps.isEmpty()) return@withLock null
        if (compound.trigger?.toolId == SAID && !saysCommand(compound)) return@withLock null
        // The editor has no place to ask about "מחר": it would open as if that had not been said.
        if (compound.leftOut.isNotEmpty()) return@withLock null
        val plan = nextTime(whenFired(PlanBuilder.compound(compound, text), compound.steps, now))
        if (PlanValidator(registry, options.filters).validate(plan).isNotEmpty()) return@withLock null
        if (plan.steps.size != compound.steps.size) return@withLock null
        parts(plan, compound, now)
    }

    override suspend fun toEdit(token: String): AutomationDraftParts? = mutex.withLock {
        expire(LocalDateTime.now(clock))
        val waiting = confirmations[token]?.action as? Action.Save ?: return@withLock null
        confirmations.remove(token)
        waiting.parts
    }

    /** [plan], which [compound] was understood as at [now], for the editor. */
    private fun parts(plan: Plan, compound: CompoundInterpretation, now: LocalDateTime) = AutomationDraftParts(
        trigger = plan.trigger,
        conditions = plan.conditions?.calls().orEmpty(),
        steps = plan.steps.zip(compound.steps) { step, read ->
            AutomationStep(step, texts.named(told(read, now), now))
        },
        condition = plan.conditions,
        repeat = plan.options.repeat,
        putBack = compound.putBack,
        askFirst = compound.askFirst,
    )

    override suspend fun describe(call: PlanCall): String? = mutex.withLock {
        val outcome = runCatching { dryRun(call, LocalDateTime.now(clock)) }.getOrNull() ?: return@withLock null
        if (!outcome.ok) return@withLock null
        outcome.data["text"]?.let { Values.text(it) }?.ifBlank { null }
    }

    override suspend fun preview(call: PlanCall): CallPreview? = mutex.withLock {
        val outcome = runCatching { dryRun(call, LocalDateTime.now(clock)) }.getOrNull() ?: return@withLock null
        CallPreview(outcome.ok, outcome.data, (outcome.say?.ifBlank { null } ?: Texts.missing(outcome.missing)))
    }

    override suspend fun check(plan: Plan, steps: List<String>): AutomationCheck = mutex.withLock {
        val now = LocalDateTime.now(clock)
        if (plan.steps.isEmpty()) return@withLock AutomationCheck.Failed(Texts.NO_STEPS)
        if (PlanValidator(registry, options.filters, asks = plan.trigger == null).validate(plan).isNotEmpty()) {
            return@withLock AutomationCheck.Failed(Texts.VALUE_MISSING)
        }
        val trigger = plan.trigger?.let { dryRun(it, now) }
        if (trigger != null && !trigger.ok) {
            val say = trigger.say?.ifBlank { null } ?: Texts.missing(trigger.missing) ?: Texts.AUTOMATION_NEVER
            return@withLock AutomationCheck.Failed(say)
        }
        val checks = plan.conditions?.calls().orEmpty().associateWith { dryRun(it, now) }
        checks.values.firstOrNull { !it.ok }?.let { failed ->
            val say = failed.say?.ifBlank { null } ?: Texts.missing(failed.missing) ?: Texts.CONDITION_NEVER
            return@withLock AutomationCheck.Failed(say)
        }
        val data = trigger?.data.orEmpty()
        val saved = toSave(plan, data)
        val fires = data["text"]?.let { Values.text(it) }?.ifBlank { null }
            ?.let { if (saved.options.repeat.single) texts.once(it) else it }
            ?: plan.trigger?.let { texts.toolName(it.call) }
            ?: Texts.NO_TRIGGER
        AutomationCheck.Ok(
            saved,
            AutomationText(
                trigger = fires,
                conditions = texts.conditions(plan.conditions) { call ->
                    checks[call]?.data?.get("text")?.let { Values.text(it) }?.ifBlank { null }
                        ?: texts.toolName(call.call)
                },
                steps = steps.joinToString(", ואז "),
                triggerTool = plan.trigger?.call,
            ),
            permissions = (permissions(data) + checks.values.flatMap { permissions(it.data) }).distinct()
                .filterNot { capabilities.hasPermission(it) },
        )
    }

    override suspend fun run(plan: Plan, label: String, onRan: (suspend (RunReport) -> Unit)?): Response =
        mutex.withLock {
            val now = LocalDateTime.now(clock)
            openUndoWindow()
            expire(now)
            clearPending()
            lastRun = null
            val last = plan.steps.lastOrNull() ?: return@withLock Response.Failed(Texts.FAILED, "an empty plan")
            understood = Understood(last.call, label, 1.0)
            begin(Action.Run(plan, label, onRan), now).also { rememberSaid(it, now) }
        }

    /** Goes on with [run]: asks for what its steps were made without, then asks to approve it when it should, and runs. */
    private suspend fun begin(run: Action.Run, now: LocalDateTime): Response {
        val plan = run.plan
        heldBack(plan)?.let { return it }
        openValue(plan)?.let { (index, param) ->
            planQuestion = PlanQuestion(run, index, param, now)
            return ask(registry.tool(plan.steps[index].call)!!.tool, param, retry = false)
        }
        val asks = when (plan.options.confirm) {
            ConfirmOption.ALWAYS -> true
            ConfirmOption.NEVER -> false
            ConfirmOption.AUTO -> plan.steps.any { alwaysAsks(it.call) }
        }
        if (!asks) return execute(plan, now, run.label, onRan = run.onRan)
        val token = remember(run, now)
        return Response.NeedsConfirmation(
            Texts.confirm(run.label),
            texts.card(plan.steps.last().call, run.label),
            token,
        )
    }

    /** The first value that a step of [plan] cannot do without and does not have: the index of the step, and its param. */
    private fun openValue(plan: Plan): Pair<Int, String>? = plan.steps.withIndex().firstNotNullOfOrNull { (i, step) ->
        openValues(PlanCall(step.call, step.args)).firstOrNull()?.let { i to it }
    }

    /** The params that [call] needs, that it does not have, and that its tool has a question for. */
    private fun openValues(call: PlanCall): List<String> =
        params(call.call).filter { (name, spec) -> isOpen(spec) && name !in call.args }.keys.toList()

    private fun isOpen(spec: ParamSpec) = spec.required && spec.default == null && spec.ask != null

    override suspend fun questions(call: PlanCall): List<String> = mutex.withLock {
        val params = params(call.call)
        openValues(call).mapNotNull { params.getValue(it).ask?.he }
    }

    /**
     * The reply to what a step of an action was made without. Null when it is a confident request of its own, which
     * drops the action.
     */
    private suspend fun answerPlan(asked: PlanQuestion, text: String, now: LocalDateTime): Response? {
        val step = asked.run.plan.steps[asked.index]
        val tool = registry.tool(step.call)?.tool ?: return null
        val spec = tool.params.getValue(asked.param)
        val fresh = recognize(text, recognition(now)).firstOrNull()
            ?.takeIf { it.score >= config.executeThreshold && it.toolId != tool.id }
        if (fresh != null && !isAnswer(text, fresh, spec) && !isValue(text, fresh, spec, tool, now)) {
            planQuestion = null
            return null
        }
        val value = parseAnswer(text, spec, listEntries(tool, spec), now)
        if (value == null) {
            planQuestion = asked.copy(at = now)
            return ask(tool, asked.param, retry = true)
        }
        planQuestion = null
        val filled = step.copy(args = step.args + ParamValues.toJson(mapOf(asked.param to value)))
        val steps = asked.run.plan.steps.toMutableList().also { it[asked.index] = filled }
        val label = Texts.answered(asked.run.label, text.trim())
        understood = Understood(asked.run.plan.steps.last().call, label, 1.0)
        return begin(asked.run.copy(plan = asked.run.plan.copy(steps = steps), label = label), now)
    }

    private fun alwaysAsks(toolId: String): Boolean =
        registry.tool(toolId)?.tool?.effectiveConfirm == ConfirmPolicy.ALWAYS

    /** Set by [proceed] and [clarify] while [handle] runs. */
    @Volatile
    private var understood: Understood? = null

    override fun lastUnderstood(): Understood? = understood

    private fun remember(interpretation: Interpretation, now: LocalDateTime) {
        understood = Understood(interpretation.toolId, texts.interpretation(interpretation, now), interpretation.score)
    }

    /** The plan waiting for confirmation under [token], if any (to show it, or to save it elsewhere). */
    suspend fun pendingPlan(token: String): Plan? =
        mutex.withLock { (confirmations[token]?.action as? Action.Run)?.plan }

    private fun hasPending(): Boolean = question != null || choice != null || rowChoice != null ||
        compoundQuestion != null || planQuestion != null || openConfirmation() != null

    /**
     * The confirmation that "כן", "לא" and "בטל" answer: the last one asked, while nothing else was answered since. One from
     * before that only has its buttons.
     */
    private fun openConfirmation(): Pending? =
        confirmations.values.lastOrNull()?.takeIf { lastOpen is Response.NeedsConfirmation }

    private fun clearPending() {
        question = null
        compoundQuestion = null
        planQuestion = null
        choice = null
        rowChoice = null
        confirmations.clear()
    }

    /**
     * A request that is held back leaves what was open [before] it open, from [now]: "המזגן" after "איזה פתק למחוק?" is
     * still the answer to it once the phone is unlocked, and "כן" still confirms.
     */
    private fun reopen(before: OpenDialog, now: LocalDateTime) {
        question = before.question?.copy(at = now)
        choice = before.choice?.again(now)
        rowChoice = before.rowChoice?.again(now)
        confirmations.clear()
        before.confirmations.forEach { (token, pending) -> confirmations[token] = Pending(pending.action, now) }
        lastRun = before.lastRun?.run { LastRun(interpretation, utterance, now, undo, next) }
        compoundQuestion = before.compoundQuestion?.copy(at = now)
        planQuestion = before.planQuestion?.copy(at = now)
    }

    private fun expire(now: LocalDateTime) {
        question?.takeIf { it.at.plus(options.dialogTimeout) < now }?.let {
            late = it
            question = null
        }
        if (late?.let { it.at.plus(LATE) < now } == true) late = null
        if (compoundQuestion?.let { it.at.plus(options.dialogTimeout) < now } == true) compoundQuestion = null
        if (planQuestion?.let { it.at.plus(options.dialogTimeout) < now } == true) planQuestion = null
        if (choice?.let { it.at.plus(options.dialogTimeout) < now } == true) choice = null
        if (rowChoice?.let { it.at.plus(options.dialogTimeout) < now } == true) rowChoice = null
        if (lastTool?.let { it.second.plus(options.dialogTimeout) < now } == true) lastTool = null
        if (lastRun?.let { it.at.plus(options.dialogTimeout) < now } == true) lastRun = null
        confirmations.entries.removeIf { it.value.at.plus(options.confirmationTimeout) < now }
    }

    /**
     * The row that is picked by words after an answer that asked which one was meant, as a tap on it: "לוי" after
     * "לאיזה נועם?". Null when nothing asked, or [text] picks none.
     */
    private suspend fun pickedRow(request: Request, text: String, now: LocalDateTime): Response? {
        val open = rowChoice ?: return null
        if (open.isOffer && Words.isNone(text)) return declined("לא")
        val picked = open.pick(listOf(text) + request.alternatives)
            ?: if (open.isOffer && Words.isYes(text)) open.only ?: return open.which() else saidWhole(open, text, now)
        return picked?.let { understand(request.copy(text = it, alternatives = emptyList()), it, now) }
    }

    /**
     * The row of [open] that is picked by a whole request like its own: "תתקשר לשנייה" after "לחייג לאחת מהן?" is the second
     * call, and nobody called "שנייה".
     */
    private suspend fun saidWhole(open: RowChoice, text: String, now: LocalDateTime): String? {
        if (!open.isOffer) return null
        val context = recognition(now, maxResults = 1)
        val said = recognize(text, context).firstOrNull() ?: return null
        val picked = said.params.values.singleOrNull()?.raw?.let { open.pick(listOf(it)) } ?: return null
        return picked.takeIf { recognize(it, context).firstOrNull()?.toolId == said.toolId }
    }

    /** A reply to the pending confirmation, choice or question; null when [text] is a new request. */
    private suspend fun pendingReply(text: String, now: LocalDateTime): Response? {
        val asked = openConfirmation()
        // "כן, שלמה ארצי": one of what was asked about, by a value of it.
        DialogWords.afterYes(text)?.let { name ->
            val read = (asked?.action as? Action.Proceed)?.interpretation
            if (asked != null && read != null && says(read, name)) {
                confirmations.values.removeIf { it.action == asked.action }
                return runPending(asked, now)
            }
            choice?.let { open ->
                val index = open.indexOf(name) ?: open.options.indexOfFirst { says(it, name) }.takeIf { it >= 0 }
                if (index != null) return pick(open, open.options[index], now)
            }
        }
        if (asked != null && (Words.isYes(text) || Words.isNo(text))) {
            // The last one asked, and the same question from before: a request that got no answer is said again.
            confirmations.values.removeIf { it.action == asked.action }
            return if (Words.isYes(text)) runPending(asked, now) else Response.Done(Texts.NOT_DONE)
        }
        // Said by its name, as it is written: "התכוונתם לזה: פנס?" and "פנס". Or by its verb: "תשלח" after "הודעה: אמא,
        // אני בדרך. לבצע?" sends it, and is no new message that has nobody to go to.
        val offered = (asked?.action as? Action.Proceed)?.interpretation
        val waiting = offered?.toolId ?: (asked?.action as? Action.Run)?.plan?.steps?.singleOrNull()?.call
        if (asked != null &&
            (
                (offered != null && Choice.isNamed(texts.interpretation(offered, now), text)) ||
                    (waiting != null && isVerbOf(waiting, text, now))
                )
        ) {
            confirmations.values.removeIf { it.action == asked.action }
            return runPending(asked, now)
        }
        choice?.let { pendingChoice ->
            val index = pendingChoice.indexOf(text)
            if (index != null) return pick(pendingChoice, pendingChoice.options[index], now)
            pickedWithValue(pendingChoice, text, now)?.let { return it }
            pickedWay(pendingChoice, text, now)?.let { return it }
        }
        compoundQuestion?.let { asked -> answerCompound(asked, text, now)?.let { return it } }
        planQuestion?.let { asked -> answerPlan(asked, text, now)?.let { return it } }
        val pendingQuestion = question ?: return null
        if (pendingQuestion.goesOn) return oneMore(pendingQuestion, text, now)
        return answer(pendingQuestion, text, now)
    }

    /** Whether [text] is a request of [toolId] without any value: "תשלח", "כן, תשלח". */
    private suspend fun isVerbOf(toolId: String, text: String, now: LocalDateTime): Boolean {
        val said = DialogWords.afterYes(text) ?: text
        val read = recognize(said, recognition(now, maxResults = 1)).firstOrNull() ?: return false
        return read.toolId == toolId && read.score >= config.executeThreshold && read.params.isEmpty() &&
            read.missing.isNotEmpty() && read.unparsed.isEmpty()
    }

    /** Whether a value of [read] is [name], as it was said. */
    private fun says(read: Interpretation, name: String): Boolean = read.params.values.any { value ->
        val said = when (value) {
            is SlotValue.Entity -> value.query
            is SlotValue.Text -> value.value
            else -> value.raw
        }
        ParamValues.normalizeText(said) == ParamValues.normalizeText(name)
    }

    /**
     * An option of [asked] that is picked by its name together with its one free value: "ניגון לפי שם שלמה ארצי" after
     * "התכוונתם ל…: ניגון לפי שם / מה מתנגן". Read as a request the name would be a part of the value. Null when [text] names
     * no option, or more is asked of the tool than those words.
     */
    private suspend fun pickedWithValue(asked: Choice, text: String, now: LocalDateTime): Response? {
        val (option, rest) = asked.withRest(text) ?: return null
        val tool = registry.tool(option.toolId)?.tool ?: return null
        val (name, spec) = tool.params.entries.singleOrNull { (_, spec) -> spec.required && spec.default == null }
            ?.takeIf { (_, spec) -> spec.type.slotType.takesAnyWords }?.toPair() ?: return null
        val value = parseAnswer(rest, spec, listEntries(tool, spec), now) ?: return null
        choice = null
        val whole = option.copy(params = option.params + (name to value), missing = option.missing - name)
        return proceed(whole, "${asked.utterance} $rest", now, confirmed = false)
    }

    /**
     * How to get to an address that was said alone, after it was asked: "ניווט" and "במפה" by a word of an option's name,
     * and "באוטובוס" by the request that it makes with the address. Null when it is neither.
     */
    private suspend fun pickedWay(asked: Choice, text: String, now: LocalDateTime): Response? {
        if (asked.options.none { it.isAddress }) return null
        val option = asked.byWord(text)
        val whole = "ל${asked.utterance} $text"
        val read = option ?: recognize(whole, recognition(now)).firstOrNull()?.takeIf {
            it.score >= config.executeThreshold && it.missing.isEmpty() && it.leftOut.isEmpty() && it.unparsed.isEmpty()
        } ?: return null
        choice = null
        return proceed(read, if (option != null) asked.utterance else whole, now, confirmed = false)
    }

    /**
     * The reply to the choice an automation's trigger was asked for: the automation goes on with it. Null when the reply
     * is a confident new request, which drops the question.
     */
    private suspend fun answerCompound(asked: CompoundQuestion, text: String, now: LocalDateTime): Response? {
        val trigger = asked.compound.trigger ?: return null
        val tool = registry.tool(trigger.toolId)?.tool ?: return null
        val spec = tool.params.getValue(asked.param)
        val picked = parseAnswer(text, spec, listEntries(tool, spec), now)
        if (picked == null || (isChoice(spec) && picked !is SlotValue.Enum)) {
            val fresh = recognize(text, recognition(now)).firstOrNull()
            if (fresh != null && fresh.score >= config.executeThreshold) {
                compoundQuestion = null
                return null
            }
            compoundQuestion = asked.copy(at = now)
            return ask(tool, asked.param, retry = true)
        }
        compoundQuestion = null
        return handleCompound(asked.compound.withTrigger(asked.param, picked), asked.utterance, now)
    }

    private suspend fun understand(request: Request, text: String, now: LocalDateTime): Response {
        question = null
        compoundQuestion = null
        choice = null
        lastRun = null
        late = null
        val hypotheses = (listOf(text) + request.alternatives.map { it.trim() })
            .filter { it.isNotEmpty() }
            .distinct()
            .take(RANK_WEIGHTS.size)
        twoAutomations(text, now)?.let { return it }
        // Not one reminder of 9:52: "תזכיר לי לשתות מים כל חצי שעה בין שמונה לעשר".
        everyBetween(text, recognition(now))?.let { return handleCompound(it, text, now) }
        val meant = meant(hypotheses, recognition(now, lastTool?.first))
        return when (meant) {
            is Meant.Parts -> handleCompound(meant.compound, meant.said, now)

            is Meant.One -> when (val decision = meant.decision) {
                // "תתקשרו אליו" asks whom to call, and the answer is not read behind "אליו".
                is Decision.Run -> proceed(
                    decision.reading,
                    DialogWords.pointsBack(meant.said)?.takeIf { decision.reading.missing.isNotEmpty() }
                        ?.let { (verb, _, rest) -> "$verb $rest".trim() } ?: meant.said,
                    now,
                    confirmed = false,
                )

                is Decision.RunPart -> partly(decision.reading, meant.said, now)

                is Decision.Ask -> offer(decision.options, meant.said, now)
            }
        }
    }

    /** What a new request means, and what to do with it: [said] is the speech hypothesis that it was read in. */
    private sealed interface Meant {
        val said: String

        data class One(override val said: String, val decision: Decision) : Meant

        /** Several things to do, or an automation. */
        data class Parts(override val said: String, val compound: CompoundInterpretation) : Meant
    }

    /** What a request, heard as one of [hypotheses], means. Nothing is done, asked or remembered. */
    private suspend fun meant(hypotheses: List<String>, context: RecognitionContext): Meant {
        val readings = hypotheses.mapIndexed { i, hypothesis ->
            // "לא תודה" is no undo, whatever else it may be read as (U50).
            val results = recognize(hypothesis, context).filterNot { it.toolId == UNDO && Words.isThanks(hypothesis) }
                .map(::withoutPronouns)
            Reading(hypothesis, results, results.firstOrNull()?.let { 0.8 * it.score + 0.2 * RANK_WEIGHTS[i] })
        }
        val best = readings.filter { it.rank != null }.maxByOrNull { it.rank!! } ?: readings.first()
        val top = best.results.firstOrNull()
        val commandAsked = top?.toolId == NEW_COMMAND
        // What lacks a value, or left out words that say one, may be an automation, whose trigger says it.
        val lacks = top != null && (top.missing.isNotEmpty() || top.unparsed.isNotEmpty())
        // With an hour of its own it has when, and what it says of the sun is told and asked about.
        top?.takeIf { it.missing.isNotEmpty() }?.unparsed?.singleOrNull()?.let { zman ->
            withTheSun(top, best.text, zman, context)?.let { return Meant.Parts(best.text, it) }
            // "כל יום חצי שעה לפני השקיעה" says when, and what to do is asked first: with it, it is an automation.
            if (isByTheSun(top, zman)) return Meant.One(best.text, Decision.Run(top))
        }
        val joined = " ו" in best.text
        val onlyIf = top != null && saysIf(top)
        // "תשלח לי התראה כשהסוללה חלשה" is not a notification that says "כשהסוללה חלשה", and "תזכיר לי כשאני מגיע הביתה
        // בלילה לקחת כביסה" is no reminder of tonight.
        val onlyWhen = (top?.toolId == NOTIFY || top?.toolId == REMIND) && top?.params?.get(NOTIFY_TEXT).let {
            it is SlotValue.Text && (it.value.startsWith(WHEN) || it.value.startsWith("$IF "))
        }
        val several = commandAsked || lacks || joined || onlyIf || onlyWhen
        val unsure = top == null || top.score < config.executeThreshold || top.mayBeSeveral || several
        // What can be put back may be asked for a while, whose words read as a value too: "ווליום לחמש דקות" is no 5%.
        // So may music, which stops then: "תנגן שיר לשעה" is no song of that name.
        if (unsure || invoker.restorable(top!!.toolId) || top.toolId == PLAY) {
            val compound = recognizeCompound(best.text, context)
            val beatsTop = when {
                top == null -> true

                // "תשתיק את הטלפון לעשרים דקות": what is changed is also put back, and nothing was left out.
                compound != null && (compound.steps.lastOrNull()?.toolId == RESTORE || playsAndStops(compound)) ->
                    complete(compound)

                // "בשבתות תפעיל נא לא להפריע": when to do it was not a part of what was read.
                !unsure -> compound?.kind == CompoundKind.AUTOMATION && compound.score > top.score && complete(compound)

                // "כשאני אומר לילה טוב תכבו את הפנס" says the whole command: it is offered for saving, and the tool that
                // opens a new one to be written by hand is for a request that is not understood to its end. Without "אומר"
                // ("אם אני בבית תדליק וויפי") nobody asked for a command, and parts that are all clear are what was meant.
                commandAsked -> compound != null && (saysCommand(compound) || clearerThan(top, compound))

                // "תוסיף חלב ותתקשר לאמא": the item took the next request with it, and the recognizer found the two. When
                // one of them lacks a value it says so, and does not do what was not asked.
                top.mayBeSeveral && top.score >= config.executeThreshold && compound?.marked == false -> true

                // "תזכיר לי כל יום עשרים דקות לפני השקיעה להתפלל": a reminder without an hour, or an automation that has all.
                lacks && compound?.kind == CompoundKind.AUTOMATION && complete(compound) &&
                    compound.score >= config.executeThreshold -> true

                // "כל יום בשמונה תזכיר לי לקחת כדור אם אני בבית": the reminder took the condition as a part of its text.
                onlyIf && compound?.repeat == Repeat.ALWAYS && compound.conditions.isNotEmpty() && complete(compound) &&
                    compound.score >= config.executeThreshold -> true

                onlyWhen && compound?.kind == CompoundKind.AUTOMATION && complete(compound) -> true

                // "שימו ווליום על 30 ותנגנו" as one sets the volume, and says nothing of the music.
                joined && !lacks && top.score >= config.executeThreshold && !top.mayBeSeveral ->
                    compound != null && isMissedBy(top, compound, best.text)

                // A compound reading that lacks a required value does not beat a single reading that has them all (U48):
                // "שעון מעורר לשבת בשבע וחצי" is no automation that sets an alarm without an hour.
                // One whose trigger only lacks an hour does, when the single reading is no clear one of all the words.
                else -> compound?.let {
                    val partly = top.unparsed.isNotEmpty() || top.score < config.executeThreshold
                    it.score > top.score &&
                        (complete(it) || top.missing.isNotEmpty() || (partly && asksOfTrigger(it)))
                } == true
            }
            if (compound != null && compound.steps.isNotEmpty() && beatsTop &&
                reading { decisions.isNoCompound(best.text, compound, best.results, recognition(context.now)) } != true
            ) {
                val one = if (compound.marked) {
                    null
                } else {
                    reading {
                        decisions.asOne(best.text, compound, broken = false, best.results, recognition(context.now))
                    }
                }
                return one?.let { Meant.One(best.text, it) } ?: Meant.Parts(best.text, compound)
            }
        }
        val understood = top != null && top.score >= config.suggestThreshold
        val said = if (understood) best.text else reading { decisions.likeliest(hypotheses, RANK_WEIGHTS) } ?: best.text
        val results = if (understood) best.results else emptyList()
        return Meant.One(said, reading { decisions.decide(said, results, context) } ?: Decision.Ask(emptyList()))
    }

    override suspend fun meaning(text: String): Meaning = mutex.withLock {
        val now = LocalDateTime.now(clock)
        listenFor(listOf(text))
        fun understood(readings: List<Interpretation>) =
            readings.map { Understood(it.toolId, texts.interpretation(it, now), it.score) }
        when (val meant = meant(listOf(text.trim()), recognition(now))) {
            is Meant.Parts -> {
                val compound = meant.compound
                Meaning(Meaning.Does.SEVERAL, understood(listOfNotNull(compound.trigger) + compound.steps))
            }

            is Meant.One -> when (val decision = meant.decision) {
                is Decision.Run -> Meaning(Meaning.Does.RUN, understood(listOf(decision.reading)))
                is Decision.RunPart -> Meaning(Meaning.Does.ASK, understood(listOf(decision.reading)))
                is Decision.Ask -> Meaning(Meaning.Does.ASK, understood(decision.options))
            }
        }
    }

    /**
     * The question whether one other thing was meant by [utterance] than its parts ([compound]), when the guess is sure of
     * it ([Decisions.asOne]); null when they are what was meant. As one request it reads as [results].
     */
    private suspend fun asOne(
        compound: CompoundInterpretation,
        broken: Boolean,
        results: List<Interpretation>,
        utterance: String,
        now: LocalDateTime,
    ): Response? = reading { decisions.asOne(utterance, compound, broken, results, recognition(now)) }
        ?.let { offer(it.options, utterance, now) }

    /** "לא" or "לא תודה" with nothing asked: "בסדר.", and the last run is no longer open to corrections. */
    private fun declined(text: String): Response? {
        if (!Words.isNo(text)) return null
        lastRun = null
        return Response.Done(Texts.OK)
    }

    /**
     * Whether [compound] is a command said whole: something that is clearly to be done follows its words. "כשאני אומר
     * לילה טוב" is only the words of one, although "טוב" by itself is a little like "בוקר טוב". So is "כשאני אומר שלום
     * בית", although "בית" by itself is the way home: one word at the end is a word of what is said.
     */
    private fun saysCommand(compound: CompoundInterpretation): Boolean = compound.trigger?.toolId == SAID &&
        complete(compound) && compound.steps.all { it.score >= config.executeThreshold } &&
        compound.said.singleOrNull()?.trim()?.contains(' ') != false

    /**
     * Whether a text of [reading] has an "אם" that may tell when to do it. What is asked about ("לבדוק אם הדלת נעולה",
     * "לשאול את אמא אם היא באה") is a part of the text.
     */
    private fun saysIf(reading: Interpretation): Boolean =
        reading.params.values.filterIsInstance<SlotValue.Text>().any { text ->
            val words = text.value.split(' ')
            val at = words.indexOf(IF)
            at > 0 && words.take(at).none { it in ASKED_ABOUT }
        }

    /** Whether [compound] plays something for a while: it plays, waits and stops, as in "תנגן שיר לשעה". */
    private fun playsAndStops(compound: CompoundInterpretation): Boolean {
        val tools = compound.steps.map { it.toolId }
        return compound.marked && compound.kind == CompoundKind.IMMEDIATE && tools.size == 3 &&
            tools[0] in setOf(PLAY, MEDIA) && tools[1] == WAIT_TOOL && tools[2] == MEDIA
    }

    /**
     * Whether [top], a clear reading of the whole [text], left out or swallowed a request after an "ו" that [compound] has:
     * different things to do, all of them clear. What follows in a message may be said to whom it is sent ("תכתבו לדני
     * שאני מאחר ותתקשר אליי"), so there it stays.
     */
    private fun isMissedBy(top: Interpretation, compound: CompoundInterpretation, text: String): Boolean {
        val steps = compound.steps
        if (compound.marked || compound.trigger != null || compound.conditions.isNotEmpty()) return false
        if (steps.distinctBy { it.toolId }.size < maxOf(2, steps.size) || !complete(compound)) return false
        if (steps.any { it.score < config.executeThreshold || it.unparsed.isNotEmpty() }) return false
        val next = compound.said.drop(1)
        if (next.size != steps.size - 1 || next.any { " ו${it.removePrefix("ו")}" !in text }) return false
        val texts = top.params.values.filterIsInstance<SlotValue.Text>().map { it.value }
        if (next.none { said -> texts.any { said in it } }) return compound.score > top.score
        // "לקנות נרות ולנסוע לכותל" is all of it what to be reminded of.
        if (next.any { it.removePrefix("ו").startsWith("ל") }) return false
        return top.params.values.none { it is SlotValue.Entity } && steps.drop(1).all { it.score >= SURE_SCORE }
    }

    /** Whether [top], which opens a new command, is a guess, and [compound] is clear and speaks of no command. */
    private fun clearerThan(top: Interpretation, compound: CompoundInterpretation): Boolean =
        top.score < config.executeThreshold && compound.trigger?.toolId != SAID && complete(compound) &&
            compound.score >= config.executeThreshold

    /**
     * Whether every part of [compound] has its required values. The time of a step of an automation may be left to its
     * trigger ([whenFired]): "בכל ערב שבת, שעה לפני הדלקת נרות, תזכיר לי לכבות את הדוד" lacks nothing.
     */
    private fun complete(compound: CompoundInterpretation): Boolean {
        val automation = compound.kind == CompoundKind.AUTOMATION
        return (listOfNotNull(compound.trigger) + compound.conditions).all { it.missing.isEmpty() } &&
            compound.steps.all { step -> step.missing.all { automation && isSaidByTheTrigger(step.toolId, it) } }
    }

    /**
     * A request for [toolId] only ([Request.tool]): the best reading for that tool among the speech hypotheses runs, as
     * a confident one would. Without one, the words are the answer to the tool's first question ("שלמה ארצי" is the
     * song, "אמא" the contact), read as a reply to it would be; and when they are not that either, it asks the question.
     * A tool that is not installed is read as an ordinary request.
     */
    private suspend fun understandFor(toolId: String, request: Request, text: String, now: LocalDateTime): Response {
        val tool = registry.tool(toolId)?.tool ?: return understand(request, text, now)
        question = null
        choice = null
        lastRun = null
        val hypotheses = (listOf(text) + request.alternatives.map { it.trim() }).filter { it.isNotEmpty() }.distinct()
        val context = recognition(now, toolId, maxResults = FOR_TOOL_RESULTS)
        for (hypothesis in hypotheses) {
            val read = recognize(hypothesis, context)
                .firstOrNull { it.toolId == toolId && it.score >= config.suggestThreshold }
            if (read != null) return proceed(read, hypothesis, now, confirmed = false)
        }
        val param = tool.params.entries.firstOrNull { (_, spec) -> spec.required && spec.default == null }?.key
            ?: return Response.NotUnderstood(Texts.NOT_UNDERSTOOD)
        val spec = tool.params.getValue(param)
        val asked = Interpretation(toolId, emptyMap(), score = 1.0, missing = listOf(param))
        val value = hypotheses.firstNotNullOfOrNull { parseAnswer(it, spec, listEntries(tool, spec), now) }
        if (value == null) {
            // Chosen from what was only guessed: what the words do say is kept, and the rest is asked for.
            val said = reading { recognizer.readAs(toolId, text, context, options.guesser) }
            if (said != null && said.params.isNotEmpty()) return proceed(said, text, now, confirmed = false)
            remember(asked, now)
            question = Question(asked, text, param, confirmed = false, now)
            return ask(tool, param, retry = false)
        }
        return proceed(asked.copy(params = mapOf(param to value), missing = emptyList()), text, now, confirmed = false)
    }

    /**
     * [toolId] picked from the "did you mean" that is open for the same words (U54): that option goes on. Null when no
     * such choice is open: then the words are read for that tool ([understandFor]), as "נסו שוב", history and a second
     * tap send them once the choice is gone.
     */
    private suspend fun picked(toolId: String, text: String, now: LocalDateTime): Response? {
        val open = choice?.takeIf { it.utterance == text } ?: return null
        val option = open.options.firstOrNull { it.toolId == toolId } ?: return null
        return pick(open, option, now)
    }

    /**
     * [option] was picked from [open], and the same words are read as it from now on. Picking settles what was meant,
     * not whether to do it: a tool that always asks still asks.
     */
    private suspend fun pick(open: Choice, option: Interpretation, now: LocalDateTime): Response {
        choice = null
        options.picks?.set(said(open.utterance), option.toolId)
        return proceed(option, open.utterance, now, confirmed = false)
    }

    /**
     * [reading], of words that are asked about, lacks which thing it is about when they say nothing of it: "ביטול תזכורת"
     * that is chosen for words that were heard wrong asks which one, and does not take the next.
     */
    private fun asksWhich(reading: Interpretation): Interpretation {
        if (reading.params.isNotEmpty() || reading.missing.isNotEmpty()) return reading
        val which = registry.tool(reading.toolId)?.tool?.params?.entries?.singleOrNull { (_, spec) ->
            !spec.required && spec.type == ParamType.TEXT && spec.ask != null && spec.default == null
        }?.key ?: return reading
        return reading.copy(missing = listOf(which))
    }

    /**
     * The one of [candidates] that was picked for the same words before. Null when none was, and when the words were
     * just read by it and are said again: it may not have been what was wanted, so it is asked once more.
     */
    private suspend fun pickedBefore(
        candidates: List<Interpretation>,
        utterance: String,
        now: LocalDateTime,
    ): Interpretation? {
        val key = said(utterance)
        val toolId = options.picks?.get(key) ?: return null
        val again = byPick?.let { (last, at) -> last == key && at.plus(options.dialogTimeout) >= now } == true
        byPick = if (again) null else key to now
        return candidates.firstOrNull { it.toolId == toolId }?.takeUnless { again }
    }

    /** How a request at [now] is read: after [lastToolId], with the apps installed now ([EngineOptions.apps]). */
    private fun recognition(now: LocalDateTime, lastToolId: String? = null, maxResults: Int = MAX_RESULTS) =
        RecognitionContext(
            now,
            lastToolId = lastToolId,
            maxResults = maxResults,
            apps = options.apps(),
            known = options.known(),
            zmanim = zmanim,
        )

    /** Finds when the zmanim are, when one of [texts] names one: where the user is takes a moment to find. */
    private suspend fun listenFor(texts: List<String>) {
        zmanim = if (texts.any(ZmanTimes::areIn)) options.zmanim() else null
    }

    /**
     * Single-tool readings of [text]: actions and queries. A trigger or a condition is only ever part of a compound
     * request ("כל יום בשבע תעביר לשקט"); "כל יום בשבע" on its own is not something to run.
     */
    private suspend fun recognize(text: String, context: RecognitionContext): List<Interpretation> =
        steps(text, context).filterNot { it.toolId == WAKE || it.toolId in TELLS }

    /** [recognize] of what an automation does, which can also be to wake up when it runs. */
    private suspend fun steps(text: String, context: RecognitionContext): List<Interpretation> = reading {
        recognizer.recognize(text, context.copy(kinds = SINGLE_KINDS)).sortedByDescending { it.score }
    }.orEmpty()

    /** [text] as a request of several parts, or as an automation; null when it is neither. */
    private suspend fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? =
        SaidTrigger.between(SaidTrigger.named(text)).let { said ->
            everyBetween(said, context) ?: whileAfter(said, context) ?: compound(said, context)
        }

    /** An automation of every while between hours that end the request ([SaidTrigger.hoursFirst]). */
    private suspend fun everyBetween(text: String, context: RecognitionContext): CompoundInterpretation? =
        SaidTrigger.hoursFirst(text).firstNotNullOfOrNull { said ->
            compound(said, context)?.takeIf {
                val every = it.trigger
                every?.toolId == EVERY && EVERY_FROM in every.params && every.unparsed.isEmpty() && complete(it) &&
                    it.score >= config.executeThreshold && it.steps.all { step -> step.unparsed.isEmpty() }
            }
        }

    /**
     * An automation that runs a while after its trigger ("חמש דקות אחרי שאני יוצא מהבית"): it waits first, and then does
     * the rest. A time of the day counts it by itself ("שעה אחרי שיוצאת שבת"). Null when [text] says none.
     */
    private suspend fun whileAfter(text: String, context: RecognitionContext): CompoundInterpretation? =
        SaidTrigger.after(text).firstNotNullOfOrNull { said ->
            val wait = steps("$WAIT_VERB ${said.length}", context).firstOrNull()?.takeIf {
                it.toolId == WAIT_TOOL && it.unparsed.isEmpty() && it.params.keys == setOf(WAIT_FOR) &&
                    it.score >= config.executeThreshold
            } ?: return@firstNotNullOfOrNull null
            compound(said.rest, context)
                ?.takeIf { it.trigger != null && complete(it) && it.score >= config.executeThreshold }
                ?.let { read ->
                    val zman = read.trigger?.takeIf { it.toolId == ZMANIM }
                    if (zman == null) return@let read.copy(steps = listOf(wait) + read.steps)
                    read.copy(
                        trigger = zman.copy(params = zman.params + (ZMAN_AFTER to wait.params.getValue(WAIT_FOR))),
                    )
                }
        }

    private suspend fun compound(text: String, context: RecognitionContext): CompoundInterpretation? =
        reading { recognizer.recognizeCompound(text, context) }?.let(::fromAnyone)?.let(::withWhom)
            ?.let(::puttingBack)
            ?.let { telling(it, context.now) }
            // "כשאני הולך לישון" is every night.
            ?.let { if (it.trigger?.toolId == SLEEP) it.copy(repeat = Repeat.ALWAYS) else it }
            ?.let(::asShabbatStarts)

    /**
     * All of Shabbat is a time for what goes back after it, and what does not is done as it starts: "בשבת תכבו את
     * הוויפי". Null for a reminder "כל שבת", which wants an hour.
     */
    private fun asShabbatStarts(compound: CompoundInterpretation): CompoundInterpretation? {
        val trigger = compound.trigger?.takeIf { it.toolId == ALL_SHABBAT } ?: return compound
        if (compound.steps.any { invoker.restorable(it.toolId) }) return compound
        if (registry.tool(ZMANIM) == null || compound.steps.any { it.toolId.startsWith(REMINDERS) }) return null
        val starts = mapOf("event" to SlotValue.Enum("candle_lighting", ""))
        return compound.copy(trigger = trigger.copy(toolId = ZMANIM, params = starts))
    }

    /**
     * [compound] with what a step tells that only says "תודיע לי": what its trigger waited for ("הסוללה יורדת ל-20%"), in
     * a notification. What came in one already, a message, is read aloud. "תודיע לי אם אני מתחבר לוויפי" waits for it, as
     * "כש" does; "תגיד לי אם אני מחובר" asks, and is answered at once ([answerWhether]). An hour tells nothing, and the
     * step lacks its text.
     */
    private suspend fun telling(compound: CompoundInterpretation, now: LocalDateTime): CompoundInterpretation {
        fun tells(step: Interpretation) = step.toolId in TELLS || (step.toolId == NOTIFY && NOTIFY_TEXT in step.missing)
        if (compound.steps.none(::tells)) return compound
        val waits =
            compound.takeIf { it.kind != CompoundKind.IMMEDIATE || compound.steps.any { s -> s.toolId == TELL } }
                ?: whileSo(compound.copy(kind = CompoundKind.AUTOMATION, repeat = Repeat.ALWAYS))
                ?: compound
        val trigger = waits.trigger ?: whileSo(waits)?.trigger
        if (trigger == null && compound.steps.any { it.toolId == TELL }) return compound
        val aloud = trigger?.toolId == MESSAGE && registry.tool(ALOUD) != null
        val what = trigger?.takeIf { it.toolId !in HOURS }?.let { read ->
            val told = dryRun(PlanCall(read.toolId, PlanBuilder.args(read)), now)
            (told.data["text"]?.let { Values.text(it) }?.ifBlank { null } ?: texts.toolName(read.toolId))
                .removePrefix(WHEN)
        }
        return waits.copy(
            steps = waits.steps.map { step ->
                when {
                    !tells(step) -> step

                    aloud -> step.copy(toolId = ALOUD, params = emptyMap(), missing = emptyList())

                    what == null -> step.copy(toolId = NOTIFY, missing = listOf(NOTIFY_TEXT))

                    else -> step.copy(
                        toolId = NOTIFY,
                        params = mapOf(NOTIFY_TEXT to SlotValue.Text(what, what)),
                        missing = emptyList(),
                    )
                }
            },
        )
    }

    /**
     * The answer to "תגיד לי אם הטלפון מחובר לוויפי": "כן, הטלפון מחובר לוויפי." or "לא.". Null when [compound] does
     * something else too, or asks about several things.
     */
    private suspend fun answerWhether(compound: CompoundInterpretation, now: LocalDateTime): Response? {
        if (compound.kind != CompoundKind.IMMEDIATE || compound.steps.any { it.toolId != TELL }) return null
        val asked = compound.conditions.singleOrNull()?.takeIf { it.missing.isEmpty() } ?: return null
        if (lockedOut() != null && isPrivate(asked.toolId)) return lockedOut()
        val call = PlanCall(asked.toolId, PlanBuilder.args(asked))
        val scope = Scope.of(emptyMap(), now, options.fields)
        val args = call.args.mapValues { (_, value) -> invoker.renderArg(value, scope) }
        val outcome = invoker.invoke(call.call, args, BuiltinContext(now, options.dryRun, options.fields.zone))
        if (!outcome.ok) return Response.Failed(outcome.say?.ifBlank { null } ?: Texts.CONDITION_FAILED, outcome.error)
        val text = outcome.data["text"]?.let { Values.text(it) }?.ifBlank { null }?.removePrefix(WHEN)
        val holds = (outcome.data["value"] as? Boolean)?.let { it != asked.negated }
            ?: return Response.Done("$text?")
        return Response.Done(Texts.whether(holds, text.takeIf { !asked.negated }))
    }

    /**
     * [compound] with a trigger that names nobody in particular ("כשמישהו מתקשר") as one that names nobody: it waits for
     * whoever calls, and not for a contact of that name.
     */
    private fun fromAnyone(compound: CompoundInterpretation): CompoundInterpretation {
        val trigger = compound.trigger ?: return compound
        val specs = params(trigger.toolId)
        val anyone = trigger.params.filter { (name, value) ->
            value is SlotValue.Entity && value.type == SlotType.CONTACT && specs[name]?.required == false &&
                DialogWords.isAnyone(value.query)
        }
        return compound.copy(trigger = trigger.copy(params = trigger.params - anyone.keys))
    }

    /**
     * [compound] with what its own steps changed put back, in place of "ביטול" of what came before the request: "תשתיק את
     * הטלפון ואחרי שעה תחזיר למה שהיה". What ends by itself is back then: "תשתיק את הטלפון לשעה ותחזיר" is only that.
     */
    private fun puttingBack(said: CompoundInterpretation): CompoundInterpretation {
        val (undo, others) = said.steps.partition { it.toolId == UNDO }
        val isOver = others.isNotEmpty() && others.all { step -> mayCall(step.toolId) { it == HOLD } } &&
            said.steps.first().toolId != UNDO && (undo.isNotEmpty() || said.putBack)
        val compound = if (isOver) said.copy(steps = others, putBack = false) else said
        val change = compound.steps.indexOfFirst { invoker.restorable(it.toolId) }
        if (change < 0 || compound.steps.drop(change + 1).none { it.toolId == UNDO }) return compound
        return compound.copy(
            steps = compound.steps.mapIndexed { i, step ->
                if (i > change && step.toolId == UNDO) step.copy(toolId = RESTORE) else step
            },
        )
    }

    /**
     * [compound] with the person of its trigger or its condition in place of a word that points at them: "לה" of "כשאמא
     * מתקשרת תשלח לה הודעה" is "אמא", and so is whoever a step lacks. Of a trigger that names nobody ("כשמגיעה הודעה תענה
     * לו") it is whoever the event is from, when the trigger could name one; otherwise the step lacks a person.
     */
    private fun withWhom(compound: CompoundInterpretation): CompoundInterpretation {
        if (compound.kind != CompoundKind.AUTOMATION && compound.steps.any { it.toolId == WAKE }) {
            // Now nobody is woken: which hour is asked, as "תעירו אותי" by itself asks it.
            val asked = compound.steps.map {
                if (it.toolId ==
                    WAKE
                ) {
                    it.copy(toolId = WAKE_AT, missing = listOf("time"))
                } else {
                    it
                }
            }
            return withWhom(compound.copy(steps = asked))
        }
        if (compound.kind == CompoundKind.AUTOMATION && compound.steps.any { it.toolId == REPLY_LATEST }) {
            // Nobody is there to be asked whose message is meant: "תענה לו" and "תענה" are to whom the event is from.
            val someone = FROM to SlotValue.Text("לו", "לו")
            val named = compound.steps.map {
                if (it.toolId == REPLY_LATEST) it.copy(toolId = REPLY, params = it.params + someone) else it
            }
            return withWhom(compound.copy(steps = named))
        }
        val parts = listOfNotNull(compound.trigger) + compound.conditions
        if (parts.isEmpty()) return compound
        val person = parts.firstNotNullOfOrNull { part ->
            part.params.values.firstOrNull { it is SlotValue.Entity && it.type == SlotType.CONTACT }
        } as SlotValue.Entity?
        val someone = compound.trigger?.let { params(it.toolId)[FROM]?.type?.slotType } == SlotType.CONTACT
        return compound.copy(
            steps = compound.steps.map { step ->
                val types = params(step.toolId).mapValues { it.value.type.slotType }
                val lacked = step.missing.filter { types[it] == SlotType.CONTACT }
                if (person == null && !someone) return@map withoutPronouns(step)
                val whom = person ?: SlotValue.Entity(SlotType.CONTACT, "לו")
                val pointed = step.params.filterValues { person != null && isSomeone(it) }.mapValues { (_, value) ->
                    if (value is SlotValue.Entity) whom else SlotValue.Text(whom.query, whom.raw)
                }
                step.copy(
                    params = step.params + pointed + lacked.associateWith { whom },
                    missing = step.missing - lacked.toSet(),
                )
            },
        )
    }

    /** Whether [value] is all a word that points at a person: "אליו", "לה". */
    private fun isSomeone(value: SlotValue): Boolean = when (value) {
        is SlotValue.Entity -> value.type == SlotType.CONTACT && DialogWords.isPerson(value.query)
        is SlotValue.Text -> DialogWords.isPerson(value.value)
        else -> false
    }

    /** Reads a request in [EngineOptions.reading]; null when the recognizer failed, or went too deep for its thread. */
    private suspend fun <T> reading(read: () -> T): T? = try {
        withContext(options.reading) { read() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: StackOverflowError) {
        null
    }

    /**
     * A reading that left out part of the request ([Interpretation.unparsed]): it is not run as it is. The answer says
     * what was understood and what was not, and "כן" runs it without that part.
     */
    private suspend fun partly(top: Interpretation, utterance: String, now: LocalDateTime): Response {
        remember(top, now)
        val locked = lockedOut()
        if (locked != null && isPrivate(top.toolId)) return locked
        aboutPrivate = locked == null && isPrivate(top.toolId)
        val summary = texts.interpretation(top, now)
        val token = remember(Action.Proceed(top, utterance), now)
        return Response.NeedsConfirmation(Texts.partly(summary, top.unparsed), texts.card(top.toolId, summary), token)
    }

    /** Asks which of [readings] was meant: the only one is confirmed, and several are a choice. */
    private suspend fun offer(readings: List<Interpretation>, utterance: String, now: LocalDateTime): Response {
        val candidates = readings.map(::asksWhich)
        candidates.firstOrNull()?.let { remember(it, now) }
        if (candidates.isEmpty()) return Response.NotUnderstood(Texts.NOT_UNDERSTOOD)
        val locked = lockedOut()
        // Whichever was meant is private: the phone is unlocked before it is asked.
        if (locked != null && candidates.all { isPrivate(it.toolId) }) return locked
        pickedBefore(candidates, utterance, now)?.let { return proceed(it, utterance, now, confirmed = false) }
        // What was asked over the lock screen may be asked there again.
        aboutPrivate = locked == null && candidates.any { isPrivate(it.toolId) }
        if (candidates.size == 1) {
            val single = candidates.single()
            val summary = texts.interpretation(single, now)
            val token = remember(Action.Proceed(single, utterance, asked = true), now)
            return Response.NeedsConfirmation(Texts.didYouMean(summary), texts.card(single.toolId, summary), token)
        }
        val labels = candidates.map { texts.interpretation(it, now) }
        choice = Choice(candidates, labels, utterance, now)
        return Response.DidYouMean(candidates.mapIndexed { i, c -> Suggestion(labels[i], c.toolId, utterance) })
    }

    /** Asks for a missing value, confirms, or runs [interpretation]. */
    private suspend fun proceed(
        read: Interpretation,
        utterance: String,
        now: LocalDateTime,
        confirmed: Boolean,
    ): Response {
        val tool = registry.tool(read.toolId)?.tool
            ?: return Response.Failed(Texts.FAILED, "unknown tool '${read.toolId}'")
        remember(read, now)
        // Before anything else: a request that is held back changes nothing, and whoever answered its questions would hear
        // only then that the phone is locked.
        heldBack(listOf(tool.id))?.let { return it }
        if (tool.id == UNDO) return undoByWords(now)
        val interpretation = withKeptAnswers(read, tool)
        remember(interpretation, now)
        val absent = tool.params.filter { (name, spec) ->
            spec.required && spec.default == null && interpretation.params[name] == null
        }.keys
        val missing = (interpretation.missing.filter { interpretation.params[it] == null } + absent).distinct()
            .firstOrNull { it in tool.params }
        if (missing != null) {
            onlyChoice(tool, missing)?.let { id ->
                val filled = interpretation.params + (missing to SlotValue.Enum(id, id))
                val rest = interpretation.missing - missing
                return proceed(interpretation.copy(params = filled, missing = rest), utterance, now, confirmed)
            }
            question = Question(interpretation, utterance, missing, confirmed = false, now)
            return ask(tool, missing, retry = false)
        }
        val plan = PlanBuilder.single(interpretation, utterance)
        options.listener?.onPlan(plan)
        val label = texts.named(interpretation, now)
        if (!confirmed && tool.effectiveConfirm == ConfirmPolicy.ALWAYS) {
            // "מחר" says which event only once it is found, and what is not there is not asked about.
            val found = if (tool.id in FOUND_FIRST) {
                dryRun(PlanCall(tool.id, PlanBuilder.args(interpretation)), now)
            } else {
                null
            }
            if (found?.ok == false) return Response.Failed(found.say?.ifBlank { null } ?: Texts.FAILED, found.error)
            val summary = found?.let { texts.found(tool.id, it.data) } ?: texts.interpretation(interpretation, now)
            val token = remember(Action.Run(plan, label), now)
            val card = texts.card(tool.id, summary).copy(data = texts.values(interpretation, now))
            return Response.NeedsConfirmation(Texts.confirm(summary), card, token)
        }
        val kept = interpretation.params.keys - read.params.keys
        var asks: String? = null
        val response = execute(plan, now, label, kept, mayAsk = true) { report ->
            asks = report.steps.firstNotNullOfOrNull { it.asks }?.takeIf { it in tool.params }
        }
        // The phone did not tell what was meant ("תנגן את ירושלים של זהב", and no song or artist of that name in the
        // player): the question of that param, whose answer can be kept as well.
        asks?.let { param ->
            question = Question(interpretation, utterance, param, confirmed, now)
            return ask(tool, param, retry = false)
        }
        if (tool.kind == ToolKind.ACTION) lastAction = LastRun(read, utterance, now, lastUndo)
        lastRun = (response as? Response.Done)?.let {
            LastRun(interpretation, utterance, now, lastUndo, it.followUps)
        }
        return response
    }

    /** A question with a closed list of answers, the only kind whose answer is kept ("תמיד בפרדס"). */
    private fun isChoice(spec: ParamSpec) =
        spec.required && spec.default == null && spec.type == ParamType.ENUM && spec.ask != null

    /** An hour or a length of time that a trigger lacks, and has a question for: "כשאני הולך לישון", "לפני שבת". */
    private fun isAsked(spec: ParamSpec) = spec.ask != null && !spec.type.slotType.takesAnyWords

    /** Whether all that [compound] lacks is a value of its trigger, which is asked before it is saved. */
    private fun asksOfTrigger(compound: CompoundInterpretation): Boolean {
        val trigger = compound.trigger ?: return false
        val params = registry.tool(trigger.toolId)?.tool?.params ?: return false
        return trigger.missing.isNotEmpty() && trigger.missing.all { name -> params[name]?.let(::isAsked) == true } &&
            complete(compound.copy(trigger = trigger.copy(missing = emptyList())))
    }

    /** The list [spec] asks from, in the pack of [tool]: tools that ask from the same list share the kept answer. */
    private fun choiceKey(tool: Tool, spec: ParamSpec) = "${registry.tool(tool.id)?.pack?.id ?: tool.id}/${spec.list}"

    /**
     * A param a kept answer fills when the request does not say it: a [isChoice] question, or an enum from a list that
     * has a default or is optional, as the app a pack opens (U28, "ברירות מחדל"). There the kept answer wins over the
     * default, and [ChoiceStore.ASK] asks the param's question instead.
     */
    private fun isKeepable(spec: ParamSpec) =
        spec.type == ParamType.ENUM && spec.list != null && (isChoice(spec) || !spec.required || spec.default != null)

    /** [read] with the answers the user keeps, in place of the questions it would lead to, or the defaults. */
    private suspend fun withKeptAnswers(read: Interpretation, tool: Tool): Interpretation {
        val kept = LinkedHashMap<String, SlotValue>()
        val asked = mutableListOf<String>()
        for ((name, spec) in tool.params) {
            if (read.params[name] != null || !isKeepable(spec)) continue
            val key = choiceKey(tool, spec)
            val id = options.choices.get(key)
            if (id == ChoiceStore.ASK && spec.ask != null) {
                if (!isChoice(spec)) asked += name
                continue
            }
            // The app may be gone since, or a pack update may have dropped the answer: then it is as if none was kept.
            if (id != null && availability.takes(tool.id, name, id)) {
                kept[name] = SlotValue.Enum(id, id)
                lastKept = key
                continue
            }
            // The default is an app that is not installed: the first that is.
            if (spec.default == null) continue
            availability.default(tool.id, name)
                ?.takeIf { it != Values.fromJson(spec.default) }
                ?.let { kept[name] = SlotValue.Enum(it, it) }
        }
        if (kept.isEmpty() && asked.isEmpty()) return read
        return read.copy(params = read.params + kept, missing = read.missing.filter { it !in kept } + asked)
    }

    /** Keeps [id] as the answer to the question of [spec], and returns how to say so ("מעכשיו תמיד בפרדס."). */
    private suspend fun keep(tool: Tool, spec: ParamSpec, id: String): String {
        val key = choiceKey(tool, spec)
        options.choices.set(key, id)
        lastKept = key
        return Texts.kept(listEntries(tool, spec).firstOrNull { it.id == id }?.synonyms?.firstOrNull() ?: id)
    }

    /**
     * "תמיד בספריא" after an action keeps that answer to its question from the next time on, and "תשאלו אותי בכל פעם"
     * forgets the kept one, also when nothing is open; null for any other text.
     */
    private suspend fun keepOrForget(text: String, now: LocalDateTime): Response? {
        val tool = lastRun?.let { registry.tool(it.interpretation.toolId)?.tool }
        val spec = tool?.params?.values?.firstOrNull { isKeepable(it) && it.ask != null }
        if (DialogWords.asksEachTime(text)) {
            val key = (if (tool != null && spec != null) choiceKey(tool, spec) else lastKept) ?: return null
            // A question that is asked anyway forgets the answer; one with a default asks from now on.
            options.choices.set(key, if (spec != null && !isChoice(spec)) ChoiceStore.ASK else null)
            return Response.Done(Texts.ASKING_EACH_TIME)
        }
        if (tool == null || spec == null) return null
        val always = DialogWords.always(text) ?: return null
        val picked = parseAnswer(always, spec, listEntries(tool, spec), now) as? SlotValue.Enum ?: return null
        return Response.Done(keep(tool, spec, picked.id))
    }

    /**
     * "שוב פעם" after an action does it once more, rather than say its answer again, and "עוד קצת", "יותר" and "פחות"
     * after the volume or the brightness move it another step. An action that always asks first asks again, and so does
     * a call when a request that was not understood came between ([askOnceMore]). Null for any other text, and after
     * anything that is not an action: there "שוב פעם" is `assistant.repeat`.
     */
    private suspend fun again(text: String, now: LocalDateTime): Response? {
        val last = lastAction?.takeUnless { it.at.plus(options.confirmationTimeout).isBefore(now) } ?: return null
        val tool = registry.tool(last.interpretation.toolId)?.tool ?: return null
        if (DialogWords.isAgain(text)) {
            return if (heardLastAction || !asksWhenUnsure(tool)) {
                proceed(last.interpretation, last.utterance, now, confirmed = false)
            } else {
                askOnceMore(last, now)
            }
        }
        val step = DialogWords.step(text) ?: return null
        // "עוצמה 50" is another tool of the pack than the one that moves it, by convention "<what>.adjust".
        val moves = listOfNotNull(tool, registry.tool(tool.id.substringBeforeLast('.') + ADJUST)?.tool)
        val (mover, name) = moves.firstNotNullOfOrNull { t ->
            t.params.entries.firstOrNull { (_, spec) -> moves(listEntries(t, spec)) }?.let { t to it.key }
        } ?: return null
        val before = (last.interpretation.params[name] as? SlotValue.Enum)?.id
        val direction = when (step) {
            DialogWords.Step.MORE -> if (before == DOWN) DOWN else UP
            DialogWords.Step.LESS -> DOWN
            DialogWords.Step.TOO_MUCH -> if (before == DOWN) UP else DOWN
        }
        val moved = Interpretation(mover.id, mapOf(name to SlotValue.Enum(direction, text)), score = 1.0)
        return proceed(moved, text, now, confirmed = false)
    }

    /** Whether [tool] is asked about when it may not have been meant: `confirm: ambiguous`, or it calls somebody. */
    private fun asksWhenUnsure(tool: Tool): Boolean = when (tool.effectiveConfirm) {
        ConfirmPolicy.AMBIGUOUS -> true

        // [proceed] asks about it anyway.
        ConfirmPolicy.ALWAYS -> false

        ConfirmPolicy.NEVER -> mayCall(tool.id) { it in REACH_SOMEBODY }
    }

    /**
     * Asks before [last] is done once more: "שוב פעם" after "לא הבנתי" may be about what was not understood, and not
     * about the call before it.
     */
    private suspend fun askOnceMore(last: LastRun, now: LocalDateTime): Response {
        val read = last.interpretation
        remember(read, now)
        heldBack(listOf(read.toolId))?.let { return it }
        val summary = texts.interpretation(read, now)
        val token = remember(Action.Proceed(read, last.utterance), now)
        return Response.NeedsConfirmation(Texts.confirm(summary), texts.card(read.toolId, summary), token)
    }

    /** Whether a list says which way to move something: it has "up" and "down" among its ids. */
    private fun moves(list: List<ListEntry>): Boolean = list.any { it.id == UP } && list.any { it.id == DOWN }

    /** A correction or a continuation of the last single action; null when [text] is neither, or nothing is open. */
    private suspend fun followUp(request: Request, text: String, now: LocalDateTime): Response? {
        keepOrForget(text, now)?.let { return it }
        val last = lastRun ?: return null
        val tool = registry.tool(last.interpretation.toolId)?.tool ?: return null
        if (Words.isNo(text) || Words.isYes(text)) return null
        DialogWords.correction(text)?.let { rest -> return correct(request, last, tool, rest, now) }
        if (DialogWords.asksWhen(text)) return whenIsIt(last, text, now)
        // "עוד קצת" after turning the volume up, or after the next song: a step that goes on from where it stopped.
        val isStep = last.interpretation.params.values.any { it is SlotValue.Enum && it.id in STEPS }
        if (isStep &&
            DialogWords.asksMore(text)
        ) {
            return proceed(last.interpretation, last.utterance, now, confirmed = false)
        }
        pointingBack(request, last, tool, text, now)?.let { return it }
        val continued = DialogWords.continuation(text)
        return continued?.let { carryOn(last, tool, it, now) }
            ?: askAbout(last, tool, DialogWords.about(text) ?: text, marked = DialogWords.about(text) != null, now)
    }

    /**
     * "ומחר?" after "מה יש לי היום ביומן", "ובתחנה 1234?" after a line at a stop: the last request again, with another
     * value. Without a mark of its own ([marked]) only a question is asked again, and only by a value that is no
     * request: "מחר?". Null when [text] is no value of the last tool.
     */
    private suspend fun askAbout(
        last: LastRun,
        tool: Tool,
        text: String,
        marked: Boolean,
        now: LocalDateTime,
    ): Response? {
        if ((!marked && tool.kind != ToolKind.QUERY) || isVerb(text.substringBefore(' '), order = true)) return null
        val known = last.interpretation.params
        val fresh = recognize(text, recognition(now, tool.id)).firstOrNull()
        // "וקו 74?" after a line at a stop reads as another tool of the pack, one that has less to say.
        val part = fresh?.takeIf { marked && it.toolId != tool.id && it.score >= config.executeThreshold }?.params
            ?.takeIf { it.isNotEmpty() && it.size < known.size && isPartOf(fresh.toolId, it.keys, tool, known.keys) }
        // "ולתל אביב?" is where the last trip goes now, and not the way there by itself.
        val another =
            fresh?.isAddress == true && known.any { (name, _) -> tool.params[name]?.type?.slotType == SlotType.PLACE }
        val sure = fresh != null && fresh.score >= config.executeThreshold && fresh.missing.isEmpty() && !another
        val change = part ?: typedValue(tool, text, known, now)?.takeIf { marked || !sure }?.let { mapOf(it) }
            ?: namedValue(tool, text, known, now)?.takeIf { (marked && !sure) || another }?.let { mapOf(it) }
            ?: return if (marked && !sure) askWhole(last, tool, text, now) else null
        question = null
        choice = null
        val next = last.interpretation.copy(params = known + change, missing = emptyList())
        return proceed(next, "${last.utterance} $text", now, confirmed = false)
    }

    /**
     * "ומחר?" after "מה התאריך העברי", whose tool has no day: the two together are a question to another tool of the pack.
     */
    private suspend fun askWhole(last: LastRun, tool: Tool, text: String, now: LocalDateTime): Response? {
        if (tool.kind != ToolKind.QUERY) return null
        val whole = "${last.utterance.trimEnd('.', '!', '?')} $text"
        val read = recognize(whole, recognition(now, tool.id)).firstOrNull() ?: return null
        val pack = registry.tool(tool.id)?.pack?.id
        val isSure = read.score >= config.executeThreshold && read.missing.isEmpty() && read.unparsed.isEmpty() &&
            read.leftOut.isEmpty() && registry.tool(read.toolId)?.pack?.id == pack
        if (!isSure || read.params == last.interpretation.params) return null
        question = null
        choice = null
        return proceed(read, whole, now, confirmed = false)
    }

    /** Whether [said], the params that [toolId] read, are all params of [tool], of its pack, that have a value in [known]. */
    private fun isPartOf(toolId: String, said: Set<String>, tool: Tool, known: Set<String>): Boolean {
        val pack = registry.tool(tool.id)?.pack?.id ?: return false
        val other = registry.tool(toolId)?.takeIf { it.pack?.id == pack }?.tool ?: return false
        return said.all { it in known && other.params[it]?.type == tool.params[it]?.type }
    }

    /** The param of [tool] that [text] is a value for, whole: a day, an hour, a number or an item of a list. */
    private fun typedValue(
        tool: Tool,
        text: String,
        known: Map<String, SlotValue>,
        now: LocalDateTime,
    ): Pair<String, SlotValue>? = tool.params.entries
        .filter { (_, spec) -> !spec.type.slotType.takesAnyWords }
        // What was said is what is said otherwise now.
        .sortedByDescending { (name, _) -> name in known }
        .firstNotNullOfOrNull { (name, spec) ->
            val value = corrected(tool, spec, text, known[name], now)
                ?: DialogWords.leadingPrefix(text)?.let {
                    corrected(tool, spec, DialogWords.withoutPrefix(text), known[name], now)
                }
            value?.takeIf { it != known[name] }?.let { name to it }
        }

    /**
     * The one name or text that the last request had, said again with the letter it had: "ולרונית?" after "מה המספר של
     * דני". Three words at most; more of them say something else.
     */
    private suspend fun namedValue(
        tool: Tool,
        text: String,
        known: Map<String, SlotValue>,
        now: LocalDateTime,
    ): Pair<String, SlotValue>? {
        val words = text.split(' ')
        // "ומחיפה לתל אביב" says where from too.
        val fromTo = words.size > 1 && words[0].startsWith("מ") && words.drop(1).any { it.startsWith("ל") }
        if (words.size > MAX_NAME_WORDS || fromTo) return null
        val (name, spec) = tool.params.entries.singleOrNull { (name, spec) ->
            spec.type.slotType.takesAnyWords && name in known
        }?.toPair() ?: return null
        // "ומאשקלון?" says where from, and "ומודיעין?" is a town.
        val fresh = if (spec.type.slotType == SlotType.PLACE &&
            text.startsWith("מ")
        ) {
            recognize(text, recognition(now))
        } else {
            null
        }
        if (fresh != null && fresh.none { it.isAddress }) return null
        val prefix = DialogWords.leadingPrefix(text)?.takeIf { DialogWords.gluedCount(tool, name, it) > 0 }
        val said = if (prefix == null) text.removePrefix("של ") else DialogWords.withoutPrefix(text)
        return parseAnswer(said, spec, listEntries(tool, spec), now)?.let { name to it }
    }

    /**
     * "מתי זה?" is about what was just answered: the date of the holiday it was about, when the tool that tells dates can
     * be asked about it, and otherwise the last answer again.
     */
    private suspend fun whenIsIt(last: LastRun, text: String, now: LocalDateTime): Response? {
        val known = last.interpretation.params
        val fresh = recognize(text, recognition(now)).firstOrNull { it.score >= config.suggestThreshold }
        val params = fresh?.let { registry.tool(it.toolId)?.tool?.params }.orEmpty()
        val mine = registry.tool(last.interpretation.toolId)?.tool?.params.orEmpty()
        val about = params.filter { (name, spec) ->
            name in known && spec.list != null && spec.list == mine[name]?.list
        }.keys
        if (fresh != null && about.isNotEmpty()) {
            return proceed(fresh.copy(params = known.filterKeys { it in about }), text, now, confirmed = false)
        }
        val said = lastSaid?.takeIf { it.any(Char::isDigit) } ?: return null
        if (lastSaidPrivate) lockedOut()?.let { return it }
        aboutPrivate = lastSaidPrivate
        return Response.Done(said)
    }

    /**
     * "תתקשרו אליהם", "תשלחו לה הודעה שאני בדרך", "תנווטו לשם": the person or the place of the last request, or what was
     * offered to do next with the same verb. Null when nothing before says who or where.
     */
    private suspend fun pointingBack(
        request: Request,
        last: LastRun,
        tool: Tool,
        text: String,
        now: LocalDateTime,
    ): Response? {
        fun named(type: SlotType) = last.interpretation.params.entries
            .singleOrNull { (name, value) -> tool.params[name]?.type?.slotType == type && value is SlotValue.Entity }
            ?.let { (it.value as SlotValue.Entity).query }
        // "כמה זמן לשם?"
        DialogWords.beforeThere(text)?.let { asked ->
            val whole = named(SlotType.PLACE)?.let { "$asked ל$it" } ?: return null
            return understand(request.copy(text = whole, alternatives = emptyList()), whole, now)
        }
        val (first, pronoun, rest) = DialogWords.pointsBack(text) ?: return null
        val verb = first.removePrefix("ו").takeIf { isVerb(it) } ?: first
        val person = if (DialogWords.isPerson(pronoun)) named(SlotType.CONTACT) else null
        val whole = person?.let { "$verb ל$it $rest".trim() }
            ?: last.next.firstOrNull { !it.prefill && rest.isEmpty() && isSameVerb(verb, it.text.substringBefore(' ')) }
                ?.text
            ?: named(SlotType.PLACE)?.takeIf { DialogWords.isPlace(pronoun) }?.let { "$verb ל$it $rest".trim() }
            ?: sameThing(last, verb, pronoun, rest, now)
            ?: return null
        return understand(request.copy(text = whole, alternatives = emptyList()), whole, now)
    }

    /** [read] without a person or a place that only points at one that nobody named: "תתקשרו אליו" asks whom to call. */
    private fun withoutPronouns(read: Interpretation): Interpretation {
        val params = params(read.toolId)
        val unnamed = read.params.filter { (name, value) ->
            val said = (value as? SlotValue.Entity)?.query ?: return@filter false
            when (params[name]?.type?.slotType) {
                SlotType.CONTACT -> DialogWords.isPerson(said)
                SlotType.PLACE -> DialogWords.isPlace(said)
                else -> false
            }
        }.keys
        if (unnamed.isEmpty()) return read
        return read.copy(
            params = read.params - unnamed,
            missing =
            read.missing + unnamed.filter { params[it]?.required == true },
        )
    }

    /**
     * "תכבו אותו" after "תדליקו את הפנס" is "תכבו את הפנס", when a tool of the same pack is sure of it. Or one of
     * another pack that takes who or what was asked about: "תשלחו אותו לרונית" after "מה המספר של אמא".
     */
    private suspend fun sameThing(
        last: LastRun,
        verb: String,
        pronoun: String,
        rest: String,
        now: LocalDateTime,
    ): String? {
        if (!DialogWords.isThing(pronoun)) return null
        val whole = "$verb ${last.utterance.substringAfter(' ', "")} $rest".trim()
        val read = recognize(whole, recognition(now)).firstOrNull() ?: return null
        val pack = registry.tool(last.interpretation.toolId)?.pack?.id
        fun entities(of: Interpretation) = of.params.values.mapNotNull { (it as? SlotValue.Entity)?.query }
        val about = entities(last.interpretation)
        return whole.takeIf {
            read.score >= config.executeThreshold && read.missing.isEmpty() &&
                (
                    registry.tool(read.toolId)?.pack?.id == pack ||
                        (about.isNotEmpty() && entities(read).containsAll(about))
                    )
        }
    }

    /** Whether [word] is a verb of requests; an [order] is "תמחקו", and not "למחוק", which may be something to do. */
    private fun isVerb(word: String, order: Boolean = false): Boolean =
        registry.globalLexicon.verbs.values.any { word in it.fut || word in it.imp || (!order && word in it.inf) }

    private fun isSameVerb(one: String, other: String): Boolean =
        registry.globalLexicon.verbs.values.any { one in it.all && other in it.all }

    /**
     * The value that the last question asked for, said after it closed: "מחר בעשר בבוקר", three minutes after "מתי
     * להזכיר?". Only when [text] is nothing but a day, an hour, a number or an item of a list, and no request.
     */
    private suspend fun lateAnswer(text: String, now: LocalDateTime): Response? {
        val asked = late?.takeUnless { hasPending() } ?: return null
        val tool = registry.tool(asked.interpretation.toolId)?.tool ?: return null
        val spec = tool.params[asked.param]?.takeUnless { it.type.slotType.takesAnyWords } ?: return null
        parseAnswer(text, spec, listEntries(tool, spec), now) ?: return null
        val fresh = recognize(text, recognition(now)).firstOrNull()
        if (fresh != null && fresh.toolId != tool.id && fresh.score >= config.executeThreshold &&
            fresh.missing.isEmpty()
        ) {
            return null
        }
        late = null
        return answer(asked.copy(at = now), text, now)
    }

    /**
     * "לא, בתשע": the first param of the last tool that [rest] is a new value for, typed params before free text.
     * The last action is undone and run again with that value. A whole new request after "לא" is handled as one.
     */
    private suspend fun correct(
        request: Request,
        last: LastRun,
        tool: Tool,
        rest: String,
        now: LocalDateTime,
    ): Response {
        val context = recognition(now, tool.id)
        val fresh = recognize(rest, context).firstOrNull()
        if (fresh != null && fresh.score >= config.executeThreshold) {
            if (fresh.toolId != tool.id) return understand(request.copy(text = rest), rest, now)
            return redo(last, tool, fresh.copy(params = last.interpretation.params + fresh.params), now)
        }
        val known = last.interpretation.params
        // "לא, מ-300" corrects the param the templates glue מ to ("(מ|מתוך ){of}"): those params go first, the one
        // most templates glue it to before the others.
        val prefix = DialogWords.leadingPrefix(rest)
        val glued = tool.params.keys.associateWith { name ->
            prefix?.let { DialogWords.gluedCount(tool, name, it) } ?: 0
        }
        val typed = tool.params.entries.filter { (_, spec) -> !spec.type.slotType.takesAnyWords }
            .sortedByDescending { (name, _) -> glued.getValue(name) }
        // A param of names that the phone knows takes no other words.
        val free = tool.params.entries.filter { (_, spec) -> spec.type.slotType.takesAnyWords && !spec.knownOnly }
        val change = typed.firstNotNullOfOrNull { (name, spec) ->
            val value =
                (
                    if (glued.getValue(name) >
                        0
                    ) {
                        corrected(tool, spec, DialogWords.withoutPrefix(rest), known[name], now)
                    } else {
                        null
                    }
                    )
                    ?: corrected(tool, spec, rest, known[name], now)
            value?.takeIf { it != known[name] }?.let { name to it }
        } ?: free.singleOrNull()?.let { (name, spec) ->
            parseAnswer(rest, spec, listEntries(tool, spec), now)?.let { name to it }
        } ?: return Response.NotUnderstood(Texts.CORRECTION_UNCLEAR)
        return redo(last, tool, last.interpretation.copy(params = known + change, missing = emptyList()), now)
    }

    /**
     * [rest] as a new value for [spec]. A time alone keeps the day of the date and time it corrects ("לא, בתשע"), and
     * a day alone keeps its time ("בעצם ביום ראשון"). A number may be said as a percent ("לא, 20 אחוז").
     */
    private fun corrected(tool: Tool, spec: ParamSpec, rest: String, old: SlotValue?, now: LocalDateTime): SlotValue? {
        val list = listEntries(tool, spec)
        fun parse(type: ParamType) = parseAnswer(rest, spec.copy(type = type), list, now)
        if (old is SlotValue.DateTime) {
            val time = parse(ParamType.TIME) as? SlotValue.Time
            val date = if (DialogWords.mentionsDate(rest)) parse(ParamType.DATE) as? SlotValue.Date else null
            when {
                time != null && date == null && !DialogWords.mentionsDate(rest) -> {
                    // A day said without a time has no hour to be near to.
                    val at = if (old.dayOnly) {
                        time.time
                    } else {
                        DialogWords.nearest(time.time, old.dateTime.toLocalTime(), rest)
                    }
                    return old.copy(dateTime = old.dateTime.toLocalDate().atTime(at), raw = rest, dayOnly = false)
                }

                date != null && time == null -> return old.copy(
                    dateTime = date.date.atTime(old.dateTime.toLocalTime()),
                    raw = rest,
                    calendar = (parse(ParamType.DATETIME) as? SlotValue.DateTime)?.calendar,
                )
            }
        }
        // "ולשמונה" after a clock for seven in the morning is in the morning too.
        if (old is SlotValue.Time) {
            (parse(spec.type) as? SlotValue.Time)?.let {
                return it.copy(time = DialogWords.nearest(it.time, old.time, rest), other = null)
            }
        }
        if (spec.type.slotType == SlotType.NUMBER &&
            DialogWords.isPercent(rest)
        ) {
            parse(ParamType.PERCENT)?.let { return it }
        }
        // "לא, לפני השקיעה" of a reminder for tomorrow is tomorrow's sunset.
        val day = (old as? SlotValue.DateTime)?.dateTime?.toLocalDate()?.atStartOfDay()
        return parseAnswer(rest, spec, list, now, from = maxOf(day ?: now, now))
    }

    /**
     * [text] as a value for [spec] ([EngineOptions.answers]); a date and time also by a zman ("עשרים דקות לפני השקיעה"),
     * the next one after [from].
     */
    private fun parseAnswer(
        text: String,
        spec: ParamSpec,
        list: List<ListEntry>,
        now: LocalDateTime,
        from: LocalDateTime = now,
    ): SlotValue? = options.answers.parse(text, spec, list, now)
        ?.let {
            // "הרצל ארבע עשרה" after "לאן לנווט?", as in a request.
            val isAddress = it is SlotValue.Entity && it.type == SlotType.PLACE && spec.known?.key != Known.STOPS
            if (isAddress) (it as SlotValue.Entity).copy(query = HouseNumbers.inDigits(it.query)) else it
        }
        ?: zmanim?.takeIf { spec.type.slotType == SlotType.DATETIME }?.let { ZmanTimes.parse(text, from, it) }
            ?.let { SlotValue.DateTime(it, text) }

    /** Undoes the last action and runs [corrected] in its place; an action that cannot be undone is not run twice. */
    private suspend fun redo(last: LastRun, tool: Tool, corrected: Interpretation, now: LocalDateTime): Response {
        // Before anything is undone: the first action would be gone, and the corrected one not done.
        heldBack(listOf(tool.id))?.let { return it }
        lastRun = null
        val undo = last.undo
        if (undo != null && undoStack.remove(undo)) {
            try {
                undo.undo()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Response.Failed(Texts.UNDO_FAILED, e.message)
            }
        } else if (tool.kind != ToolKind.QUERY) {
            return Response.Failed(Texts.CANNOT_CORRECT, "the last action cannot be undone")
        }
        val response = proceed(corrected, last.utterance, now, confirmed = true)
        return if (response is Response.Done) response.copy(say = Texts.CORRECTED + response.say) else response
    }

    /**
     * "ותוסיף גם לחם" after adding to a list: the same tool again, with the values [text] does not say taken from the
     * last run (the list). "וגם ביצים", with no verb, is a new value for the tool's only free param.
     */
    private suspend fun carryOn(last: LastRun, tool: Tool, text: String, now: LocalDateTime): Response? {
        val context = recognition(now, tool.id)
        val same = recognize(text, context).firstOrNull()?.takeIf {
            it.toolId == tool.id &&
                it.score >= config.suggestThreshold
        }
        val next = if (same != null) {
            val params = last.interpretation.params.filterKeys { it !in same.params } + same.params
            same.copy(params = params, missing = same.missing.filter { it !in params })
        } else {
            val (name, spec) = tool.params.entries.filter { (name, spec) ->
                spec.type.slotType == SlotType.TEXT && !spec.knownOnly &&
                    (spec.required || name in last.interpretation.params)
            }.singleOrNull()?.toPair() ?: return null
            if (isVerb(text.substringBefore(' '), order = true)) return null
            // "ומה השעה?" after adding to a list is a question, and no item.
            val other = recognize(text, context).firstOrNull()
            if (other != null && other.score >= config.executeThreshold &&
                other.specificity?.literalWords != 0
            ) {
                return null
            }
            if (typedValue(tool, text, last.interpretation.params, now) != null) return null
            val value = parseAnswer(text, spec, listEntries(tool, spec), now) ?: return null
            last.interpretation.copy(params = last.interpretation.params + (name to value), missing = emptyList())
        }
        question = null
        choice = null
        return proceed(next, text, now, confirmed = false)
    }

    private fun ask(tool: Tool, param: String, retry: Boolean): Response.NeedsInput {
        val spec = tool.params.getValue(param)
        val asked = spec.ask?.he ?: Texts.question(spec.type.slotType)
        val list = listEntries(tool, spec)
        val here = availability.choices(tool.id, param).ifEmpty { list }
        val suggestions = spec.suggest.mapNotNull { offer(it, spec, list, here) }
            .ifEmpty { here.take(MAX_CHOICES + 2).mapNotNull { it.synonyms.firstOrNull() } }
        return Response.NeedsInput(if (retry) "${Texts.RETRY} $asked" else asked, param, suggestions)
    }

    /**
     * A ready answer of a pack ([ParamSpec.suggest]) as its chip says it: an id of the list by its first name, anything
     * else as it is written. Null for one that names an entry of [list] that cannot be done [here].
     */
    private fun offer(said: String, spec: ParamSpec, list: List<ListEntry>, here: List<ListEntry>): String? {
        val named = list.firstOrNull { it.id == said }
        val entry = named ?: (DialogWords.always(said) ?: said).let { words ->
            (parseAnswer(words, spec, list, LocalDateTime.now(clock)) as? SlotValue.Enum)
                ?.let { picked -> list.firstOrNull { it.id == picked.id } }
        }
        if (entry != null && entry !in here) return null
        return named?.let { it.synonyms.firstOrNull() ?: it.id } ?: said
    }

    /** The one answer that can be given here to a question about an app, when the others are not installed. */
    private fun onlyChoice(tool: Tool, param: String): String? {
        val spec = tool.params.getValue(param)
        if (!isKeepable(spec) || listEntries(tool, spec).size < 2) return null
        return availability.choices(tool.id, param).singleOrNull()?.id
    }

    private fun listEntries(tool: Tool, spec: ParamSpec): List<ListEntry> =
        spec.list?.let { registry.lexiconForTool(tool.id).lists[it] }.orEmpty()

    /**
     * Whether [fresh], the reading of a reply on its own, is the request of [tool] said again in full ("תרשום פתק לקנות
     * חלב" after "מה לרשום?"): confident, with nothing missing, and with words of the request itself, not only a
     * value. Read with the question's request instead, the reply would be taken whole as the value. What the first
     * request said and the reply does not ("בשם עבודה") is kept.
     */
    private fun restates(fresh: Interpretation, tool: Tool): Boolean {
        if (fresh.toolId != tool.id || fresh.missing.isNotEmpty()) return false
        return fresh.score >= config.executeThreshold && (fresh.specificity?.literalWords ?: 0) > 0
    }

    /**
     * Whether the reply [text] answers a question that takes any words, such as whom to call or what to write, although
     * another tool reads it, as [fresh]. A request has words of its own and starts with them, so this is no request: only
     * values ("בראשית כג" is a perek, "זוהר כהן" a book and a place in it), or a name from a list first ("תהילים פרק כ").
     */
    private fun isAnswer(text: String, fresh: Interpretation, asked: ParamSpec): Boolean {
        if (!asked.type.slotType.takesAnyWords) return false
        // What to remind of and what to write down are things to do: "להתקשר לרופא" after "על מה להזכיר?" calls nobody.
        if (asked.type.slotType == SlotType.TEXT && isInfinitive(text)) return true
        // "תתקשרי אליי" after "מה לכתוב?" is said to who reads it: the assistant calls nobody for "me".
        if (asked.type.slotType == SlotType.TEXT && registry.tool(fresh.toolId)?.tool?.kind != ToolKind.QUERY &&
            ParamValues.normalizeText(text).split(' ').any { it.trimEnd('.', '!', '?', ',') in ME }
        ) {
            return true
        }
        val said = text.trim()
        return fresh.specificity?.literalWords == 0 ||
            fresh.params.values.any { it is SlotValue.Enum && it.raw.isNotEmpty() && said.startsWith(it.raw) }
    }

    /** Whether the reply [text] is the hour that [asked] is, said by the sun: "חצי שעה לפני השקיעה", which is also a question. */
    private fun isByTheSun(text: String, asked: ParamSpec, now: LocalDateTime): Boolean =
        (asked.type == ParamType.TIME || asked.type == ParamType.DATETIME) &&
            zmanim?.let { ZmanTimes.parse(text, now, it) } != null

    /** Whether [reading] lacks what to do and also its hour, which [said] tells by the sun. */
    private fun isByTheSun(reading: Interpretation, said: String): Boolean =
        zmanim != null && reading.missing.size > 1 && ZmanTimes.areIn(said)

    /**
     * What repeats on the days of [reading] at an hour that moves with the sun, [zman]: "כל יום שישי לבדוק את השעון" and
     * "עשרים דקות לפני מנחה גדולה" are an automation of every Friday, for no hour of the clock is right for all of them. Null
     * when [zman] says no such hour, or the request, [utterance], is not understood with it.
     */
    private suspend fun withTheSun(
        reading: Interpretation,
        utterance: String,
        zman: String,
        context: RecognitionContext,
    ): CompoundInterpretation? {
        // "חצות" is the one that the prayer of the request says.
        val whole = ZmanTimes.named(zman, around = utterance)
        if (zmanim == null || !ZmanTimes.areIn(whole)) return null
        val days = reading.params.values.filterIsInstance<SlotValue.Weekdays>().singleOrNull()?.raw
            ?.takeIf { it.isNotBlank() } ?: return null
        val said = utterance.replace(zman, "").replaceFirst(days, "$days $whole")
        return recognizeCompound(said, context)?.takeIf {
            it.kind == CompoundKind.AUTOMATION && it.score >= config.executeThreshold && complete(it)
        }
    }

    /**
     * Whether the reply [text], which another tool reads by its values alone ([fresh]), is a value for [asked]: "5 לפסטה"
     * after "לכמה זמן?" is five minutes, and no bus.
     */
    private fun isValue(
        text: String,
        fresh: Interpretation,
        asked: ParamSpec,
        tool: Tool,
        now: LocalDateTime,
    ): Boolean {
        val said = text.trim()
        // A letter glued to a value counts as a word of the sentence, and one word is not yet a request.
        if (asked.type.slotType.takesAnyWords || (fresh.specificity?.literalWords ?: return false) > 1) return false
        if (fresh.params.values.none { it.raw.isNotEmpty() && said.startsWith(it.raw) }) return false
        return parseAnswer(said.substringBefore(' '), asked, listEntries(tool, asked), now) != null
    }

    /**
     * Whether the reply [text] to "לאיזה פתק?" is a whole automation, "כל יום בעשר בלילה תעבירו לשקט", and so a new
     * request. What to write or to remind of may be such words.
     */
    private suspend fun isAutomation(text: String, asked: ParamSpec, context: RecognitionContext): Boolean {
        if (!asked.type.slotType.takesAnyWords || asked.type.slotType == SlotType.TEXT) return false
        return recognizeCompound(text, context)?.let {
            it.kind == CompoundKind.AUTOMATION && it.score >= config.executeThreshold && complete(it)
        } == true
    }

    /** Whether [text] starts with a verb as something to do: "להתקשר לרופא", and not "תתקשר לרופא". */
    private fun isInfinitive(text: String): Boolean {
        val first = ParamValues.normalizeText(text).substringBefore(' ')
        return registry.globalLexicon.verbs.values.any { first in it.inf }
    }

    /**
     * The reply to a pending question; null when the reply is a new, confident request. When what was answered did not
     * work ("לא מצאתי את…"), the question stays open for another answer to it.
     */
    private suspend fun answer(pending: Question, text: String, now: LocalDateTime): Response? {
        val response = answerOnce(pending, text, now)
        val free = registry.tool(pending.interpretation.toolId)?.tool?.params?.get(pending.param)
            ?.type?.slotType?.takesAnyWords == true
        if (response is Response.Failed && free) question = pending.copy(at = now, failed = true)
        return response
    }

    private suspend fun answerOnce(pending: Question, text: String, now: LocalDateTime): Response? {
        val tool = registry.tool(pending.interpretation.toolId)?.tool ?: return null
        val spec = tool.params.getValue(pending.param)
        if (isKeepable(spec)) {
            // One of the answers it asked for is the answer, also when it is a request on its own: "פרדס" opens the
            // app of that name.
            val always = DialogWords.always(text)
            val picked = parseAnswer(always ?: text, spec, listEntries(tool, spec), now) as? SlotValue.Enum
            if (picked != null) return answered(pending, tool, spec, picked, always != null, text, now)
        }
        // "לא" to "למי להתקשר?" is nobody, and not someone of that name. What to write can be "לא".
        if (Words.isNo(text) && spec.type.slotType.takesAnyWords && spec.type.slotType != SlotType.TEXT) {
            question = null
            return Response.Done(Texts.NOT_DONE)
        }
        if (spec.type.slotType == SlotType.TEXT && isOnlyAsking(text)) {
            question = pending.copy(at = now)
            return ask(tool, pending.param, retry = false)
        }
        val context = recognition(now, tool.id)
        val fresh = recognize(text, context).firstOrNull()
        val least = if (pending.failed) config.suggestThreshold else config.executeThreshold
        // A wait alone is no request: "בעוד שעה" after "מתי להזכיר?" is when.
        val other = fresh?.takeIf { it.toolId != tool.id && it.toolId != WAIT_TOOL && it.score >= least }
        val answers = other != null &&
            (isAnswer(text, other, spec) || isValue(text, other, spec, tool, now) || isByTheSun(text, spec, now))
        if ((other != null && !answers) || isAutomation(text, spec, context)) {
            question = null
            return null
        }
        if (fresh != null && restates(fresh, tool)) {
            question = null
            val params = pending.interpretation.params.filterKeys { it !in fresh.params } + fresh.params
            return proceed(fresh.copy(params = params), text, now, pending.confirmed)
        }
        val combined = "${pending.utterance} $text"
        val readings = recognize(combined, context)
        val lead = if (Choice.isNamed(tool.name.text, pending.utterance)) leadOf(tool) else null
        val led = lead?.let { recognize("$it $text", context) }.orEmpty().filter { it.score >= config.suggestThreshold }
        // Nothing but a verb or the tool's name was said before, and with the answer it is another request: "תפתחו", "את
        // הפתקים" is the notes screen, and no app called so.
        val instead = (led.firstOrNull() ?: readings.firstOrNull())?.takeIf {
            spec.type.slotType.takesAnyWords && pending.interpretation.params.isEmpty() && it.toolId != tool.id &&
                it.missing.isEmpty() && it.score >= config.executeThreshold && it.specificity?.freeWords == 0
        }
        if (instead != null) {
            question = null
            return proceed(instead, combined, now, confirmed = false)
        }
        // "בשמונה בבוקר ובשמונה בערב" after "באיזו שעה?" is two hours, and the tool that asked would take one of them.
        readings.firstOrNull()?.takeIf { saysMore(it, pending) }?.let { whole ->
            question = null
            return proceed(whole, combined, now, confirmed = false)
        }
        val again = led.firstOrNull { it.toolId == tool.id } ?: readings.firstOrNull { it.toolId == tool.id }
        val value = again?.params?.get(pending.param)
            ?: parseAnswer(withoutTo(text, spec, context), spec, listEntries(tool, spec), now)
        if (value == null) {
            withTheSun(pending.interpretation, pending.utterance, text, context)?.let { moving ->
                question = null
                return handleCompound(moving, combined, now)
            }
        }
        if (value == null) {
            // "תדליק את השיר ואחרי דקה תעצור" after "שיר, אמן, אלבום או תיקייה?" is none of them: it is two other things to do.
            val several = recognizeCompound(text, context)?.takeIf { it.steps.size > 1 && complete(it) }
            question = if (several != null && several.score >= config.executeThreshold) null else pending.copy(at = now)
            return if (question == null) null else ask(tool, pending.param, retry = true)
        }
        question = null
        val known = pending.interpretation.params
        val extra = again?.params.orEmpty().filterKeys { it !in known && it != pending.param }
        // "להתקשר לדני בעשר" after "תזכירו לי מחר": the hour left what to do, so it goes with the day that was said.
        val moved = again?.params.orEmpty().takeIf {
            value is SlotValue.Text && value.value != text.trim() && it.keys.containsAll(known.keys)
        }
        val params = known + (moved ?: extra) + (pending.param to value)
        val next = pending.interpretation.copy(params = params, missing = emptyList())
        // "כל יום חצי שעה לפני השקיעה", and what to do was asked: now it is all there, and it is an automation.
        pending.interpretation.unparsed.singleOrNull()?.takeIf { isByTheSun(pending.interpretation, it) }?.let { zman ->
            withTheSun(next, combined, zman, context)?.let { return handleCompound(it, combined, now) }
        }
        // "מחר בשמונה ובעשר" after "מתי להזכיר?": one of them is taken, and the other is told, as in a request.
        val left = again?.unparsed.orEmpty().filter { it in text }
        if (left.isNotEmpty() && value == again?.params?.get(pending.param)) {
            return partly(next.copy(unparsed = left), combined, now)
        }
        return proceed(next, combined, now, pending.confirmed)
    }

    /**
     * Whether [whole], the request of [pending] read together with its answer, is another tool that takes more of the
     * answer than the one value that was asked. It is sure and lacks nothing, and has what was said before as it was.
     */
    private fun saysMore(whole: Interpretation, pending: Question): Boolean {
        val known = pending.interpretation.params
        val also = whole.params - known.keys
        return whole.toolId != pending.interpretation.toolId && known.isNotEmpty() && also.size > 1 &&
            whole.score >= config.executeThreshold && whole.missing.isEmpty() &&
            whole.unparsed.isEmpty() && whole.leftOut.isEmpty() &&
            ParamValues.toJson(whole.params - also.keys) == ParamValues.toJson(known)
    }

    /** [text] as whom to write to: "לאמא" after "למי לשלוח?" is אמא, when only that is a name of the contacts. */
    private fun withoutTo(text: String, spec: ParamSpec, context: RecognitionContext): String {
        val names = context.names(Known.CONTACTS)?.takeIf { spec.type.slotType == SlotType.CONTACT } ?: return text
        val words = text.trim().trimEnd('.', '!', '?').split(' ')
        val bare = listOf(words.first().removePrefix("ל")) + words.drop(1)
        return if (names.distance(words) == null && names.distance(bare) != null) bare.joinToString(" ") else text
    }

    /**
     * The word that requests of [tool] start with, by its first example ("תנווט"). After its name alone ("ניווט ליעד") an
     * answer is read behind it: "לרמת גן" is a trip to רמת גן, and "הביתה" one home.
     */
    private fun leadOf(tool: Tool): String? = tool.examples.firstOrNull()?.text?.trim()?.substringBefore(' ')

    /** Goes on with [picked] as the answer to [pending], and keeps it for the next times when it came with [always]. */
    private suspend fun answered(
        pending: Question,
        tool: Tool,
        spec: ParamSpec,
        picked: SlotValue.Enum,
        always: Boolean,
        text: String,
        now: LocalDateTime,
    ): Response {
        question = null
        val params = pending.interpretation.params + (pending.param to picked)
        val next = pending.interpretation.copy(params = params, missing = emptyList())
        val response = proceed(next, "${pending.utterance} $text", now, pending.confirmed)
        // An answer that did not work ("האפליקציה לא מותקנת") is not one to keep.
        if (!always || response is Response.Failed) return response
        val said = keep(tool, spec, picked.id)
        return if (response is Response.Done) response.copy(say = "${response.say} $said") else response
    }

    private suspend fun handleCompound(
        compound: CompoundInterpretation,
        utterance: String,
        now: LocalDateTime,
    ): Response {
        answerWhether(compound, now)?.let { return it }
        whileSo(compound)?.let { return handleCompound(it, utterance, now) }
        triggerChoice(compound, utterance, now)?.let { return it }
        val automation = compound.kind == CompoundKind.AUTOMATION
        val plan = PlanBuilder.compound(compound, utterance)
            .let { if (automation) whenFired(it, compound.steps, now) else it }
        options.listener?.onPlan(plan)
        val incomplete = PlanValidator(registry, options.filters).validate(plan).isNotEmpty()
        if (incomplete) {
            return asOne(compound, broken = true, emptyList(), utterance, now)
                ?: Response.NotUnderstood(Texts.PARTS_MISSING)
        }
        // "תעבירו לשקט ובעוד שעה תחזירו": by then there is nothing to undo, and the phone would stay silent.
        if (plan.steps.dropWhile { it.call != WAIT_TOOL }.any { it.call == UNDO }) {
            return Response.Failed(Texts.UNDO_AFTER_WAIT, "an undo after a wait")
        }
        // What the plan does is not there to undo until all of it is done: this would undo what came before the request.
        if (plan.steps.drop(1).any { it.call == UNDO }) {
            return Response.Failed(Texts.NOTHING_TO_PUT_BACK, "an undo of its own plan")
        }
        // An automation too: once saved it also runs while the phone is locked, so saving it takes an unlocked one.
        heldBack(plan)?.let { return it }
        if (automation) return askToSave(plan, compound.copy(steps = compound.steps.map { told(it, now) }), now)
        val left = compound.steps.flatMap { it.unparsed }
        val needsConfirm = compound.score < config.executeThreshold || left.isNotEmpty() ||
            plan.steps.any { alwaysAsks(it.call) }
        if (needsConfirm) {
            val summary = texts.sequence(compound, now)
            val token = remember(Action.Run(plan, texts.namedSequence(compound, now)), now)
            val asked = if (left.isEmpty()) Texts.confirm(summary) else Texts.partly(summary, left)
            return Response.NeedsConfirmation(asked, ResultCard(Texts.SEQUENCE_TITLE, summary), token)
        }
        return execute(plan, now, texts.namedSequence(compound, now))
    }

    /**
     * Two automations of one request ([TwoAutomations]), saved together after one question: "כשאני מגיע לעבודה תשתיק את
     * הטלפון, וכשאני יוצא תגביר". Null when [text] is not two that are clear; and why, when one of them cannot be saved.
     */
    private suspend fun twoAutomations(text: String, now: LocalDateTime): Response? {
        val halves = TwoAutomations.halves(text)
        val ways = TwoAutomations.either(text)
        if (halves.isEmpty() && ways.isEmpty()) return null
        val context = recognition(now)
        // "…וכשאני יוצא תחזיר" is one, which puts back what it changed.
        if (recognizeCompound(text, context)?.putBack == true) return null
        // What the first changes stays, for the second says what comes after it.
        suspend fun staying(said: String) = automation(said, context)?.copy(putBack = false)
        val (first, second) = halves.firstNotNullOfOrNull { half ->
            val first = staying(half.first) ?: return@firstNotNullOfOrNull null
            val thing = first.said.singleOrNull()?.substringAfter(' ', "")
            val action = TwoAutomations.named(half.action, thing)
            val second = if (TwoAutomations.isOnlyBack(half.clause)) {
                val back = first.trigger?.let(TwoAutomations::opposite) ?: return@firstNotNullOfOrNull null
                val clause = first.said.fold(half.first) { rest, said -> rest.replace(said, " ") }.trim()
                staying("$clause $action")?.copy(trigger = back)
            } else {
                staying("${half.clause} $action")
            } ?: return@firstNotNullOfOrNull null
            (first to half.first) to (second to half.second)
        } ?: atEither(text, ways, context) ?: return null
        val asked = listOf(first, second).map { (compound, said) -> handleCompound(compound, said, now) }
        asked.firstOrNull { it is Response.Failed }?.let { return it }
        val saves = asked.map { response ->
            val token = (response as? Response.NeedsConfirmation)?.token
            confirmations.remove(token)?.action as? Action.Save
        }
        compoundQuestion = null
        val (one, other) = saves.takeIf { null !in it }?.filterNotNull() ?: return null
        val question = Texts.saveTwo(one.told, other.told)
        val token = remember(Action.SaveTwo(one, other), now)
        return Response.NeedsConfirmation(question, ResultCard(Texts.TWO_TITLE, question), token)
    }

    /**
     * The two automations of [ways] that do the same, each at one of the two things that "או" is between. Null when
     * [text] is one that has a use for the "או" ("כשנכנסת שבת או חג"), or no way to cut it gives two that are clear.
     */
    private suspend fun atEither(
        text: String,
        ways: List<Pair<String, String>>,
        context: RecognitionContext,
    ): Pair<Pair<CompoundInterpretation, String>, Pair<CompoundInterpretation, String>>? {
        if (ways.isEmpty() || automation(text, context)?.let(TwoAutomations::missesOr) == false) return null
        return ways.groupBy({ it.first }, { it.second }).firstNotNullOfOrNull { (one, others) ->
            val first = automation(one, context)?.takeIf { !TwoAutomations.missesOr(it) }
            // "כשאמא שולחת הודעה או מתקשרת": when she calls, and not when anyone does.
            val second = first?.let { others.mapNotNull { said -> automation(said, context)?.let { it to said } } }
                ?.filter { (read, _) -> !TwoAutomations.missesOr(read) && TwoAutomations.sameAtTwo(first, read) }
                ?.maxByOrNull { (read, _) -> read.trigger?.params.orEmpty().size }
            second?.let { (first to one) to it }
        }
    }

    /** [text] as an automation that is clear and lacks nothing; null when it is none. */
    private suspend fun automation(text: String, context: RecognitionContext): CompoundInterpretation? =
        recognizeCompound(text, context)
            ?.let { whileSo(it) ?: it }
            ?.takeIf { it.kind == CompoundKind.AUTOMATION && it.trigger != null && complete(it) }
            ?.takeIf { it.score >= config.executeThreshold && it.steps.all { step -> step.unparsed.isEmpty() } }

    /**
     * An automation for as long as something is so ("כשאני בעבודה תשתיק את הטלפון", "בזמן פגישות…"), by what starts it:
     * arriving at work, and what can be put back is put back when it is over. What is not so ("כשאין אינטרנט", "כשאני לא
     * בבית") starts when it stops being so. Null when it has a trigger, or what is so
     * starts with nothing that the assistant can wait for ([STARTS]).
     */
    private fun whileSo(compound: CompoundInterpretation): CompoundInterpretation? {
        if (compound.kind != CompoundKind.AUTOMATION || compound.trigger != null) return null
        byTheLight(compound)?.let { return it }
        val so = compound.conditions.firstOrNull { !it.negated && it.toolId in STARTS }
            ?: compound.conditions.firstOrNull { it.negated && it.toolId in STOPS }
            ?: return null
        val (starts, always) = (if (so.negated) STOPS else STARTS).getValue(so.toolId)
        val tool = registry.tool(starts)?.tool ?: return null
        val params = so.params.filterKeys { it in tool.params } +
            always.mapValues { (_, id) -> SlotValue.Enum(id, id) }
        return compound.copy(
            trigger = so.copy(toolId = starts, params = params, negated = false),
            conditions = compound.conditions - so,
            // Leaving a place and disconnecting have no end (docs/platform/automation.md §3.1), so nothing goes back.
            putBack = compound.steps.any { invoker.restorable(it.toolId) } && (!so.negated || so.toolId == ONLINE),
        )
    }

    /** "תדליק את הפנס כשחשוך" is at nightfall, "כשאור בחוץ" at sunrise, and "כשזה אחרי השקיעה" at sunset. */
    private fun byTheLight(compound: CompoundInterpretation): CompoundInterpretation? {
        val so = compound.conditions.firstOrNull { !it.negated && it.toolId == "condition.zmanim" } ?: return null
        if (registry.tool(ZMANIM) == null) return null
        val light = so.params["light"] as? SlotValue.Enum
        val zman = when {
            light != null -> SlotValue.Enum(if (light.id == "dark") "tzeit" else "sunrise", light.raw)
            "before" in so.params -> return null
            else -> so.params["after"] ?: return null
        }
        return compound.copy(
            trigger = so.copy(toolId = ZMANIM, params = mapOf("event" to zman)),
            conditions = compound.conditions - so,
            // It gets dark every day, and "כשחשוך" is no one evening.
            repeat = Repeat.ALWAYS,
        )
    }

    /**
     * An automation whose trigger has a choice it was not given ("כשהטלפון נטען": when charging starts, or when the
     * battery is full; U52): the rest of the request may say it ("…לנתק אותו מהחשמל" is a full battery), and the
     * automation goes on with it; otherwise the trigger's question is asked, and its answer goes on with it. Null when
     * the trigger has no such choice.
     */
    private suspend fun triggerChoice(
        compound: CompoundInterpretation,
        utterance: String,
        now: LocalDateTime,
    ): Response? {
        if (compound.kind != CompoundKind.AUTOMATION) return null
        val trigger = compound.trigger ?: return null
        val tool = registry.tool(trigger.toolId)?.tool ?: return null
        val (param, spec) = tool.params.entries.firstOrNull { (name, spec) ->
            (isChoice(spec) || (name in trigger.missing && isAsked(spec))) && trigger.params[name] == null
        }?.toPair() ?: return null
        said(utterance, listEntries(tool, spec))?.let {
            return handleCompound(compound.withTrigger(param, it), utterance, now)
        }
        compoundQuestion = CompoundQuestion(compound, utterance, param, now)
        return ask(tool, param, retry = false)
    }

    /** The one entry of [list] that [utterance] says in so many words; null for none, or for more than one. */
    private fun said(utterance: String, list: List<ListEntry>): SlotValue.Enum? {
        val words = " ${ParamValues.normalizeText(utterance)} "
        val found = list.mapNotNull { entry ->
            entry.synonyms.firstOrNull {
                " ${ParamValues.normalizeText(it)} " in words
            }?.let { SlotValue.Enum(entry.id, it) }
        }
        return found.singleOrNull()
    }

    private fun CompoundInterpretation.withTrigger(param: String, value: SlotValue): CompoundInterpretation {
        val read = trigger ?: return this
        return copy(trigger = read.copy(params = read.params + (param to value), missing = read.missing - param))
    }

    /**
     * The steps of an automation, [read] at [now], as they are when it fires (docs/platform/automation.md §2). One that
     * needs a date and time it was not given ("כשנכנסת שבת תזכירו לי לכבות את הדוד") is done then: `{now}`. One that
     * says a day or an hour by the moment it is said at ("בעוד שעה", "היום") says it anew each time ([SaidTimes]).
     */
    private fun whenFired(plan: Plan, read: List<Interpretation>, now: LocalDateTime): Plan = plan.copy(
        steps = plan.steps.zip(read) { step, said ->
            val params = params(step.call)
            val unsaid = params.keys.filter { it !in step.args && isSaidByTheTrigger(step.call, it) }
            val kept = SaidTimes.kept(said, params, now, zmanim).mapValues { SaidTimes.toJson(it.value) }
            // "תענה לו", of a trigger that names nobody: whoever the message or the call is from ([withWhom]).
            val someone = said.params.filterValues(::isSomeone).mapValues { (_, value) ->
                JsonPrimitive(EVENT_FROM).let {
                    if (value is SlotValue.Entity) JsonObject(mapOf("query" to it)) else it
                }
            }
            step.copy(args = step.args + kept + someone + unsaid.associateWith { JsonPrimitive(NOW) })
        },
    )

    /** [read], said at [now], as a step of an automation is told: a day or an hour that it says anew, in its words. */
    private fun told(read: Interpretation, now: LocalDateTime): Interpretation =
        SaidTimes.told(read, SaidTimes.kept(read, params(read.toolId), now, zmanim))

    private fun params(toolId: String): Map<String, ParamSpec> = registry.tool(toolId)?.tool?.params.orEmpty()

    /** Whether [param] of [toolId] is a time that a step of an automation goes without: the time it runs at. */
    private fun isSaidByTheTrigger(toolId: String, param: String): Boolean {
        val spec = registry.tool(toolId)?.tool?.params?.get(param) ?: return false
        return spec.required && spec.default == null && spec.type.slotType == SlotType.DATETIME
    }

    /**
     * Asks to save an automation. It says when the automation fires as its trigger says it ("כל יום ב-07:00") and its
     * conditions as each says itself ("בלילה"), asking them as dry runs, as the app asks a trigger when to arm it. A
     * trigger that does not fire again, such as a time that has passed, is not offered for saving, nor is a condition
     * that cannot be checked ("אם הסוללה מתחת ל-150 אחוז"); either says why in its tool's `he.fail`. A trigger that needs a permission to see its event, or a
     * condition that needs one to read the phone (`permissions` in their answers), fails with "missing permissions: …"
     * until it is granted, which the app turns into a button that asks for it. An automation whose trigger waits for an
     * event (`watch`) repeats: "כשמחברים אוזניות" is a rule, not a single time, but for a reminder at a place ([nextTime]). One that waits for words is a command
     * ([Commands]), and is asked about and saved as one.
     */
    private suspend fun askToSave(plan: Plan, compound: CompoundInterpretation, now: LocalDateTime): Response {
        val trigger = plan.trigger?.let { dryRun(it, now) }
        if (trigger != null && !trigger.ok) {
            // Its tool's own words say why best, as a condition's do: "צריך לשמור קודם איפה הבית".
            val say = trigger.say?.ifBlank { null } ?: Texts.missing(trigger.missing) ?: Texts.AUTOMATION_NEVER
            return Response.Failed(say, trigger.error)
        }
        val checks = compound.conditions.map { condition ->
            dryRun(PlanCall(condition.toolId, PlanBuilder.args(condition)), now)
        }
        checks.firstOrNull { !it.ok }?.let { failed ->
            val say = failed.say?.ifBlank { null } ?: Texts.missing(failed.missing) ?: Texts.CONDITION_NEVER
            return Response.Failed(say, failed.error)
        }
        val data = trigger?.data.orEmpty()
        val needed = (permissions(data) + checks.flatMap { permissions(it.data) }).distinct()
        val denied = needed.filterNot { capabilities.hasPermission(it) }
        if (denied.isNotEmpty()) {
            val missing = MissingCapability(MissingCapability.Kind.PERMISSIONS, denied)
            return Response.Failed(Texts.missing(missing) ?: Texts.FAILED, missing.toString())
        }
        val saved = toSave(nextTime(plan), data)
        val conditions = checks.map { outcome -> outcome.data["text"]?.let { Values.text(it) }?.ifBlank { null } }
        val command = phrase(data)
        val asked = if (command != null) Texts.SAVE_COMMAND else Texts.SAVE_AUTOMATION
        val back = if (compound.putBack) AutomationRunner.endOf(data)?.first else null
        if (compound.putBack && back == null) return Response.Failed(Texts.NO_END, "the trigger has no end")
        if (back != null && plan.steps.none { invoker.restorable(it.call) }) {
            return Response.Failed(Texts.NOTHING_TO_PUT_BACK, "no step can be put back")
        }
        val ends = back?.let(Texts::putBack).orEmpty()
        val asksFirst = if (compound.askFirst) Texts.ASKED_FIRST else ""
        val told = texts.automation(saved, compound, now, data, conditions).title + ends + asksFirst
        val unparsed = (listOfNotNull(compound.trigger) + compound.conditions + compound.steps).flatMap { it.unparsed }
        val question = if (compound.leftOut.isEmpty()) {
            asked + told + Texts.leftOut(unparsed)
        } else {
            Texts.savePartly(told, compound.leftOut + unparsed)
        }
        val text = texts.automation(saved, compound, now, data, conditions, next = false)
        val save = Action.Save(
            saved,
            text,
            command,
            parts(saved, compound, now),
            AutomationHow(back != null, compound.askFirst),
            told,
        )
        val token = remember(save, now)
        val title = if (command != null) Texts.COMMAND_TITLE else Texts.AUTOMATION_TITLE
        return Response.NeedsConfirmation(question, ResultCard(title, question), token, saves = true)
    }

    /**
     * [plan] for the next time only when all it does is remind once a place is reached or left: "תזכירו לי כשאגיע הביתה
     * לקנות חלב" is about the milk of today, and not of every day. As a [RepeatOption.Times] of one, since [toSave] makes
     * a rule of an event with [RepeatOption.Once], which is also what a plan says that says nothing. "בכל פעם שאני
     * מגיע", and "בימי חול", are every time.
     */
    private fun nextTime(plan: Plan): Plan {
        val place = plan.trigger?.call?.startsWith(AT_PLACE) == true
        val reminds = plan.steps.isNotEmpty() && plan.steps.all { it.call == REMIND }
        val days = plan.conditions?.calls().orEmpty().any { (it.args[DAYS] as? JsonArray).orEmpty().size > 1 }
        if (!place || !reminds || days || plan.options.repeat != RepeatOption.Once) return plan
        return plan.copy(options = plan.options.copy(repeat = RepeatOption.Times(1)))
    }

    /**
     * [plan] as it is saved, by what its trigger answered ([data]): one that waits for an event, or says that it
     * `repeats` ("פעם בשעתיים"), is a rule and not a single time, and what the trigger asks to keep is kept
     * ([AutomationRunner.keep]).
     */
    private fun toSave(plan: Plan, data: Map<String, Any?>): Plan {
        val rule = (data["at"] == null && data["watch"] != null) || data["repeats"] == true
        val saved = if (rule && plan.options.repeat == RepeatOption.Once) {
            plan.copy(options = plan.options.copy(repeat = RepeatOption.Always))
        } else {
            plan
        }
        return AutomationRunner.keep(saved, data)
    }

    /** The words a command waits for, from its trigger's answer ([Commands]); null for any other automation. */
    private fun phrase(trigger: Map<String, Any?>): String? =
        (trigger[Commands.PHRASES] as? List<*>)?.firstOrNull()?.takeIf { trigger["watch"] == Commands.WATCH }
            ?.let { Values.text(it) }

    /** The permissions a trigger's answer says the app needs to see its event: a list, or names separated by commas. */
    private fun permissions(data: Map<String, Any?>): List<String> = when (val value = data["permissions"]) {
        null -> emptyList()
        is List<*> -> value.mapNotNull { item -> item?.let { Values.text(it).trim() }?.ifEmpty { null } }
        else -> Values.text(value).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** [call] as a dry run now, as a trigger is asked when it fires next. */
    private suspend fun dryRun(call: PlanCall, now: LocalDateTime): ToolOutcome {
        val scope = Scope.of(emptyMap(), now, options.fields)
        val args = call.args.mapValues { (_, value) -> invoker.renderArg(value, scope) }
        return invoker.invoke(call.call, args, BuiltinContext(now, dryRun = true, options.fields.zone))
    }

    private suspend fun runPending(pending: Pending, now: LocalDateTime): Response =
        when (val action = pending.action) {
            is Action.Run -> execute(action.plan, now, action.label, onRan = action.onRan)

            is Action.Proceed -> {
                if (action.asked) options.picks?.set(said(action.utterance), action.interpretation.toolId)
                proceed(action.interpretation, action.utterance, now, confirmed = true)
            }

            is Action.Save -> heldBack(action.plan) ?: save(action)

            is Action.SaveTwo -> heldBack(action.first.plan) ?: heldBack(action.second.plan) ?: saveTwo(action)

            // Asked about while it was still the last one: anything undone since leaves nothing to undo here.
            is Action.Undo -> if (undoStack.remove(action.entry)) undone(action.entry) else nothing()
        }

    private suspend fun save(automation: Action.Save): Response {
        val sink = options.automations
        return when {
            sink == null -> Response.Failed(Texts.NO_AUTOMATIONS, "no automation sink")

            !sink.save(automation.plan, automation.text, automation.how) ->
                Response.Failed(Texts.AUTOMATION_FAILED, "the automation was not saved")

            // The chip says the words of the command, to try it at once.
            automation.command != null -> Response.Done(
                Texts.commandSaved(automation.command),
                followUps = listOf(FollowUp(automation.command, automation.command)),
            )

            else -> Response.Done(Texts.AUTOMATION_SAVED)
        }
    }

    /** Saves both; when only the first was, the answer says so. */
    private suspend fun saveTwo(two: Action.SaveTwo): Response {
        val first = save(two.first)
        if (first !is Response.Done) return first
        val second = save(two.second)
        return if (second is Response.Done) {
            Response.Done(Texts.TWO_SAVED)
        } else {
            Response.Failed(Texts.ONE_SAVED, "the second automation was not saved")
        }
    }

    /** The answer in place of something private while the phone is locked; null while it is not. */
    private suspend fun lockedOut(): Response.Failed? =
        if (options.privacy?.isClosed() == true) Response.Failed(Texts.LOCKED, PrivacyGate.LOCKED) else null

    private fun Response.isLockedOut(): Boolean = this is Response.Failed && reason == PrivacyGate.LOCKED

    private suspend fun heldBack(plan: Plan): Response.Failed? =
        heldBack(plan.conditions?.calls().orEmpty().map { it.call } + plan.steps.map { it.call })

    /** What is said in place of going on with [calls], when one is private and the phone locked; null to go on. */
    private suspend fun heldBack(calls: List<String>): Response.Failed? {
        if (calls.none(::isPrivate)) return null
        aboutPrivate = true
        return lockedOut()
    }

    /** Whether [call], or anything it may call, is private; an answer said again is as private as it was. */
    private fun isPrivate(call: String): Boolean {
        val gate = options.privacy ?: return false
        return mayCall(call) { gate.isPrivate(it) } || (lastSaidPrivate && mayCall(call) { it == REPEAT })
    }

    /** Whether [id], or anything it may call, is [what]. */
    private fun mayCall(id: String, seen: Set<String> = emptySet(), what: (String) -> Boolean): Boolean {
        if (what(id)) return true
        val tool = registry.tool(id)?.tool?.takeIf { id !in seen } ?: return false
        val calls = listOfNotNull(tool.run.builtin) + tool.run.steps.orEmpty().map { it.call } + tool.fallback
        return calls.any { mayCall(it, seen + id, what) }
    }

    /**
     * Runs [plan]; an action it does is pushed on the undo stack as [label] ("תזכורת חדשה (לקנות חלב, מחר ב-08:00)").
     * [onRan] gets the report, unless the phone is locked and nothing ran.
     */
    private suspend fun execute(
        plan: Plan,
        now: LocalDateTime,
        label: String,
        kept: Set<String> = emptySet(),
        mayAsk: Boolean = false,
        onRan: (suspend (RunReport) -> Unit)? = null,
    ): Response {
        heldBack(plan)?.let { return it }
        lastAction = null
        aboutSaid = plan.steps.singleOrNull()?.let { step -> mayCall(step.call) { it == REPEAT } } == true
        val context = BuiltinContext(now, options.dryRun, options.fields.zone, kept = kept, mayAsk = mayAsk)
        val report = if (plan.steps.any { it.call == WAIT_TOOL }) {
            // The window that asked may close in the middle of a short wait, by the step before it too: the rest still comes.
            withContext(NonCancellable) { keepLater(runner.run(plan, context), label) }
        } else {
            keepLater(runner.run(plan, context), label)
        }
        onRan?.invoke(report)
        val last = plan.steps.lastOrNull()?.call
        if (last != null && last != UNDO) lastTool = last to now
        val undo = report.undo
        lastUndo = null
        if (undo != null) {
            // Of a run that failed, what was done before that: "בטל" is of it, and not of an older action.
            val entry = UndoStack.Entry(undo, label, now)
            undoStack.add(entry)
            if (report.ok) lastUndo = entry
        }
        if (!report.conditionsMet) {
            return if (report.ok) {
                Response.Done(Texts.CONDITION_NOT_MET)
            } else {
                Response.Failed(report.say.ifBlank { Texts.CONDITION_FAILED }, report.error)
            }
        }
        if (report.ok) {
            val say = report.say.ifBlank { Texts.DONE }
            val card = texts.resultCard(plan, report, say)
            // The rows of the answer are those of the last step, whose `say` ends the answer (pack-format.md §5.10).
            val step = report.steps.lastOrNull { it.status == StepStatus.OK }
            val rows = step?.rows.orEmpty()
            val next = followUps(report, now)
            // It asks only about what can be done: a row, or else a chip (§5.11). A chip that is finished in the keyboard
            // is finished by the answer: "מה להוסיף?" after a new list.
            val offers = rows.any { it.request != null } || next.any { !it.prefill }
            val ask = step?.ask?.takeIf { offers || (next.isNotEmpty() && goOnWith(next.first().text, step.call, now)) }
            return Response.Done(
                say = listOfNotNull(say, ask).joinToString("\n"),
                card = card,
                undoable = undo != null,
                followUps = next,
                rows = rows,
                ask = ask,
            )
        }
        val failed = report.steps.lastOrNull { it.status == StepStatus.FAILED }
        val say = failed?.say?.takeIf { it.isNotBlank() } ?: Texts.missing(failed?.missing) ?: Texts.FAILED
        val done = report.steps.filter { it.status == StepStatus.OK }.told().ifEmpty { null }
            ?.let { if (it.last().isLetterOrDigit()) "$it." else it }
        return Response.Failed(listOfNotNull(done, say).asSentences(), report.error, done, undoable = undo != null)
    }

    /** [report] with the steps after a long wait kept for then ([LaterSink]); undoing it takes them back too. */
    private suspend fun keepLater(report: RunReport, label: String): RunReport {
        val later = report.later ?: return report
        val cancel = options.later?.keep(later, label)
            ?: return report.copy(ok = false, error = "nothing keeps the steps after the wait", undo = null)
        val undo = report.undo
        return report.copy(
            undo = {
                cancel()
                undo?.invoke()
            },
        )
    }

    /**
     * Opens the question of [request], the chip "להוסיף פריטים לרשימת סידורים", for what is said next: item after item,
     * for as long as each answer ends with the same question, until "זהו". False when the request lacks nothing.
     */
    private suspend fun goOnWith(request: String, call: String, now: LocalDateTime): Boolean {
        val open = recognize(request, recognition(now, call, maxResults = GO_ON_RESULTS))
            .firstOrNull { it.missing.size == 1 && it.score >= config.executeThreshold } ?: return false
        question = Question(open, request, open.missing.single(), confirmed = false, now, goesOn = true)
        return true
    }

    /**
     * What is said while the assistant asks for one thing after another ([goOnWith]). "זהו" ends it, also after the last
     * one ("חלב ולחם וזהו"), and any other words are one more: "להתקשר לרופא" goes into the list and calls nobody. A command or
     * a question of a few words is a new request (null).
     */
    private suspend fun oneMore(pending: Question, text: String, now: LocalDateTime): Response? {
        if (Words.isEnough(text)) {
            question = null
            return Response.Done(Texts.OK)
        }
        val last = Words.beforeEnough(text)
        val reply = last ?: text
        if (isOnlyAsking(reply)) {
            question = pending.copy(at = now)
            return ask(registry.tool(pending.interpretation.toolId)?.tool ?: return null, pending.param, retry = false)
        }
        // "תוסיף חלב" after "מה להוסיף?" is the milk, unless it is a clear request ("תוסיף חלב לרשימת הקניות").
        val said = addedBy(reply)
        val least = if (said == reply && isOrder(reply)) config.suggestThreshold else config.executeThreshold
        if (isCommand(reply) && (recognize(reply, recognition(now)).firstOrNull()?.score ?: 0.0) >= least) {
            question = null
            return null
        }
        val tool = registry.tool(pending.interpretation.toolId)?.tool ?: return null
        val spec = tool.params.getValue(pending.param)
        val value = parseAnswer(said, spec, listEntries(tool, spec), now)
        if (value == null || Words.isYes(said)) {
            question = pending.copy(at = now)
            return ask(tool, pending.param, retry = value == null)
        }
        question = null
        val whole = pending.interpretation.run {
            copy(params = params + (pending.param to value), missing = emptyList())
        }
        val response = proceed(whole, "${pending.utterance} $said", now, pending.confirmed)
        if (last == null || response !is Response.Done) return response
        question = null
        return response.copy(say = response.say.removeSuffix("\n${response.ask}"), ask = null)
    }

    /** What [text] adds, when it tells to add it: "חלב" of "תוסיף חלב" after "מה להוסיף?"; else [text] itself. */
    private fun addedBy(text: String): String {
        val words = text.trim().split(' ').filter { it.isNotEmpty() }
        val add = registry.globalLexicon.verbs["add"] ?: return text
        val first = ParamValues.normalizeText(words.firstOrNull() ?: return text)
        if (first !in add.fut && first !in add.imp) return text
        val rest = words.drop(1).dropWhile { ParamValues.normalizeText(it) in ALSO }
        return if (rest.isEmpty()) text else rest.joinToString(" ")
    }

    /**
     * Whether [text] says only that there is something to write, and not yet what: "תוסיף ככה, תכתוב" after "מה להוסיף?",
     * where the voice went on to think.
     */
    private fun isOnlyAsking(text: String): Boolean {
        val words = ParamValues.normalizeText(text).split(' ', ',', '.', ':').filter { it.isNotEmpty() }
        val forms = WRITING.mapNotNull(registry.globalLexicon.verbs::get).flatMap { it.fut + it.imp }
        return words.any { it in forms } && words.all { it in forms || it in LEADING }
    }

    /** Whether [text] starts with an order: "תמחק את החלב" is asked about when it is unclear, and is no item. */
    private fun isOrder(text: String): Boolean {
        val first = ParamValues.normalizeText(text).substringBefore(' ')
        return registry.globalLexicon.verbs.values.any { first in it.fut }
    }

    /** Whether [text] starts as a request, with something after it: "תתקשר לרופא", "מה השעה", and not "ספר". */
    private fun isCommand(text: String): Boolean {
        val words = ParamValues.normalizeText(text).split(' ').filter { it.isNotEmpty() }
        if (words.size < 2) return false
        return words.first() in Words.QUESTIONS ||
            registry.globalLexicon.verbs.values.any { words.first() in it.fut || words.first() in it.imp }
    }

    /**
     * The follow-ups of the last step that ran (pack-format.md §5.9), each read by the recognizer as the next request
     * would be: one that sends a request is kept only when it is understood well enough to run, with nothing missing;
     * a prefill, finished in the keyboard, is kept as it is. Each gets the icon of the tool it is understood as.
     */
    private suspend fun followUps(report: RunReport, now: LocalDateTime): List<FollowUp> {
        val step = report.steps.lastOrNull { it.status == StepStatus.OK } ?: return emptyList()
        if (step.followUps.isEmpty()) return emptyList()
        val context = recognition(now, step.call, maxResults = 1)
        return step.followUps.mapNotNull { followUp ->
            val best = recognize(followUp.text, context).firstOrNull()?.takeIf { it.toolId in registry }
            val understood = best != null && best.score >= config.executeThreshold && best.missing.isEmpty()
            if (!understood && !followUp.prefill) return@mapNotNull null
            followUp.copy(toolId = best?.toolId, icon = best?.let { texts.icon(it.toolId) })
        }
    }

    private suspend fun undoLast(): Response = undoStack.removeLast()?.let { undone(it) } ?: nothing()

    /**
     * "בטל" in words: the action the last call did is undone at once, while it is fresh. Any other action on the stack
     * is older than something else that happened since (a question, a failure), so the user is asked first which
     * action it is (U50).
     */
    private suspend fun undoByWords(now: LocalDateTime): Response {
        val entry = undoStack.last ?: return nothing()
        if (isFresh(entry, now)) {
            undoStack.removeLast()
            return undone(entry)
        }
        val token = remember(Action.Undo(entry), now)
        return Response.NeedsConfirmation(Texts.askUndo(entry.label), texts.card(UNDO, entry.label), token)
    }

    /** Whether "בטל" may undo [entry] without asking: the last call did it, a short time before [now]. */
    private fun isFresh(entry: UndoStack.Entry, now: LocalDateTime): Boolean =
        entry === undoWindow && !entry.at.plus(options.confirmationTimeout).isBefore(now)

    /** Undoes [entry], already off the stack, and says what it was. */
    private suspend fun undone(entry: UndoStack.Entry): Response = try {
        lastAction = null
        entry.undo()
        Response.Done(Texts.undone(entry.label))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Response.Failed(Texts.UNDO_FAILED, e.message)
    }

    private fun nothing(): Response = Response.Failed(Texts.NOTHING_TO_UNDO, "nothing to undo")

    private fun remember(action: Action, now: LocalDateTime): String {
        val token = UUID.randomUUID().toString()
        confirmations[token] = Pending(action, now)
        return token
    }

    /**
     * `assistant.undo` as a step of a plan: undoes the action the last call did, while it is fresh, and nothing older.
     * The request "בטל" on its own does not get here: [undoByWords] answers it, and asks about an older action.
     */
    private inner class UndoBuiltin : Builtin {
        override val id: String = UNDO

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val entry = undoStack.last?.takeIf { isFresh(it, context.now) }
                ?: return BuiltinResult.fail("nothing to undo")
            undoStack.removeLast()
            entry.undo()
            return BuiltinResult(data = mapOf("text" to entry.label))
        }
    }

    /** `assistant.repeat`: what the assistant last said, again ("חזור על זה"). */
    private inner class RepeatBuiltin : Builtin {
        override val id: String = REPEAT

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val said = context.said ?: lastSaid ?: return BuiltinResult.fail("nothing to repeat")
            return BuiltinResult(data = mapOf("text" to said))
        }
    }

    private data class Reading(val text: String, val results: List<Interpretation>, val rank: Double?)

    /**
     * [failed]: the last answer to it did not work, so it is asked no more, and a request takes its place more easily.
     * [goesOn]: it is asked again after each answer ([goOnWith]).
     */
    private data class Question(
        val interpretation: Interpretation,
        val utterance: String,
        val param: String,
        val confirmed: Boolean,
        val at: LocalDateTime,
        val failed: Boolean = false,
        val goesOn: Boolean = false,
    )

    private data class CompoundQuestion(
        val compound: CompoundInterpretation,
        val utterance: String,
        val param: String,
        val at: LocalDateTime,
    )

    /** The value [param] of the step at [index], which [run] was made without: it is asked for each time it runs. */
    private data class PlanQuestion(val run: Action.Run, val index: Int, val param: String, val at: LocalDateTime)

    private class Choice(
        val options: List<Interpretation>,
        val labels: List<String>,
        val utterance: String,
        val at: LocalDateTime,
    ) {
        /** The option [text] picks: its label or the name in it, its tool id, or an ordinal ("הראשון", "2"). */
        fun indexOf(text: String): Int? {
            val normalized = ParamValues.normalizeText(text)
            labels.indexOfFirst { ParamValues.normalizeText(it) == normalized }.takeIf { it >= 0 }?.let { return it }
            options.indexOfFirst { it.toolId == text.trim() }.takeIf { it >= 0 }?.let { return it }
            labels.indexOfFirst { isNamed(it, text) }.takeIf { it >= 0 }?.let { return it }
            return Words.ordinal(normalized)?.takeIf { it < options.size }
        }

        /** The one option that has the word [text] in its name, also after ב: "במפה" and "מפה" are "מקום במפה". */
        fun byWord(text: String): Interpretation? {
            val said = words(text).singleOrNull()?.removePrefix("ב") ?: return null
            return options.filterIndexed { i, _ ->
                nameOf(labels[i]).any { it.removePrefix("ב") == said }
            }.singleOrNull()
        }

        /** The option whose name [text] says, and what it says after the name: "שלמה ארצי" of "ניגון לפי שם שלמה ארצי". */
        fun withRest(text: String): Pair<Interpretation, String>? {
            val said = words(text)
            for ((i, label) in labels.withIndex()) {
                val name = nameOf(label)
                if (name.size < MIN_NAME || said.size <= name.size) continue
                // A word may come before it, of what was said to the assistant while it was asking.
                val at = (0..1).firstOrNull { it + name.size < said.size && said.subList(it, it + name.size) == name }
                if (at != null) return options[i] to said.drop(at + name.size).joinToString(" ")
            }
            return null
        }

        /** The same choice, offered again [now]. */
        fun again(now: LocalDateTime) = Choice(options, labels, utterance, now)

        companion object {
            /** A name of one word starts requests of its own: "פנס" and "טיימר לשתי דקות". */
            private const val MIN_NAME = 2

            private fun words(text: String): List<String> = ParamValues.normalizeText(text).split(' ').map {
                it.trim(',', '.', '?', '!', ':')
            }.filter { it.isNotEmpty() }

            /** The name of the tool in [label], without the values after it: "ניגון לפי שם: שלמה ארצי". */
            private fun nameOf(label: String): List<String> = words(label.substringBefore(": "))

            /** Whether [text] is the name in [label], or all of the label, however it is punctuated. */
            fun isNamed(label: String, text: String): Boolean =
                words(text).let { it.isNotEmpty() && (it == nameOf(label) || it == words(label)) }
        }
    }

    /** What the next request may be a reply to. */
    private class OpenDialog(
        val question: Question?,
        val choice: Choice?,
        val confirmations: Map<String, Pending>,
        val lastRun: LastRun?,
        val compoundQuestion: CompoundQuestion?,
        val rowChoice: RowChoice?,
        val planQuestion: PlanQuestion?,
    )

    private sealed interface Action {
        data class Run(val plan: Plan, val label: String, val onRan: (suspend (RunReport) -> Unit)? = null) : Action

        /** [asked]: "did you mean" it, and a yes says so. */
        data class Proceed(val interpretation: Interpretation, val utterance: String, val asked: Boolean = false) :
            Action

        /**
         * [command] is what is said to run it, when it is a command ([Commands]); [parts] are for the editor.
         */
        data class Save(
            val plan: Plan,
            val text: AutomationText,
            val command: String?,
            val parts: AutomationDraftParts,
            val how: AutomationHow = AutomationHow(),
            /** What was asked about it, with what the list of automations says apart: when it is put back. */
            val told: String = text.title,
        ) : Action

        /** Two automations that one request asked for. */
        data class SaveTwo(val first: Save, val second: Save) : Action

        /** "בטל" asked about [entry] first: it was no longer the last thing that happened. */
        class Undo(val entry: UndoStack.Entry) : Action
    }

    private class Pending(val action: Action, val at: LocalDateTime)

    /** The last single action that ran, for a correction or a continuation; [undo] is its entry on the undo stack. */
    private class LastRun(
        val interpretation: Interpretation,
        val utterance: String,
        val at: LocalDateTime,
        val undo: UndoStack.Entry?,
        /** What was offered to do next, for a request that points back at it ("תתקשרו אליהם"). */
        val next: List<FollowUp> = emptyList(),
    )

    private companion object {
        const val UNDO = "assistant.undo"

        /** Words for the one who speaks, as a message says them: "תתקשרי אליי". */
        val ME = setOf("אליי", "אלי", "אלינו")

        /** Words between "תוסיף" and what is added. */
        val ALSO = setOf("גם", "עוד", "לי", "לנו", "את")

        /** The verbs (keys of verbs.yaml) that only say that there is something to write down. */
        val WRITING = listOf("add", "write", "put", "save")

        /** What is said beside them before the thing itself: "תכתוב לי ככה". */
        val LEADING = ALSO + setOf("ככה", "כך", "ש", "זה", "רגע", "אז", "טוב", "בבקשה", "שם", "בפנים", "אהה", "אה")
        const val PLAY = "music.play"
        const val MEDIA = "media.control"
        const val HELP = "assistant.help"
        const val REPEAT = "assistant.repeat"

        /** What moves a thing by a step, and the two ways to: `volume.adjust`, and `brightness.set` itself. */
        const val ADJUST = ".adjust"
        const val UP = "up"
        const val DOWN = "down"

        /** The tool that opens a new command to be written by hand, and the trigger of one that is said whole. */
        const val NEW_COMMAND = "action.create"
        const val SAID = "trigger.said"

        const val MAX_RESULTS = 5

        /** Readings of a request for one tool: enough that its own is among them behind stronger ones of others. */
        const val FOR_TOOL_RESULTS = 20

        /** Readings of a chip that is finished by the answer: the one that lacks a value may be behind another. */
        const val GO_ON_RESULTS = 5
        const val MAX_CHOICES = 3

        /** What comes after "ו" is a request of its own, although it may be the rest of a text, from this score. */
        const val SURE_SCORE = 0.95

        /** Values of a step from where things are now, that may be taken again. */
        val STEPS = setOf("up", "down", "next", "previous")

        /** The most words of a name that is said in place of the last one ("ולאשר לוי?"). */
        const val MAX_NAME_WORDS = 3

        /** How long after a question its answer is still one, when the words are nothing but the value it asked for. */
        val LATE: Duration = Duration.ofMinutes(10)

        /** Weight of each speech hypothesis by rank (docs/platform/speech.md §5). */
        val RANK_WEIGHTS = listOf(1.0, 0.8, 0.6, 0.4, 0.2)

        /** What a request on its own can be. */
        val SINGLE_KINDS = setOf(IntentKind.ACTION, IntentKind.QUERY)

        const val IF = "אם"

        /** What an "אם" after it tells what to find out, and not when to do something ([saysIf]). */
        val ASKED_ABOUT = setOf(
            "לבדוק",
            "לשאול",
            "לראות",
            "לברר",
            "לוודא",
            "לדעת",
            "להחליט",
            "לחשוב",
        )

        /** The trigger that starts what a condition says, and the item of its choice that does ([whileSo]). */
        val STARTS = mapOf(
            "condition.place" to ("trigger.place.arrive" to emptyMap()),
            // Arriving there says how to save the place, as "כשאני מגיע לבית הכנסת" does.
            "condition.place.new" to ("trigger.place.new" to emptyMap()),
            "condition.event" to ("trigger.event.start" to emptyMap()),
            "condition.charging" to ("trigger.charging" to mapOf("state" to "connected")),
            "condition.headphones" to ("trigger.headphones" to mapOf("state" to "connected")),
            "condition.car" to ("trigger.car" to mapOf("state" to "connected")),
            "condition.bluetooth" to ("trigger.bluetooth" to mapOf("state" to "connected")),
            "condition.wifi" to ("trigger.wifi" to mapOf("state" to "connected")),
            "condition.is_shabbat" to (ALL_SHABBAT to emptyMap()),
            ONLINE to ("trigger.internet" to mapOf("state" to "connected")),
            "condition.app" to ("trigger.app.open" to emptyMap<String, String>()),
        )

        const val ONLINE = "condition.internet"

        /** What starts it when a condition is no longer so: "כשאין אינטרנט", "כשאני לא בבית". */
        val STOPS = STARTS.mapNotNull { (condition, starts) ->
            val (trigger, always) = starts
            when {
                always["state"] == "connected" -> condition to (trigger to mapOf("state" to "disconnected"))
                condition == "condition.place" -> condition to ("trigger.place.leave" to emptyMap())
                condition == "condition.app" -> condition to ("trigger.app.close" to emptyMap())
                else -> null
            }
        }.toMap()

        /** What wakes up at the moment it runs: a step of an automation, and never a request by itself. */
        const val WAKE = "alarm.wake"
        const val WAKE_AT = "alarm.set"

        /** The answer to a message that does not say whose, which asks first, and the one that does. */
        const val REPLY_LATEST = "notifications.reply_latest"
        const val REPLY = "notifications.reply"

        /** What reaches another person at once, and is not undone. */
        val REACH_SOMEBODY = setOf("phone.dial", "sms.send", REPLY)

        /** "תודיע לי" and "תגיד לי" with nothing to say but what happened ([telling]), and what does it. */
        const val TELL = "notify.tell"
        val TELLS = setOf("notify.event", TELL)
        const val NOTIFY = "notify.show"
        const val REMIND = "reminders.create"

        /** The triggers of a place that is reached or left. */
        const val AT_PLACE = "trigger.place."
        const val DAYS = "days"

        /** What [NOTIFY] and [REMIND] say. */
        const val NOTIFY_TEXT = "text"
        const val MESSAGE = "trigger.message"
        const val ZMANIM = "trigger.zmanim"
        const val ZMAN_AFTER = "after"
        const val EVERY = "trigger.every"
        const val EVERY_FROM = "from"
        const val SLEEP = "trigger.sleep"
        const val ALL_SHABBAT = "trigger.shabbat.during"
        const val REMINDERS = "reminders."
        const val ALOUD = "notifications.aloud"

        /** Triggers that are an hour, which is nothing to tell about. */
        val HOURS = setOf("trigger.time.at", "trigger.every")

        /** How a trigger's text starts: "כשהסוללה יורדת ל-20%". */
        const val WHEN = "כש"

        /** The param of a trigger that is a person, and how a step reads who the event is from. */
        const val FROM = "from"
        const val EVENT_FROM = "{trigger.from}"

        /** The time an automation fires, for a step's date and time that was not said. */
        const val NOW = "{now}"
    }
}

/**
 * `assistant.help`: a few requests to start from, each a `text` and an `icon`: the `examples` that the pack gives in
 * the call, and without them one of every category of the registry.
 */
private class HelpBuiltin(private val registry: SkillRegistry) : Builtin {
    override val id: String = "assistant.help"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val given = (args["examples"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val examples = given.ifEmpty {
            registry.tools
                .filter { !it.isImplicitBuiltin && it.tool.examples.isNotEmpty() && it.tool.kind != ToolKind.TRIGGER }
                .distinctBy { it.category }
                .map { mapOf(TEXT to it.tool.examples.first().text) }
        }
        val texts = examples.mapNotNull { it[TEXT]?.toString() }
        val summary = if (texts.isEmpty()) "" else "אפשר לבקש למשל: " + texts.joinToString(", ") { "\"$it\"" }
        return BuiltinResult(data = mapOf("examples" to examples, "summary" to summary))
    }

    private companion object {
        const val TEXT = "text"
    }
}

/**
 * Default [AnswerParser]: plain text, list synonyms, yes and no, and typed values read by the same Hebrew parsers as
 * the NLU's slots (docs/nlu/stage1-rules.md §4), so "בעשר" answers "באיזו שעה?" as it would in the request. A time
 * is placed by the param's `prefer`; a number may follow ב, ל or ה ("ב-10"), and a whole number may be an ordinal
 * ("בעשירי"). A reply that is not a value as it is may be one without the words it repeats from the question
 * ("באיזה יום בחודש?" → "בעשירי לחודש"). [numbers] reads the numbers the Hebrew parser does not.
 */
class SimpleAnswerParser(private val numbers: (String) -> Double? = { null }) : AnswerParser {
    override fun parse(text: String, spec: ParamSpec, list: List<ListEntry>, now: LocalDateTime): SlotValue? {
        val t = text.trim().trimEnd('.', '?', '!', ',').trim()
        if (t.isEmpty()) return null
        return value(t, spec, list, now)
            ?: withoutEcho(t, spec.ask?.he)?.let { value(it, spec, list, now) }
    }

    /** [text] without the words it repeats from [question] ("לחודש" after "בחודש?"); null when none are left out. */
    private fun withoutEcho(text: String, question: String?): String? {
        val asked = question?.let(::words).orEmpty().flatMap(::readings).toSet()
        val words = words(text)
        val kept = words.filter { word -> readings(word).none { it in asked } }
        return kept.takeIf { it.isNotEmpty() && it.size < words.size }?.joinToString(" ")
    }

    private fun words(text: String): List<String> =
        ParamValues.normalizeText(text).split(' ').filter { it.isNotEmpty() }

    /** [word] and its readings without one or two of the prefixes ו, ב, ל and ה ("לחודש" → "חודש"). */
    private fun readings(word: String): List<String> {
        val bare = word.trim('?', '.', ',', '!')
        val one = bare.takeIf { it.length > 2 && it[0] in ECHO_PREFIXES }?.drop(1)
        val two = one?.takeIf { it.length > 2 && it[0] in ECHO_PREFIXES }?.drop(1)
        return listOfNotNull(bare, one, two)
    }

    private fun value(t: String, spec: ParamSpec, list: List<ListEntry>, now: LocalDateTime): SlotValue? {
        val type = spec.type.slotType
        return when (type) {
            SlotType.TEXT, SlotType.URL, SlotType.EXPRESSION -> SlotValue.Text(t)

            SlotType.PHONE -> t.takeIf { it.count(Char::isDigit) >= 3 }?.let { SlotValue.Text(it) }

            SlotType.CONTACT, SlotType.APP, SlotType.PLACE, SlotType.LIST ->
                SlotValue.Entity(type, t.removePrefix("ל-").trim(), t)

            SlotType.NUMBER -> number(t)?.let { SlotValue.Number(it, t) }

            SlotType.PERCENT -> (HebrewNumbers.parsePercent(t) ?: number(t.removeSuffix("%").trim()))
                ?.let { SlotValue.Number(it, t) }

            SlotType.INTEGER -> integer(t)?.let { SlotValue.Number(it, t) }

            SlotType.DURATION -> duration(t)?.let { SlotValue.Duration(it, t) }

            SlotType.TIME -> time(t, now, prefer(spec))?.let { SlotValue.Time(it, t) }

            SlotType.DATE -> date(t, now)?.let { SlotValue.Date(it, t) }

            SlotType.DATETIME -> HebrewDateTimes.parseSaid(t, now, prefer(spec))?.value(t, spec.asSaid)
                ?: ParamValues.parseDateTime(t, now)?.let { SlotValue.DateTime(it, t) }

            SlotType.BOOLEAN -> when {
                Words.isYes(t) -> SlotValue.Bool(true, t)
                Words.isNo(t) -> SlotValue.Bool(false, t)
                else -> null
            }

            SlotType.ENUM -> enumValue(t, list)?.let { SlotValue.Enum(it, t) }

            // The question already says the request repeats: one day is every week on that day.
            SlotType.WEEKDAYS -> HebrewWeekdays.parse(t, oneDay = true)?.let { SlotValue.Weekdays(it, t) }
        }
    }

    private fun prefer(spec: ParamSpec): TimePreference = spec.prefer?.preference ?: TimePreference.FUTURE

    private fun number(text: String): Double? =
        text.replace(",", "").toDoubleOrNull() ?: HebrewNumbers.parse(text) ?: numbers(text)

    /** A whole number, also after ב, ל or ה ("ב-10", "בעשרה"), or a position said as an ordinal ("בעשירי"). */
    private fun integer(text: String): Double? =
        (number(text) ?: withoutPrefix(text)?.let(::number) ?: HebrewNumbers.ordinal(text)?.toDouble())
            ?.takeIf { it == Math.rint(it) }

    /** [text] without a leading ב, ל or ה, and the maqaf after it; null when it does not start with one. */
    private fun withoutPrefix(text: String): String? =
        text.takeIf { it.length > 1 && it[0] in PREFIXES }?.drop(1)?.removePrefix("-")?.trim()?.ifEmpty { null }

    private fun time(text: String, now: LocalDateTime, prefer: TimePreference): LocalTime? =
        ParamValues.parseTime(text) ?: HebrewTimes.parse(text, now, prefer)

    private fun date(text: String, now: LocalDateTime): LocalDate? = when (ParamValues.normalizeText(text)) {
        "היום" -> now.toLocalDate()
        "מחר" -> now.toLocalDate().plusDays(1)
        "מחרתיים" -> now.toLocalDate().plusDays(2)
        else -> HebrewDates.parse(text, now.toLocalDate()) ?: ParamValues.parseDate(text, now)
    }

    private fun duration(text: String): Long? {
        HebrewDurations.parse(text)?.let { return it }
        val words = text.split(' ').filter { it.isNotBlank() }
        val unit = words.lastOrNull()?.let { word -> UNITS.entries.firstOrNull { word.startsWith(it.key) }?.value }
        val amount = if (unit != null && words.size > 1) number(words.dropLast(1).joinToString(" ")) else null
        return when {
            unit != null && amount != null -> (amount * unit).toLong()
            unit != null -> unit
            else -> number(text)?.let { (it * 60).toLong() }
        }
    }

    private fun enumValue(text: String, list: List<ListEntry>): String? {
        val key = ParamValues.normalizeText(text)
        val stripped = key.removePrefix("ה").removePrefix("ל").removePrefix("ב")
        return list.firstOrNull { entry ->
            entry.id == text.trim() || entry.synonyms.any {
                val synonym = ParamValues.normalizeText(it)
                synonym == key || synonym == stripped
            }
        }?.id
    }

    private companion object {
        /** Seconds per unit word; a bare number is minutes. */
        val UNITS = linkedMapOf("שני" to 1L, "דק" to 60L, "שע" to 3600L, "יו" to 86_400L, "ימ" to 86_400L)

        /** Prefixes a number can follow in a reply ("ב-10", "ל-5", "ה-3"). */
        const val PREFIXES = "בלה"

        /** Prefixes left out when a word of the reply is compared with the question's. */
        const val ECHO_PREFIXES = "ובלה"
    }
}

/** Short answers in dialogs. */
internal object Words {
    private val YES =
        setOf("כן", "כן בבקשה", "בטח", "אישור", "מאשר", "מאשרת", "נכון", "יאללה", "סבבה", "אוקיי", "ok", "yes")
    private val NO = setOf("לא", "לא תודה", "לא צריך", "no")

    /** Said after an answer, about it: never an undo, and "בטל" right after one still undoes the action before it. */
    private val THANKS = setOf(
        "תודה", "תודה רבה", "תודה לך", "תודה רבה לך", "לא תודה", "לא צריך", "סבבה", "אחלה", "יופי", "מעולה",
    )
    private val CANCEL =
        setOf("בטל", "תבטל", "תבטלי", "תבטלו", "ביטול", "עזוב", "עזבי", "עזבו", "לא משנה", "די", "cancel")
    private val ORDINALS = listOf(
        setOf("הראשון", "הראשונה", "ראשון", "ראשונה", "1"),
        setOf("השני", "השנייה", "השניה", "שני", "שנייה", "שניה", "2"),
        setOf("השלישי", "השלישית", "שלישי", "שלישית", "3"),
        setOf("הרביעי", "הרביעית", "רביעי", "רביעית", "4"),
        setOf("החמישי", "החמישית", "חמישי", "חמישית", "5"),
    )

    /** No to all that was offered: "לחייג לאחת מהן?" */
    private val NONE = NO + setOf("לא עכשיו", "אף אחת", "אף אחד", "לאף אחת", "לאף אחד", "לא משנה")

    private fun key(text: String): String = ParamValues.normalizeText(text).trimEnd('.', '!', '?', ',').trim()

    /** The last of several things that are asked for one after the other. */
    private val ENOUGH = NONE + setOf(
        "זהו", "זהו זה", "וזהו", "זה הכול", "זה הכל", "וזה הכול", "וזה הכל", "סיימתי", "סיימנו", "גמרתי", "גמרנו",
        "מספיק", "די", "זהו תודה", "תודה", "אין עוד", "לא עוד",
    )
    private val THEN_ENOUGH = listOf("וזהו", "זהו", "וזה הכול", "וזה הכל", "זה הכול", "זה הכל")

    /** Beside a no, only that it may be more later: "בינתיים לא", "זהו לעכשיו". */
    private val FOR_NOW = setOf("בינתיים", "כרגע", "עכשיו", "לעכשיו", "להיום")

    /** [key] without [FOR_NOW], but when there is nothing else in it. */
    private fun no(text: String): String {
        val words = key(text).replace(",", "").split(' ')
        return words.filterNot { it in FOR_NOW }.ifEmpty { words }.joinToString(" ")
    }

    /** Words that start a question. */
    val QUESTIONS = setOf("מה", "מתי", "איפה", "כמה", "איך", "מי", "האם", "למה", "לאן", "איזה", "איזו")

    fun isEnough(text: String): Boolean = no(text) in ENOUGH

    /** What is said before "זהו" at the end of [text]: "חלב, לחם" of "חלב, לחם וזהו". Null when it does not end so. */
    fun beforeEnough(text: String): String? {
        val whole = text.trim().trimEnd('.', '!', ',')
        val said = FOR_NOW.firstOrNull { whole.endsWith(" $it") }?.let { whole.removeSuffix(" $it") } ?: whole
        val end = THEN_ENOUGH.firstOrNull { said.endsWith(" $it") } ?: return null
        return said.removeSuffix(end).trim().trimEnd(',', '.').ifEmpty { null }
    }

    fun isYes(text: String): Boolean = key(text) in YES

    fun isNo(text: String): Boolean = no(text) in NO

    fun isNone(text: String): Boolean = no(text) in NONE

    fun isThanks(text: String): Boolean = key(text) in THANKS

    fun isCancel(text: String): Boolean = key(text) in CANCEL

    fun ordinal(text: String): Int? = ORDINALS.indexOfFirst { key(text) in it }.takeIf { it >= 0 }
}

/** The engine's own Hebrew texts. Gender-neutral: first-person past for the assistant, plural for the user. */
internal object Texts {
    const val EMPTY = "לא שמעתי בקשה."
    const val NOT_UNDERSTOOD = "לא הבנתי את הבקשה. אפשר לנסח אותה אחרת, או לבקש \"עזרה\"."
    const val PARTS_MISSING = "לא הבנתי את כל חלקי הבקשה. אפשר לבקש כל חלק בנפרד."
    const val CANCELLED = "בסדר, ביטלתי."
    const val NOT_DONE = "בסדר, לא עשיתי כלום."
    const val OK = "בסדר."
    const val DONE = "בוצע."
    const val FAILED = "לא הצלחתי לבצע את הבקשה."
    const val EXPIRED = "הבקשה כבר לא בתוקף. אפשר לבקש שוב."
    private const val CANCEL_NAME = "ביטול "
    private const val DELETE_NAME = "מחיקת "
    const val RETRY = "לא הבנתי."
    const val WHICH_ROW = "איזה מהם? אפשר לומר שם, או \"הראשון\"."
    const val NOTHING_TO_UNDO = "אין פעולה שאפשר לבטל."
    const val UNDO_AFTER_WAIT = "לא עשיתי כלום, כי צריך לומר מה להחזיר אחרי ההמתנה. " +
        "למשל: תעבירו לשקט ובעוד שעה תחזירו את הצלצול."
    const val UNDO_FAILED = "לא הצלחתי לבטל את הפעולה."
    const val ASKING_EACH_TIME = "בסדר, אשאל בכל פעם."
    const val CORRECTED = "תיקנתי. "
    const val CORRECTION_UNCLEAR = "לא הבנתי מה לתקן. אפשר לומר למשל \"לא, בתשע\", או לבקש מחדש."
    const val CANNOT_CORRECT = "את הפעולה הזו אי אפשר לתקן. אפשר לבקש מחדש."

    /** The answer to whether something is so: "כן, הטלפון מחובר לוויפי.". */
    fun whether(holds: Boolean, text: String?): String = when {
        !holds -> "לא."
        text == null -> "כן."
        else -> "כן, $text."
    }

    const val CONDITION_NOT_MET = "התנאי לא התקיים, ולכן לא עשיתי כלום."
    const val CONDITION_FAILED = "לא הצלחתי לבדוק את התנאי, ולכן לא עשיתי כלום."
    const val CONDITION_NEVER = "לא הצלחתי להבין איך לבדוק את התנאי, ולכן לא שמרתי את האוטומציה."
    const val AUTOMATION_TITLE = "אוטומציה חדשה"
    const val SAVE_AUTOMATION = "לשמור אוטומציה? "
    const val COMMAND_TITLE = "פקודה חדשה"
    const val SAVE_COMMAND = "לשמור פקודה? "
    const val SEQUENCE_TITLE = "כמה פעולות"
    const val AUTOMATION_SAVED = "שמרתי את האוטומציה."
    const val TWO_TITLE = "שתי אוטומציות"
    const val TWO_SAVED = "שמרתי את שתי האוטומציות."
    const val ONE_SAVED = "שמרתי רק את הראשונה. את השנייה לא הצלחתי."

    fun saveTwo(first: String, second: String): String = "לשמור שתי אוטומציות? הראשונה $first. השנייה $second"
    const val AUTOMATION_FAILED = "לא הצלחתי לשמור את האוטומציה."
    const val NO_AUTOMATIONS = "עוד אי אפשר לשמור אוטומציות בגרסה הזו."

    /** An automation built by hand with no step (U18). */
    const val NO_STEPS = "חסר מה לעשות."

    /** A part of an automation built by hand that lacks a value it needs. */
    const val VALUE_MISSING = "חסר ערך באחד החלקים."

    /** An automation without a trigger: it runs when tapped or asked for. */
    const val NO_TRIGGER = "רק בנגיעה או בבקשה"

    const val NO_END = "אי אפשר לדעת מתי זה נגמר, ולכן אין מתי להחזיר. אפשר לבקש את זה בלי \"ותחזיר\"."
    const val NOTHING_TO_PUT_BACK = "אין כאן משהו שאפשר להחזיר למה שהיה. אפשר לבקש את זה בלי \"ותחזיר\"."

    /** After what an automation does: ", וכשיוצאים מהעבודה להחזיר למה שהיה". */
    fun putBack(end: String): String = ", ו$end להחזיר למה שהיה"

    /** After what an automation does, when it asks each time before it does it. */
    const val ASKED_FIRST = ", רק אחרי אישור"

    const val AUTOMATION_NEVER = "לא מצאתי מתי האוטומציה תופעל: אולי הזמן שלה כבר עבר."
    const val LOCKED = "הטלפון נעול. לבקשה הזו צריך קודם לפתוח את הנעילה."

    fun didYouMean(summary: String): String = "התכוונתם לזה: $summary?"

    fun commandSaved(phrase: String): String = "שמרתי את הפקודה. אפשר לנסות: \"$phrase\"."

    /** What was understood of a request and the part that was not (U12): "…, אבל לא את "לעשרים דקות". לעשות בלי זה?" */
    fun partly(summary: String, unparsed: List<String>): String = understood(summary, unparsed) + " לעשות בלי זה?"

    /** An automation that says when it holds in words that no condition says: "…, אבל לא את "מחר". לשמור בלי זה?" */
    fun savePartly(summary: String, leftOut: List<String>): String = understood(summary, leftOut) + " לשמור בלי זה?"

    private fun understood(summary: String, but: List<String>): String =
        "הבנתי: $summary, אבל לא את " + but.joinToString(" ואת ") { "\"$it\"" } + "."

    /** What was not understood of an automation, after the question whether to save it; nothing when all was. */
    fun leftOut(unparsed: List<String>): String = if (unparsed.isEmpty()) {
        ""
    } else {
        ". לא הבנתי את " + unparsed.joinToString(" ואת ") { "\"$it\"" }
    }

    /** To undo a cancellation is to bring back: "ביטלתי: ביטול תזכורת" can be read either way. */
    fun undone(label: String): String = when {
        label.startsWith(CANCEL_NAME) -> "החזרתי את מה שבוטל: ${label.removePrefix(CANCEL_NAME)}."
        label.startsWith(DELETE_NAME) -> "החזרתי את מה שנמחק: ${label.removePrefix(DELETE_NAME)}."
        else -> "ביטלתי: $label."
    }

    fun askUndo(label: String): String = "הפעולה האחרונה שאפשר לבטל: $label. לבטל אותה?"

    fun kept(answer: String): String = "מעכשיו תמיד $answer."

    fun confirm(summary: String): String = "$summary. לבצע?"

    /** An action, [label], with the [answer] to what it asked: "הודעה לאמא (יצאתי)". */
    fun answered(label: String, answer: String): String = if (label.isBlank()) answer else "$label ($answer)"

    fun question(type: SlotType): String = when (type) {
        SlotType.TIME -> "לאיזו שעה?"
        SlotType.DATE -> "באיזה תאריך?"
        SlotType.DATETIME -> "מתי?"
        SlotType.DURATION -> "לכמה זמן?"
        SlotType.CONTACT -> "למי?"
        SlotType.APP -> "איזו אפליקציה?"
        SlotType.PLACE -> "לאן?"
        SlotType.LIST -> "לאיזו רשימה?"
        SlotType.PHONE -> "לאיזה מספר?"
        SlotType.NUMBER, SlotType.INTEGER, SlotType.PERCENT -> "כמה?"
        SlotType.BOOLEAN -> "כן או לא?"
        SlotType.ENUM -> "מה לבחור?"
        SlotType.WEEKDAYS -> "באילו ימים?"
        SlotType.URL -> "איזו כתובת?"
        SlotType.TEXT -> "מה התוכן?"
        SlotType.EXPRESSION -> "מה לחשב?"
    }

    fun missing(missing: MissingCapability?): String? = when (missing?.kind) {
        null -> null
        MissingCapability.Kind.APPS, MissingCapability.Kind.ANY_APP -> "האפליקציה שצריך לזה לא מותקנת."
        MissingCapability.Kind.PERMISSIONS -> "חסרה הרשאה כדי לעשות את זה."
        MissingCapability.Kind.SDK -> "גרסת האנדרואיד במכשיר לא תומכת בזה."
        MissingCapability.Kind.BUILTINS -> "הגרסה הזו של העוזר לא תומכת בזה."
    }
}

/** Hebrew summaries of interpretations and plans, for confirmations, choices and cards. */
internal class Summaries(private val registry: SkillRegistry) {
    fun toolName(toolId: String): String = registry.tool(toolId)?.tool?.name?.text?.ifEmpty { null } ?: toolId

    /**
     * `תזכורת חדשה: לקנות חלב, מחר ב-08:00`. An action said without any value says the choice it makes by itself, for
     * its name may name them all: "תשתיק את הטלפון" is `מצב שקט, רטט וצלצול: שקט`.
     */
    fun interpretation(interpretation: Interpretation, now: LocalDateTime): String {
        val tool = registry.tool(interpretation.toolId)?.tool
        val values = interpretation.params.entries
            .sortedBy { (name, _) -> tool?.params?.keys?.indexOf(name) ?: 0 }
            .map { (name, value) -> value(interpretation.toolId, name, value, now) }
            .filter { it.isNotBlank() }
            .ifEmpty { listOfNotNull(tool?.let { byDefault(interpretation.toolId, it) }) }
        val name = toolName(interpretation.toolId)
        return if (values.isEmpty()) name else "$name: ${values.joinToString(", ")}"
    }

    private fun byDefault(toolId: String, tool: Tool): String? {
        if (tool.kind != ToolKind.ACTION) return null
        val (param, spec) = tool.params.entries.firstOrNull {
            it.value.type == ParamType.ENUM &&
                it.value.default != null
        }
            ?: return null
        val id = (spec.default as? JsonPrimitive)?.content
        return registry.listEntries(toolId, param)?.firstOrNull { it.id == id }?.synonyms?.firstOrNull()
    }

    /** What was said for each param, by its name, in the words of [interpretation]. */
    fun values(interpretation: Interpretation, now: LocalDateTime): Map<String, String> =
        interpretation.params.mapValues { (name, value) -> value(interpretation.toolId, name, value, now) }

    /** `ביטול אירוע ביומן: ישיבת צוות, מחר ב-10:00`, of what the tool found; null when it did not say. */
    fun found(toolId: String, data: Map<String, Any?>): String? {
        val said = listOf("title", "when").mapNotNull { data[it]?.let(Values::text)?.ifBlank { null } }
        return if (said.isEmpty()) null else "${toolName(toolId)}: ${said.joinToString(", ")}"
    }

    /** `תזכורת חדשה (לקנות חלב, מחר ב-08:00)`: what an action was, for "ביטלתי: …". */
    fun named(interpretation: Interpretation, now: LocalDateTime): String {
        val summary = interpretation(interpretation, now)
        val name = toolName(interpretation.toolId)
        return if (summary == name) name else "$name (${summary.removePrefix("$name: ")})"
    }

    fun namedSequence(compound: CompoundInterpretation, now: LocalDateTime): String =
        inTurn(compound.steps, now) { named(it, now) }

    fun sequence(compound: CompoundInterpretation, now: LocalDateTime): String =
        inTurn(compound.steps, now) { interpretation(it, now) }

    /**
     * [steps] one after the other; what is put back after a wait is said as one: "מצב שקט: שקט, ואחרי 20 דקות להחזיר למה
     * שהיה", "…, עד שש בבוקר, ואז להחזיר למה שהיה".
     */
    private fun inTurn(steps: List<Interpretation>, now: LocalDateTime, say: (Interpretation) -> String): String =
        buildString {
            for ((i, step) in steps.withIndex()) {
                val wait = steps.getOrNull(i - 1)?.takeIf { it.toolId == WAIT_TOOL }
                when {
                    step.toolId == WAIT_TOOL && steps.getOrNull(i + 1)?.toolId == RESTORE -> continue

                    step.toolId == RESTORE && wait != null -> {
                        val (name, value) = wait.params.entries.firstOrNull() ?: continue
                        // "עד השקיעה", of a zman that is kept as "בשקיעה".
                        val said = value(WAIT_TOOL, name, value, now)
                            .let { if (value is SlotValue.Text && ZmanTimes.areIn(it)) it.removePrefix("ב") else it }
                        append(if (value is SlotValue.Duration) ", ואחרי $said להחזיר" else ", עד $said, ואז להחזיר")
                        append(" למה שהיה")
                    }

                    else -> append(if (i == 0) "" else ", ואז ").append(say(step))
                }
            }
        }

    /**
     * The automation in words, in parts; the save question asks about its [AutomationText.title], "כל יום ב-07:00, רק
     * בסופי שבוע: פנס: תדליק". [trigger] is the trigger's dry-run answer: its `text` says when it fires and `nextText` when it fires next. A
     * trigger that runs once says that and, when [next], when ("פעם אחת, בהדלקת הנרות (ביום שישי ב-15:57)"); one that
     * repeats says "בכל פעם" unless its text already does ("כל יום ב-07:00"), or it is a command's (`כשאומרים "לילה
     * טוב"`), which runs whenever it is said. [conditions] are what the conditions say
     * of themselves, in order, null for one that says nothing; a negated one is said with "לא" ("רק בימי חול, לא
     * בלילה"). A trigger or condition without a text is said by its tool's name and values.
     *
     * Without [next] nothing in it depends on [now] ("מחר"): it stays true as long as the automation is kept.
     */
    fun automation(
        plan: Plan,
        compound: CompoundInterpretation,
        now: LocalDateTime,
        trigger: Map<String, Any?> = emptyMap(),
        conditions: List<String?> = emptyList(),
        next: Boolean = true,
    ): AutomationText {
        val text = trigger["text"]?.let { Values.text(it) }?.ifBlank { null }
        val nextText = trigger["nextText"]?.let { Values.text(it) }?.ifBlank { null }?.takeIf { next }
        val repeats = !plan.options.repeat.single
        val fires = buildString {
            when {
                text == null -> {
                    if (repeats) append("בכל פעם, ")
                    compound.trigger?.let { append("כאשר ").append(interpretation(it, now)) }
                }

                repeats -> append(if (recurs(text) || trigger["watch"] == Commands.WATCH) text else every(text))

                nextText == null || nextText == text -> append(once(text))

                // "מחר ב-07:00" says all of "ב-07:00".
                recurs(text) || nextText.endsWith(" $text") -> append("פעם אחת, ").append(nextText)

                else -> append("פעם אחת, ").append(text).append(" (").append(nextText).append(")")
            }
        }
        val said = compound.conditions.indices.filter { conditions.getOrNull(it) != null }
        val (not, only) = said.partition { compound.conditions[it].negated }
        val unsaid = compound.conditions.filterIndexed { i, _ -> conditions.getOrNull(i) == null }
        val checks = buildList {
            conditions(only.map { conditions[it].orEmpty() }, not.map { conditions[it].orEmpty() })?.let(::add)
            if (unsaid.isNotEmpty()) {
                add("אם " + unsaid.joinToString(" וגם ") { (if (it.negated) "לא " else "") + interpretation(it, now) })
            }
        }
        return AutomationText(
            trigger = fires,
            conditions = checks.joinToString(", ").ifEmpty { null },
            steps = sequence(compound, now),
            triggerTool = plan.trigger?.call ?: compound.trigger?.toolId,
        )
    }

    /**
     * What a plan's conditions say together, each [said] as it says itself: "רק בזמן טעינה וגם בלילה, לא בשבת". Null
     * without any.
     */
    fun conditions(root: ConditionNode?, said: (PlanCall) -> String): String? {
        fun text(node: ConditionNode): String = when (node) {
            is ConditionNode.Call -> said(node.call)
            is ConditionNode.Not -> text(node.item)
            is ConditionNode.All -> node.items.joinToString(" וגם ", transform = ::text)
            is ConditionNode.AnyOf -> node.items.joinToString(" או ", transform = ::text)
        }
        val (not, only) = root.parts().partition { it is ConditionNode.Not }
        return conditions(only.map(::text), not.map(::text))
    }

    /** "רק בזמן טעינה וגם בלילה, לא בשבת": what has to hold, and what must not. */
    private fun conditions(only: List<String>, not: List<String>): String? = listOfNotNull(
        only.takeIf { it.isNotEmpty() }?.joinToString(" וגם ", prefix = "רק "),
        not.takeIf { it.isNotEmpty() }?.joinToString(" ולא ", prefix = "לא "),
    ).joinToString(", ").ifEmpty { null }

    /** Whether a trigger's text already says that it comes again: "כל יום ב-07:00", "בימי חול ב-07:00". */
    private fun recurs(text: String): Boolean = RECURRING.any { text.startsWith(it) }

    /** "בכל פעם שמחברים אוזניות" for an event's "כשמחברים אוזניות", "בכל פעם, ב-07:00" for a time. */
    private fun every(text: String): String =
        if (text.startsWith(WHEN)) "בכל פעם ש" + text.removePrefix(WHEN) else "בכל פעם, $text"

    /** "בפעם הבאה שמחברים אוזניות" for an event, "פעם אחת, ב-07:00" for a time. */
    fun once(text: String): String =
        if (text.startsWith(WHEN)) "בפעם הבאה ש" + text.removePrefix(WHEN) else "פעם אחת, $text"

    fun card(toolId: String, body: String?): ResultCard = ResultCard(toolName(toolId), body, toolId, icon(toolId))

    fun resultCard(plan: Plan, report: RunReport, say: String): ResultCard {
        val toolId = plan.steps.last().call
        // A tool that runs steps says what they found together; its last step alone ("הסוללה ב-80%") is not a detail.
        val composed = registry.tool(toolId)?.tool?.run?.steps != null
        val last = report.steps.lastOrNull { it.status == StepStatus.OK }.takeUnless { composed }
        val detail = last?.data?.let { data -> DETAIL_KEYS.firstNotNullOfOrNull { data[it]?.toString() } }
        val actions = if (report.undoable) listOf("ביטול") else emptyList()
        return ResultCard(
            title = toolName(toolId),
            body = detail?.takeIf { it != say } ?: say,
            toolId = toolId,
            icon = icon(toolId),
            actions = actions,
            done = plan.steps.any { step ->
                registry.tool(step.call)?.tool?.kind == ToolKind.ACTION &&
                    // "עוד לא שמורים מניינים" is an answer, though what was asked for is an action.
                    report.steps.none { it.id == step.id && it.data["nothing"] == true }
            },
            data = report.steps.lastOrNull { it.status == StepStatus.OK }?.data.orEmpty(),
        )
    }

    /** The icon of [toolId]'s category, or of the nearest parent category that has one. */
    fun icon(toolId: String): String? {
        val category = registry.tool(toolId)?.category ?: return null
        return registry.categories.lineage(category).firstNotNullOfOrNull { it.icon }
    }

    private fun value(toolId: String, param: String, value: SlotValue, now: LocalDateTime): String = when (value) {
        is SlotValue.Text -> value.value

        is SlotValue.Entity -> value.query

        is SlotValue.Number -> Values.text(value.value)

        is SlotValue.Duration -> HebrewText.duration(value.seconds)

        is SlotValue.Time -> Values.hm(value.time)

        is SlotValue.Date -> HebrewText.relativeDay(value.date, now.toLocalDate())

        is SlotValue.DateTime -> if (value.dayOnly) {
            HebrewText.relativeDay(value.dateTime.toLocalDate(), now.toLocalDate())
        } else {
            HebrewText.dateTime(value.dateTime, now)
        }

        is SlotValue.Weekdays -> HebrewText.everyDays(value.days.map(ParamValues::weekdayNumber).toSet())

        is SlotValue.Bool -> if (value.value) "כן" else "לא"

        is SlotValue.Enum -> registry.listEntries(toolId, param)?.firstOrNull { it.id == value.id }
            ?.synonyms?.firstOrNull() ?: value.id
    }

    private companion object {
        val DETAIL_KEYS = listOf("summary", "text", "hebrew", "time")
        val RECURRING = listOf("כל ", "בכל ", "בימי ", "בסופי ")

        /** How a device trigger's text starts ("כשמחברים אוזניות"). */
        const val WHEN = "כש"
    }
}

/** Free values take any words, so a correction tries them last, and only when the tool has one. */
private val SlotType.takesAnyWords: Boolean
    get() = this == SlotType.TEXT || this == SlotType.EXPRESSION || this == SlotType.URL || this == SlotType.CONTACT ||
        this == SlotType.APP || this == SlotType.PLACE || this == SlotType.LIST

/** Tools that are asked about with what they find, by a dry run of theirs: "ישיבת צוות, מחר ב-10:00", and not "מחר". */
private val FOUND_FIRST = setOf("calendar.cancel")

/** The step that waits before the ones after it (ADR-0027). */
private const val WAIT_TOOL = "steps.wait"

/** What [WAIT_TOOL] is asked with, and its param of how long. */
private const val WAIT_VERB = "תחכה"
private const val WAIT_FOR = "duration"

/** The step that puts back what the steps before it changed. */
private const val RESTORE = "steps.restore"

/** The builtin of what is so for a while, and then is put back by itself: `quiet.hold`, `setting.hold`. */
private const val HOLD = "change.hold"
