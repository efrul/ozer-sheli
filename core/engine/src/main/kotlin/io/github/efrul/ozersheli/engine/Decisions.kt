package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Source
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.skills.SkillRegistry

/** What the assistant does with a request for one tool, before any of it runs ([Decisions.decide]). */
sealed interface Decision {
    /** [reading] runs. A value that it lacks is asked for first, and a tool that has to be confirmed is confirmed. */
    data class Run(val reading: Interpretation) : Decision

    /** Part of the request went into no value ([Interpretation.unparsed]): it is asked whether to run without it (U12). */
    data class RunPart(val reading: Interpretation) : Decision

    /** It is asked which of [options] was meant, best first ("התכוונתם ל…?"). With none, it was not understood. */
    data class Ask(val options: List<Interpretation>) : Decision
}

/**
 * Decides between the readings of the rules and the guess of the learned layer: run, ask, or say that the request was not
 * understood (docs/nlu/stage1-rules.md §3.2, docs/nlu/learned-layer.md §4). Only a reading of the rules runs. What the
 * [guesser] thinks was meant joins the "did you mean", also when nothing was read, what it finds unlikely leaves it
 * ([NluConfig.offers]), and when it is sure that a reading that would run is not what was meant, it is asked about, together
 * with the tool that the guess has instead of it, if any ([NluConfig.doubts]). When it is sure of what the rules read, but not
 * surely enough, that runs without a question ([NluConfig.agrees]).
 */
class Decisions(
    private val recognizer: Recognizer,
    private val registry: SkillRegistry,
    private val config: NluConfig = NluConfig(),
    private val guesser: ToolGuesser? = null,
) {
    /** What to do with [text], which the rules read as [results], best first. */
    fun decide(text: String, results: List<Interpretation>, context: RecognitionContext): Decision {
        val top = results.firstOrNull()
        val guess = guesser?.guess(text)
        if (top == null || top.score < config.suggestThreshold) return ask(emptyList(), guess, text, context)
        val runnerUp = results.drop(1).firstOrNull { it.toolId != top.toolId }
        val clear = config.isClearWinner(top, runnerUp)
        // Another tool that the guess has for the request. To ask instead of running takes more than to offer.
        val other = guess?.tools?.firstOrNull()
            ?.takeIf { it.probability >= config.offerThreshold && it.toolId != top.toolId && mayOffer(it.toolId) }
        val doubted = isDoubted(top, guess, context)
        // Part of the request carries a value no slot took ("לעשרים דקות"): say what was understood, and ask (U12).
        val leads = runnerUp == null || runnerUp.score < top.score
        val agreed = other == null || (clear && !doubted)
        if (top.unparsed.isNotEmpty() && top.toolId in registry && leads && agreed) return Decision.RunPart(top)
        if (!clear) {
            return if (leads && isAgreed(text, top, guess)) Decision.Run(top) else ask(results, guess, text, context)
        }
        if (!doubted) return Decision.Run(top)
        // What the rules read for the other tool goes with it: the stop of "תחייג לתחנת הדקל", and not only that it is a call.
        val readings = listOf(top) + results.filter { it.toolId == other?.toolId }.take(1)
        return ask(readings, guess?.copy(tools = listOfNotNull(other)), text, context)
    }

    /**
     * Whether [top], which the rules are not sure enough of to run, is also what the [guess] is sure of
     * ([NluConfig.agrees]), so that a question would only be in the way: "כמה סוללה", "אפשר לדעת מה השעה". The guess knows
     * the words of requests and not what they say together, so it does not help a reading that left out a word that may
     * make it another request ([Interpretation.strange]), nor one that took a free text without the words that say so. A
     * single word is not enough of a request to be sure of.
     */
    private fun isAgreed(text: String, top: Interpretation, guess: Guess?): Boolean {
        if (!config.agrees(top.toolId, guess) || top.unparsed.isNotEmpty() || top.strange.isNotEmpty()) return false
        val specificity = top.specificity ?: return false
        return (specificity.freeWords == 0 || specificity.whole) && text.trim().any { it.isWhitespace() }
    }

    /**
     * What to offer for [text] when it was read as several parts, [compound], and [results] is what it says as one:
     * "הוסף פגישה ליומן מחר בעשר" is no automation that adds to a list. Null unless the guess is sure of one other tool
     * than all of theirs. When they are [broken], each of them is doubted: "מתי אגיע לנתניה אם אני יוצא עכשיו" is one
     * question, and no condition with a step that lacks its place.
     */
    fun asOne(
        text: String,
        compound: CompoundInterpretation,
        broken: Boolean,
        results: List<Interpretation>,
        context: RecognitionContext,
    ): Decision.Ask? {
        val guess = guesser?.guess(text) ?: return null
        val sure = guess.tools.firstOrNull() ?: return null
        if (sure.probability < config.askThreshold || !mayOffer(sure.toolId)) return null
        val steps = compound.steps
        if (steps.any { it.toolId == sure.toolId || !(broken || isDoubted(it, guess, context)) }) return null
        if (!broken && steps.size == compound.said.size && steps.zip(compound.said).all(::isGuessed)) return null
        return ask(results, guess, text, context)
    }

    /**
     * Whether a step is also what the guess has for its own words: "תפעיל שקט" of "תפעיל שקט כל יום ב-22:00". The guesser
     * knows no automations, and takes the whole for a reminder, by its "כל יום".
     */
    private fun isGuessed(step: Pair<Interpretation, String>): Boolean {
        val (reading, words) = step
        val likely = guesser?.guess(words)?.tools?.firstOrNull() ?: return false
        if (likely.probability < config.offerThreshold) return false
        return likely.toolId == reading.toolId || ofOnePack(likely.toolId, reading.toolId)
    }

    /**
     * Of speech [hypotheses] that no sentence reads, the one that is the most like a request, by the same weights as the
     * readings of the rules: [ranks], one for each.
     */
    fun likeliest(hypotheses: List<String>, ranks: List<Double>): String {
        val guesser = guesser ?: return hypotheses.first()
        return hypotheses.zip(ranks).maxBy { (hypothesis, rank) ->
            0.8 * (guesser.guess(hypothesis).tools.firstOrNull()?.probability ?: 0.0) + 0.2 * rank
        }.first
    }

    /** The tools of [results] and of [guess] to choose from, in the order of [NluConfig.offers]. */
    private fun ask(
        results: List<Interpretation>,
        guess: Guess?,
        text: String,
        context: RecognitionContext,
    ): Decision.Ask {
        val offered = results.filter { it.score >= config.suggestThreshold && it.toolId in registry }
            .distinctBy { it.toolId }
        // A reading that lacks a required value is offered only as the best one, alone: "תתקשר" may be a call to
        // someone, and is never offered as an emergency call to a service nobody named (U13).
        val read = when {
            offered.isEmpty() -> offered
            offered.first().missing.isNotEmpty() -> offered.take(1)
            else -> offered.filter { it.missing.isEmpty() }
        }
        val known = guess?.copy(tools = guess.tools.filter { mayOffer(it.toolId) })
        val named = read.filter { isNamed(it, context) }.mapTo(HashSet()) { it.toolId }
        val options = config.offers(read.map { it.toolId }, known, named).map { toolId ->
            offered.firstOrNull { it.toolId == toolId } ?: readAs(toolId, text, known, context)
        }
        // One that was only guessed, and that the request does not say which of its choices it is about ("הדלקה וכיבוי של
        // הגדרה"), comes after what the request does say.
        val (lacking, whole) = options.partition { it.source == Source.MODEL && lacksChoice(it) }
        return Decision.Ask(whole + lacking)
    }

    /** Whether [reading] has no value for a required param that is one of a closed list. */
    private fun lacksChoice(reading: Interpretation): Boolean {
        val params = registry.tool(reading.toolId)?.tool?.params ?: return false
        return reading.missing.any { params[it]?.type == ParamType.ENUM }
    }

    /** [toolId], which was guessed and not read, with the values that [text] says ([Recognizer.readAs]). */
    private fun readAs(toolId: String, text: String, guess: Guess?, context: RecognitionContext): Interpretation {
        val read =
            recognizer.readAs(toolId, text, context, guesser) ?: Interpretation(toolId, emptyMap(), 0.0, Source.MODEL)
        // A question for the web is searched as it was asked.
        val query = registry.tool(toolId)?.tool?.params?.keys?.singleOrNull()?.takeIf { toolId == WEB_SEARCH }
        return read.copy(
            params = if (query != null) mapOf(query to SlotValue.Text(text)) else read.params,
            score = guess?.tools?.firstOrNull { it.toolId == toolId }?.probability ?: 0.0,
            missing = read.missing - listOfNotNull(query).toSet(),
        )
    }

    /**
     * Whether the [guess] holds [reading] back ([NluConfig.doubts]). A call to an emergency service that was named, and a
     * name of this device, are read better than they are guessed.
     */
    private fun isDoubted(reading: Interpretation, guess: Guess?, context: RecognitionContext): Boolean {
        if (reading.toolId == EMERGENCY || isNamed(reading, context)) return false
        val others = guess?.tools.orEmpty()
            .filter { it.toolId == reading.toolId || (mayOffer(it.toolId) && !ofOnePack(it.toolId, reading.toolId)) }
        return config.doubts(reading.toolId, guess?.copy(tools = others))
    }

    /** Whether [toolId] may be asked about when it was only guessed: installed, and not an emergency call (U13). */
    private fun mayOffer(toolId: String): Boolean = toolId != EMERGENCY && toolId in registry

    /**
     * Whether two tools are of the same pack. What tells them apart is mostly a value ("קו 71 בגילה" is the times of a
     * line at a stop, "קו 71" is where the line goes), and values are what the sentences read better than the guess.
     */
    private fun ofOnePack(one: String, other: String): Boolean {
        val pack = registry.tool(one)?.pack?.id
        return pack != null && pack == registry.tool(other)?.pack?.id
    }

    /**
     * Whether [reading] names an app or an automation of this device: the guesser knows only the words of requests, and
     * is not asked about the names in them.
     */
    private fun isNamed(reading: Interpretation, context: RecognitionContext): Boolean {
        val params = registry.tool(reading.toolId)?.tool?.params ?: return false
        return reading.params.any { (name, value) ->
            val spec = params[name] ?: return@any false
            val kind = spec.known?.key ?: Known.APPS.takeIf { spec.type == ParamType.APP } ?: return@any false
            val names = if (kind == Known.APPS) context.apps else context.known[kind]
            val said = (value as? SlotValue.Entity)?.query ?: (value as? SlotValue.Text)?.value ?: return@any false
            names?.distance(ParamValues.normalizeText(said).split(" ")) != null
        }
    }

    private companion object {
        /** Runs only when a service is named, and is never a guess (the use review, U13). */
        const val EMERGENCY = "phone.emergency"

        /** Its one value is the request itself, when it was guessed. */
        const val WEB_SEARCH = "web.search"
    }
}
