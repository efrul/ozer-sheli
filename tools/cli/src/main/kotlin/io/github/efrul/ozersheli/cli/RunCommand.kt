package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PlaceZmanim
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.engine.DefaultAssistantEngine
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.ExtraValue
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.Understood
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.CanonicalJson
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.io.path.readLines

/**
 * `ozer run`: what the recognizer understands, the plan, and what the
 * assistant would do and say, in a dry run ([DryRun]). A request that needs confirmation is shown, then confirmed.
 * Each `--reply` is said next, in the same conversation: an answer to the assistant's question, or a new request.
 */
class RunCommand(private val env: CommandEnv) {
    private val console = env.console

    fun run(): Int {
        env.args.value("requests")?.let { return runAll(env.workspace.path(it)) }
        val text = env.args.positionals.joinToString(" ").trim()
        if (text.isEmpty()) throw UsageException("run needs the text of a request")
        val now = env.args.value("now")?.let(::parseNow) ?: LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        val alternatives = env.args.values("alt")
        val replies = env.args.values("reply").map { it.trim() }
        if (replies.any { it.isEmpty() }) throw UsageException("--reply needs the text of a reply")
        val project = env.project
        val config = NluConfig()
        val registry = project.registry(project.installedPacks(), project.categories()?.tree, project.lexicon())
        val recognizer = project.recognizer(registry, config)

        val apps = project.installedApps()
        val known = project.knownNames()
        val zmanim = PlaceZmanim(ZmanimPlaces.JERUSALEM, ZoneId.systemDefault())
        val context = RecognitionContext(now, maxResults = MAX_RESULTS, apps = apps, known = known, zmanim = zmanim)
        val interpretations = recognizer.recognize(text, context).sortedByDescending { it.score }
        val compound = recognizer.recognizeCompound(text, context)
        val learned = project.learned()

        val recorder = DryRun.Recorder()
        val engine = engine(recognizer, registry, config, recorder, now, apps, known, learned)
        val turns = runBlocking {
            suspend fun say(request: Request): List<Response> {
                val response = engine.handle(request)
                val confirmed = (response as? Response.NeedsConfirmation)?.let { engine.confirm(it.token) }
                return listOfNotNull(response, confirmed)
            }
            val first = say(Request(text, alternatives, now = now))
            val next = replies.map { reply -> Turn(reply, say(Request(reply, now = now))) }
            listOf(Turn(text, first)) + next
        }
        val run = Outcome(text, now, alternatives, interpretations, compound, learned?.guess(text), recorder, turns)
        if (env.args.flag("json")) {
            console.out.println(PRETTY.encodeToString(JsonElement.serializer(), run.toJson()))
        } else {
            print(run)
        }
        return ExitCode.OK
    }

    /** An engine that only shows what it would do, with everything that the options of the command give it. */
    private fun engine(
        recognizer: Recognizer,
        registry: SkillRegistry,
        config: NluConfig,
        recorder: DryRun.Recorder,
        now: LocalDateTime,
        apps: InstalledApps,
        known: Map<String, InstalledApps>,
        learned: ToolGuesser?,
    ): DefaultAssistantEngine {
        val zone = ZoneId.systemDefault()
        return DefaultAssistantEngine(
            recognizer,
            registry,
            PureBuiltins.all(numbers = env.wiring.numbers) + DryRun.platformBuiltins(),
            DryRun.launcher,
            clock = Clock.fixed(now.atZone(zone).toInstant(), zone),
            config = config,
            options = PureBuiltins.engineOptions(
                EngineOptions(
                    dryRun = true,
                    listener = recorder,
                    automations = recorder,
                    entities = DryRun.entities,
                    apps = { apps },
                    known = { known },
                    guesser = learned,
                ),
            ),
        )
    }

    /**
     * `--requests FILE`: every line of the file is a conversation of its own, a request and what is said after it, with
     * tabs between them. One line for each comes out: the request, and in short what the assistant does with each part.
     */
    private fun runAll(file: Path): Int {
        val now = env.args.value("now")?.let(::parseNow) ?: LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        val project = env.project
        val config = NluConfig()
        val registry = project.registry(project.installedPacks(), project.categories()?.tree, project.lexicon())
        val recognizer = project.recognizer(registry, config)
        val apps = project.installedApps()
        val known = project.knownNames()
        val learned = project.learned()
        val lines = try {
            file.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        } catch (e: IOException) {
            throw CliFailure("cannot read $file: ${e.message}")
        }
        runBlocking {
            for (line in lines) {
                val recorder = DryRun.Recorder()
                val engine = engine(recognizer, registry, config, recorder, now, apps, known, learned)
                val said = line.split('\t').map { it.trim() }.filter { it.isNotEmpty() }
                val done = said.map { text ->
                    val before = recorder.plans.size
                    inShort(
                        engine.handle(Request(text, now = now)),
                        recorder.plans.drop(before),
                        engine.lastUnderstood(),
                    )
                }
                console.out.println((listOf(line.replace('\t', '|')) + done).joinToString("\t"))
            }
        }
        return ExitCode.OK
    }

    /** What the assistant does, in a few words: `does alarm.set {"time":"07:00"}`, `offers alarm.set, timer.set`. */
    private fun inShort(response: Response, plans: List<Plan>, understood: Understood?): String = when (response) {
        is Response.Done -> if (plans.isEmpty()) {
            "says ${response.say}"
        } else {
            "does " + plans.flatMap { it.steps }.joinToString(", then ") {
                "${it.call} ${CanonicalJson.encode(Values.toJson(it.args))}"
            }
        }

        is Response.NeedsInput -> "asks ${understood?.toolId}.${response.param} (${understood?.summary})"

        is Response.NeedsConfirmation -> "confirms ${understood?.toolId}: ${response.summary.replace('\n', ' ')}"

        is Response.DidYouMean -> "offers " + response.options.joinToString(", ") { "${it.toolId} (${it.label})" }

        is Response.NotUnderstood -> "not understood"

        is Response.Failed -> "fails ${plans.flatMap { it.steps }.joinToString { it.call }} (${response.reason})"
    }

    private fun parseNow(text: String): LocalDateTime = try {
        if ('T' in text) LocalDateTime.parse(text) else LocalDate.parse(text).atTime(NOON)
    } catch (_: DateTimeParseException) {
        throw UsageException("--now must be a date and time like 2026-12-16T08:00, or a date like 2026-12-16")
    }

    private fun print(run: Outcome) {
        val out = console.out
        val alternatives = if (run.alternatives.isEmpty()) {
            ""
        } else {
            " (also heard: ${run.alternatives.joinToString(
                " | ",
            )})"
        }
        out.println("Request: ${run.text}$alternatives")
        out.println("Time:    ${run.now}")
        out.println()
        out.println("Understood:")
        if (run.interpretations.isEmpty()) out.println("  nothing")
        run.interpretations.forEachIndexed { i, it -> out.println("  ${i + 1}. ${describe(it)}") }
        run.compound?.let { out.println("  compound: ${describe(it)}") }
        run.guess?.let { out.println("  learned layer: ${describe(it)}") }
        run.recorder.plans.forEach { plan ->
            out.println()
            out.println("Plan:")
            PlanJson.encode(plan, pretty = true).lines().forEach { out.println("  $it") }
        }
        if (run.recorder.calls.isNotEmpty() || run.recorder.intents.isNotEmpty() ||
            run.recorder.automations.isNotEmpty()
        ) {
            out.println()
            out.println("Dry run:")
            run.recorder.calls.forEach { call ->
                val note = if (call.pure) "" else "  (platform: not run, sample result)"
                out.println("  builtin ${call.id} ${CanonicalJson.encode(Values.toJson(call.args))}$note")
            }
            run.recorder.intents.forEach { out.println("  intent  [${it.toolId}] ${describe(it.intent)}") }
            run.recorder.automations.forEach { out.println("  automation saved (not really): ${it.steps.size} steps") }
        }
        run.turns.forEachIndexed { index, turn ->
            turn.responses.forEachIndexed { i, response ->
                out.println()
                out.println(
                    when {
                        i > 0 -> "After confirming:"
                        index == 0 -> "Response:"
                        else -> "Reply: ${turn.text}"
                    },
                )
                describe(response).forEach { out.println("  $it") }
            }
        }
    }

    /** What was said, and the assistant's responses to it. */
    private class Turn(val text: String, val responses: List<Response>)

    /** One dry run, for printing. */
    private class Outcome(
        val text: String,
        val now: LocalDateTime,
        val alternatives: List<String>,
        val interpretations: List<Interpretation>,
        val compound: CompoundInterpretation?,
        val guess: Guess?,
        val recorder: DryRun.Recorder,
        val turns: List<Turn>,
    ) {
        fun toJson(): JsonObject = buildJsonObject {
            put("text", text)
            put("now", now.toString())
            put("alternatives", JsonArray(alternatives.map(::JsonPrimitive)))
            put("interpretations", JsonArray(interpretations.map(::interpretationJson)))
            put("compound", compound?.let(::compoundJson) ?: JsonNull)
            guess?.let { put("guess", guessJson(it)) }
            put("plans", JsonArray(recorder.plans.map(PlanJson::toJson)))
            put(
                "calls",
                JsonArray(
                    recorder.calls.map { call ->
                        buildJsonObject {
                            put("builtin", call.id)
                            put("args", Values.toJson(call.args))
                            put("pure", call.pure)
                        }
                    },
                ),
            )
            put("intents", JsonArray(recorder.intents.map { intentJson(it.toolId, it.intent) }))
            put("automations", JsonArray(recorder.automations.map(PlanJson::toJson)))
            put("responses", JsonArray(turns.first().responses.map(::responseJson)))
            put(
                "replies",
                JsonArray(
                    turns.drop(1).map { turn ->
                        buildJsonObject {
                            put("text", turn.text)
                            put("responses", JsonArray(turn.responses.map(::responseJson)))
                        }
                    },
                ),
            )
        }
    }

    companion object {
        private const val MAX_RESULTS = 5
        private const val GUESSES = 3
        private val NOON = java.time.LocalTime.NOON
        private val PRETTY = Json { prettyPrint = true }

        fun describe(interpretation: Interpretation): String {
            val params = ParamValues.toJson(interpretation.params)
            return buildString {
                append(
                    interpretation.toolId,
                ).append(' ').append(String.format(Locale.ROOT, "%.2f", interpretation.score))
                if (params.isNotEmpty()) append(' ').append(CanonicalJson.encode(JsonObject(params)))
                if (interpretation.missing.isNotEmpty()) {
                    append(
                        "  missing: ",
                    ).append(interpretation.missing.joinToString())
                }
                if (interpretation.unparsed.isNotEmpty()) {
                    append("  not understood: ").append(interpretation.unparsed.joinToString { "\"$it\"" })
                }
            }
        }

        fun describe(compound: CompoundInterpretation): String = buildString {
            append(compound.kind.name.lowercase())
            compound.trigger?.let { append(", when ").append(describe(it)) }
            compound.conditions.forEach { append(if (it.negated) ", if not " else ", if ").append(describe(it)) }
            compound.steps.forEach { append(", then ").append(describe(it)) }
            append(" (").append(String.format(Locale.ROOT, "%.2f", compound.score)).append(')')
        }

        fun describe(guess: Guess): String =
            (guess.tools.take(GUESSES).map { it.toolId to it.probability } + ("no tool" to guess.none))
                .joinToString { (tool, probability) -> "$tool ${String.format(Locale.ROOT, "%.2f", probability)}" }

        fun describe(intent: ResolvedIntent): String = buildString {
            append(intent.action)
            intent.data?.let { append(" data=").append(it) }
            intent.packageName?.let { append(" package=").append(it) }
            intent.type?.let { append(" type=").append(it) }
            if (intent.categories.isNotEmpty()) append(" categories=").append(intent.categories.joinToString(","))
            if (intent.extras.isNotEmpty()) {
                append(" extras=").append(
                    CanonicalJson.encode(
                        JsonObject(
                            intent.extras.mapValues {
                                extraJson(it.value)
                            },
                        ),
                    ),
                )
            }
            if (intent.flags.isNotEmpty()) append(" flags=").append(intent.flags.joinToString(","))
            if (intent.target != io.github.efrul.ozersheli.engine.IntentTarget.ACTIVITY) {
                append(" target=").append(intent.target.name.lowercase())
            }
        }

        fun describe(response: Response): List<String> = when (response) {
            is Response.Done -> listOfNotNull(
                "done: ${response.say}",
                response.card?.let { "card: ${card(it)}" },
                "undoable".takeIf { response.undoable },
            ) + response.followUps.map { "follow-up: ${followUp(it)}" }

            is Response.NeedsConfirmation -> listOfNotNull(
                "needs confirmation: ${response.summary}",
                response.card?.let { "card: ${card(it)}" },
            )

            is Response.NeedsInput -> listOfNotNull(
                "needs input for '${response.param}': ${response.question}",
                response.suggestions.takeIf { it.isNotEmpty() }?.let { "suggestions: ${it.joinToString(" | ")}" },
            )

            is Response.DidYouMean -> listOf("did you mean:") +
                response.options.map { "  ${it.label} (${it.toolId})" }

            is Response.NotUnderstood -> listOf("not understood: ${response.say}")

            is Response.Failed -> listOfNotNull("failed: ${response.say}", response.reason?.let { "reason: $it" })
        }

        private fun card(card: ResultCard): String =
            listOfNotNull(card.title, card.body, card.toolId?.let { "[$it]" }).joinToString(" · ")

        /** `להתקשר לאמא [phone.call]`; a prefill shows what opens in the keyboard: `עוד משהו → "להוסיף לרשימת קניות…"`. */
        private fun followUp(followUp: FollowUp): String = buildString {
            append(followUp.label)
            if (followUp.prefill) {
                append(" → \"").append(followUp.text).append("…\"")
            } else if (followUp.text != followUp.label) {
                append(" → \"").append(followUp.text).append('"')
            }
            followUp.toolId?.let { append(" [").append(it).append(']') }
        }

        fun interpretationJson(interpretation: Interpretation): JsonObject = buildJsonObject {
            put("tool", interpretation.toolId)
            put("score", interpretation.score)
            put("source", interpretation.source.name.lowercase())
            put("params", JsonObject(ParamValues.toJson(interpretation.params)))
            put("missing", JsonArray(interpretation.missing.map(::JsonPrimitive)))
            put("unparsed", JsonArray(interpretation.unparsed.map(::JsonPrimitive)))
            interpretation.matchedSentence?.let { put("sentence", it) }
            if (interpretation.negated) put("negated", true)
        }

        fun compoundJson(compound: CompoundInterpretation): JsonObject = buildJsonObject {
            put("kind", compound.kind.name.lowercase())
            put("trigger", compound.trigger?.let(::interpretationJson) ?: JsonNull)
            put("conditions", JsonArray(compound.conditions.map(::interpretationJson)))
            put("steps", JsonArray(compound.steps.map(::interpretationJson)))
            put("repeat", compound.repeat.name.lowercase())
            put("score", compound.score)
        }

        fun guessJson(guess: Guess): JsonObject = buildJsonObject {
            put(
                "tools",
                JsonArray(
                    guess.tools.take(GUESSES).map {
                        buildJsonObject {
                            put("tool", it.toolId)
                            put("probability", it.probability)
                        }
                    },
                ),
            )
            put("none", guess.none)
        }

        fun intentJson(toolId: String, intent: ResolvedIntent): JsonObject = buildJsonObject {
            put("tool", toolId)
            put("action", intent.action)
            intent.data?.let { put("data", it) }
            intent.packageName?.let { put("package", it) }
            intent.type?.let { put("type", it) }
            put("categories", JsonArray(intent.categories.map(::JsonPrimitive)))
            put("extras", JsonObject(intent.extras.mapValues { extraJson(it.value) }))
            put("flags", JsonArray(intent.flags.map(::JsonPrimitive)))
            put("target", intent.target.name.lowercase())
        }

        private fun extraJson(value: ExtraValue): JsonElement = when (value) {
            is ExtraValue.Str -> JsonPrimitive(value.value)
            is ExtraValue.IntV -> JsonPrimitive(value.value)
            is ExtraValue.LongV -> JsonPrimitive(value.value)
            is ExtraValue.Bool -> JsonPrimitive(value.value)
            is ExtraValue.DoubleV -> JsonPrimitive(value.value)
            is ExtraValue.StrList -> buildJsonArray { value.value.forEach { add(JsonPrimitive(it)) } }
            is ExtraValue.IntList -> buildJsonArray { value.value.forEach { add(JsonPrimitive(it)) } }
        }

        fun responseJson(response: Response): JsonObject = when (response) {
            is Response.Done -> buildJsonObject {
                put("type", "done")
                put("say", response.say)
                response.card?.let { put("card", cardJson(it)) }
                put("undoable", response.undoable)
                put(
                    "followUps",
                    JsonArray(
                        response.followUps.map {
                            buildJsonObject {
                                put("label", it.label)
                                put("text", it.text)
                                put("prefill", it.prefill)
                                it.toolId?.let { id -> put("tool", id) }
                                it.icon?.let { icon -> put("icon", icon) }
                            }
                        },
                    ),
                )
            }

            is Response.NeedsConfirmation -> buildJsonObject {
                put("type", "needs_confirmation")
                put("summary", response.summary)
                response.card?.let { put("card", cardJson(it)) }
            }

            is Response.NeedsInput -> buildJsonObject {
                put("type", "needs_input")
                put("param", response.param)
                put("question", response.question)
                put("suggestions", JsonArray(response.suggestions.map(::JsonPrimitive)))
            }

            is Response.DidYouMean -> buildJsonObject {
                put("type", "did_you_mean")
                put(
                    "options",
                    JsonArray(
                        response.options.map {
                            buildJsonObject {
                                put("label", it.label)
                                put("tool", it.toolId)
                                put("text", it.text)
                            }
                        },
                    ),
                )
            }

            is Response.NotUnderstood -> buildJsonObject {
                put("type", "not_understood")
                put("say", response.say)
            }

            is Response.Failed -> buildJsonObject {
                put("type", "failed")
                put("say", response.say)
                response.reason?.let { put("reason", it) }
            }
        }

        private fun cardJson(card: ResultCard): JsonObject = buildJsonObject {
            put("title", card.title)
            card.body?.let { put("body", it) }
            card.toolId?.let { put("tool", it) }
            card.icon?.let { put("icon", it) }
            put("actions", JsonArray(card.actions.map(::JsonPrimitive)))
        }
    }
}
