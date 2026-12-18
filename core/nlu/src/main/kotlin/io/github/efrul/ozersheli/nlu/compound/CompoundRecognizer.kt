package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.NormalizedText
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/**
 * Multi-part requests (docs/nlu/stage1-rules.md §5): sequences ("ואז", "ו" + a command verb, a comma), immediate
 * conditions ("אם … (אז)") and triggers ("כש…", "ברגע ש…", "בכל פעם ש…").
 *
 * Cut points are connectors, "ו" + a future/imperative verb, punctuation and markers. A trigger or condition clause
 * has no end marker ("כשאני מגיע הביתה תזכיר לי…"), so any word boundary inside it may end it. Every segmentation
 * into at most [NluConfig.maxSegments] parts is scored: each part is recognized on its own (a trigger or condition
 * part against trigger and condition tools, the others against actions and queries), every part must reach
 * [NluConfig.suggestThreshold], and the score is the mean minus [NluConfig.splitPenalty] per cut.
 *
 * A trigger clause can also come without a marker, at the start or at the end of the request ("כל יום בשבע תעביר
 * לשקט", "תעביר לשקט כל לילה באחת עשרה"). Such a clause is recognized against trigger tools only and must reach
 * [NluConfig.executeThreshold]. A recurring word in the trigger's clause ("כל", "בכל", "בימי") makes it repeat.
 *
 * A sequence, or a trigger clause without a marker, wins over the single reading when that one is weak, when the
 * compound scores higher, or when every part is strong and every cut is a clear one (connector, "ו" + a command verb).
 * This keeps "תזכיר לי לקנות חלב וגם ביצים" a single reminder, and "תזכיר לי כל יום בשמונה לקחת כדור" a single
 * repeating reminder.
 */
internal class CompoundRecognizer(
    lexicon: Lexicon,
    private val config: NluConfig,
    /** Future and imperative verb forms (keys): "ותדליק" starts a new command. */
    private val commandForms: Set<String>,
    /** Infinitives (keys): "ולהתקשר" is a weaker cut, usually part of the same request. */
    private val infinitives: Set<String>,
    /** Words a template can start with. */
    private val startWords: Set<String>,
    private val kindOf: (String) -> IntentKind,
    private val recognizeSpan: (String, RecognitionContext) -> List<Interpretation>,
    /** False when no tool is a trigger: then no clause without a marker is tried. */
    private val hasTriggers: Boolean = true,
) {
    private enum class MarkerType { SEQUENCE, TRIGGER, CONDITION, REPEAT, THEN }

    private class Marker(val keys: List<String>, val glued: String?, val type: MarkerType)

    private val markers: List<Marker> = buildList {
        fun add(texts: List<String>, type: MarkerType) {
            for (text in texts) {
                val tokens = Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }
                if (tokens.isEmpty()) continue
                val last = tokens.last()
                if (last.type == TokenType.PROCLITIC) {
                    add(Marker(tokens.dropLast(1).map { it.key }, last.key, type))
                } else {
                    add(Marker(tokens.map { it.key }, null, type))
                }
            }
        }
        add(lexicon.sequenceConnectors, MarkerType.SEQUENCE)
        add(lexicon.triggerMarkers, MarkerType.TRIGGER)
        add(lexicon.conditionMarkers, MarkerType.CONDITION)
        add(lexicon.repeatMarkers, MarkerType.REPEAT)
        add(listOf("אז", "אזי"), MarkerType.THEN)
    }.sortedByDescending { it.keys.size + (if (it.glued != null) 1 else 0) }

    /** Keys of the words that make a trigger clause repeat ("כל", "בכל", "בימי"), with and without a leading ו. */
    private val recurring: Set<String> = lexicon.recurringWords
        .flatMap { word -> Tokenizer.tokenize(word).filter { it.type != TokenType.PUNCT }.map { it.key } }
        .flatMap { listOf(it, "ו$it") }
        .toSet()

    /**
     * What a part is recognized as. [UNMARKED] is a trigger clause without a marker, at the start or the end of the
     * request: it is recognized against trigger tools only.
     */
    private enum class Role { ACTION, TRIGGER, CONDITION, UNMARKED }

    /** A position: token index and character offset inside the token. */
    private data class Pos(val token: Int, val offset: Int)

    /**
     * Why a request may be cut here. [LEAD] starts the request with a trigger clause without a marker (a cut before the
     * first word); [TAIL] makes the rest of the request one (the last cut).
     */
    private enum class CutType { SEQUENCE, THEN, PUNCT, VAV, TRIGGER, CONDITION, IMPLICIT, LEAD, TAIL }

    /** The segment before the cut ends at token boundary [end]; the next one starts at [next] with [role]. */
    private data class Cut(val end: Int, val next: Pos, val type: CutType, val role: Role, val hard: Boolean)

    private class Segment(val start: Pos, val end: Int, val role: Role, val interpretation: Interpretation)

    private class Plan(val segments: List<Segment>, val cuts: List<Cut>, val score: Double)

    /** The compound reading of [text], or null when a single-tool reading ([single]) is better. */
    fun recognize(text: String, context: RecognitionContext, single: Interpretation?): CompoundInterpretation? {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        if (tokens.size < 2) return null
        val analysis = analyze(tokens)
        if (analysis.cuts.isEmpty()) return null
        val plan = bestPlan(normalized, tokens, analysis, context) ?: return null
        val usesMarker = plan.segments.any { it.role == Role.TRIGGER || it.role == Role.CONDITION }
        if (!usesMarker) {
            // A plain sequence, or a trigger clause without a marker, must beat the single reading, unless every part
            // and every cut is clear. The cut of a clause without a marker never is.
            val strong = plan.segments.all { it.interpretation.score >= config.executeThreshold } &&
                plan.cuts.all { it.hard }
            if (!strong && single != null && plan.score <= single.score) return null
        }
        return build(plan, analysis.repeat, tokens)
    }

    private class Analysis(val cuts: List<Cut>, val ignored: Set<Int>, val repeat: Boolean)

    private fun analyze(tokens: List<Token>): Analysis {
        val cuts = ArrayList<Cut>()
        val ignored = HashSet<Int>()
        val clauseStarts = ArrayList<Pos>()
        var repeat = false
        var i = 0
        while (i < tokens.size) {
            val hits = markers.mapNotNull { m -> matchAt(tokens, i, m)?.let { m to it } }
            if (hits.any { it.first.type == MarkerType.REPEAT }) repeat = true
            val main = hits.firstOrNull { it.first.type != MarkerType.REPEAT }
            val repeatOnly = hits.firstOrNull { it.first.type == MarkerType.REPEAT }
            if (main != null) {
                val (m, hit) = main
                when (m.type) {
                    MarkerType.SEQUENCE -> cuts += Cut(i, hit, CutType.SEQUENCE, Role.ACTION, hard = true)

                    MarkerType.THEN -> cuts += Cut(i, hit, CutType.THEN, Role.ACTION, hard = true)

                    MarkerType.TRIGGER -> {
                        cuts += Cut(i, hit, CutType.TRIGGER, Role.TRIGGER, hard = true)
                        clauseStarts += hit
                    }

                    MarkerType.CONDITION -> {
                        cuts += Cut(i, hit, CutType.CONDITION, Role.CONDITION, hard = true)
                        clauseStarts += hit
                    }

                    MarkerType.REPEAT -> Unit
                }
                i = if (hit.offset == 0) hit.token else hit.token + 1
                continue
            }
            if (repeatOnly != null && repeatOnly.second.offset == 0) {
                // "תמיד", "כל פעם": not part of any segment.
                for (k in i until repeatOnly.second.token) ignored += k
                i = repeatOnly.second.token
                continue
            }
            val t = tokens[i]
            when {
                t.type == TokenType.PUNCT && t.text in BOUNDARY_PUNCT && i > 0 && i + 1 < tokens.size -> {
                    cuts += Cut(i, Pos(i + 1, 0), CutType.PUNCT, Role.ACTION, hard = startsCommand(tokens[i + 1].key))
                }

                t.type == TokenType.WORD && i > 0 && t.key.length >= 3 && t.key[0] == 'ו' -> {
                    val rest = t.key.substring(1)
                    if (rest in commandForms) {
                        cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = true)
                    } else if (rest in infinitives || rest in startWords) {
                        cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = false)
                    }
                }
            }
            i++
        }
        // A trigger or condition clause has no end marker: any later word boundary up to the next cut may end it.
        val explicit = cuts.toList()
        fun implicitCuts(from: Int, until: Int) {
            for (k in from + 1 until until) {
                if (tokens[k].type == TokenType.PUNCT || tokens[k - 1].type == TokenType.PUNCT) continue
                cuts += Cut(k, Pos(k, 0), CutType.IMPLICIT, Role.ACTION, hard = startsCommand(tokens[k].key))
            }
        }
        for (start in clauseStarts) {
            implicitCuts(start.token, explicit.filter { it.end > start.token }.minOfOrNull { it.end } ?: tokens.size)
        }
        // A request has one trigger: with a trigger marker ("כשאני…") it is that clause.
        if (hasTriggers &&
            explicit.none { it.type == CutType.TRIGGER }
        ) {
            unmarkedClauses(tokens, explicit, cuts, ::implicitCuts)
        }
        cuts.sortWith(compareBy({ it.end }, { it.type.ordinal }))
        return Analysis(cuts.distinctBy { Triple(it.end, it.next, it.role) }, ignored, repeat)
    }

    /**
     * Trigger clauses without a marker: one that starts the request ("כל יום בשבע | תעביר לשקט", a [CutType.LEAD] cut
     * before the first word), and one that ends it ("תעביר לשקט | כל לילה באחת עשרה", a [CutType.TAIL] cut). A leading
     * clause runs up to the first clear cut, so a comma inside it ("בכל ערב שבת, שעה לפני הדלקת נרות, תזכיר…") does not
     * end it; a trailing one is at most [MAX_TAIL_WORDS] words, after the last of the [explicit] cuts.
     */
    private fun unmarkedClauses(
        tokens: List<Token>,
        explicit: List<Cut>,
        cuts: MutableList<Cut>,
        implicitCuts: (Int, Int) -> Unit,
    ) {
        if (explicit.none { it.end == 0 }) {
            cuts += Cut(0, Pos(0, 0), CutType.LEAD, Role.UNMARKED, hard = false)
            implicitCuts(0, explicit.filter { it.hard }.minOfOrNull { it.end } ?: tokens.size)
        }
        val after = explicit.maxOfOrNull { it.next.token } ?: 1
        for (k in maxOf(after, 1, tokens.size - MAX_TAIL_WORDS) until tokens.size) {
            if (tokens[k].type == TokenType.PUNCT) continue
            cuts += Cut(k, Pos(k, 0), CutType.TAIL, Role.UNMARKED, hard = false)
        }
    }

    private fun startsCommand(key: String): Boolean = key in commandForms || key in startWords

    /** Where the marker's content starts when [m] matches at token [i], or null. A leading ו is allowed. */
    private fun matchAt(tokens: List<Token>, i: Int, m: Marker): Pos? {
        var j = i
        for ((k, key) in m.keys.withIndex()) {
            val t = tokens.getOrNull(j) ?: return null
            if (t.key != key && !(k == 0 && t.key == "ו$key")) return null
            j++
        }
        val g = m.glued ?: return if (j > i) Pos(j, 0) else null
        val t = tokens.getOrNull(j) ?: return null
        val vav = m.keys.isEmpty()
        if (t.type == TokenType.PROCLITIC && (t.key == g || (vav && t.key == "ו$g"))) {
            return if (j + 1 < tokens.size) Pos(j + 1, 0) else null
        }
        if (t.type != TokenType.WORD) return null
        val prefix = when {
            t.key.startsWith(g) -> g
            vav && t.key.startsWith("ו$g") -> "ו$g"
            else -> return null
        }
        if (t.key.length - prefix.length < 2 || !t.text.startsWith(prefix)) return null
        return Pos(j, prefix.length)
    }

    private fun bestPlan(
        normalized: NormalizedText,
        tokens: List<Token>,
        analysis: Analysis,
        context: RecognitionContext,
    ): Plan? {
        val cuts = analysis.cuts
        val mandatory = cuts.filter { it.type == CutType.TRIGGER || it.type == CutType.CONDITION }
        val memo = HashMap<Triple<Pos, Int, Role>, Interpretation?>()
        var best: Plan? = null

        fun segment(start: Pos, end: Int, role: Role): Interpretation? {
            var s = start
            var e = end
            while (s.token < e &&
                (s.offset == 0 && (s.token in analysis.ignored || tokens[s.token].type == TokenType.PUNCT))
            ) {
                s = Pos(s.token + 1, 0)
            }
            while (e > s.token && (e - 1 in analysis.ignored || tokens[e - 1].type == TokenType.PUNCT)) e--
            if (e <= s.token) return EMPTY
            return memo.getOrPut(Triple(s, e, role)) {
                val a = tokens[s.token].startOf(s.offset)
                val b = tokens[e - 1].end
                val text = normalized.originalSpan(a, b)
                if (text.isBlank()) return@getOrPut null
                val kinds = when (role) {
                    Role.ACTION -> setOf(IntentKind.ACTION, IntentKind.QUERY)
                    Role.TRIGGER, Role.CONDITION -> setOf(IntentKind.TRIGGER, IntentKind.CONDITION)
                    Role.UNMARKED -> setOf(IntentKind.TRIGGER)
                }
                val allowed = context.kinds?.let { kinds intersect it } ?: kinds
                if (allowed.isEmpty()) return@getOrPut null
                // Without a marker only a clear trigger makes a clause: "בשבע" alone is not one.
                val threshold = if (role == Role.UNMARKED) config.executeThreshold else config.suggestThreshold
                recognizeSpan(text, context.copy(kinds = allowed, maxResults = 1)).firstOrNull()
                    ?.takeIf { it.score >= threshold }
            }
        }

        fun evaluate(chosen: List<Cut>) {
            val segments = ArrayList<Segment>()
            var start = Pos(0, 0)
            var role = Role.ACTION
            for (k in 0..chosen.size) {
                val end = if (k < chosen.size) chosen[k].end else tokens.size
                val interpretation = segment(start, end, role)
                if (interpretation == null) return
                if (interpretation !== EMPTY) segments += Segment(start, end, role, interpretation)
                if (k < chosen.size) {
                    start = chosen[k].next
                    role = chosen[k].role
                }
            }
            if (segments.size < 2 || segments.size > config.maxSegments) return
            if (segments.none { it.role == Role.ACTION }) return
            // Without a marker, the split itself is a guess: every part must be clear, not only the trigger. A time
            // left over at the end of a sequence ("ותכוון חדש לשש וחצי") is the last step's, not a trigger.
            if (segments.any { it.role == Role.UNMARKED } &&
                segments.any { it.interpretation.score < config.executeThreshold }
            ) {
                return
            }
            if (segments.count { it.role != Role.ACTION && kindOf(it.interpretation.toolId) == IntentKind.TRIGGER } >
                1
            ) {
                return
            }
            val mean = segments.sumOf { it.interpretation.score } / segments.size
            val score = mean - config.splitPenalty * (segments.size - 1)
            // A copy: choose() goes on changing the list after this plan is kept.
            val plan = Plan(segments, chosen.toList(), score)
            val b = best
            if (b == null || score > b.score + 1e-9 || (score > b.score - 1e-9 && segments.size < b.segments.size)) {
                best = plan
            }
        }

        // Choose cut subsets in order; mandatory cuts are always taken. Implicit cuts only end a clause.
        val maxCuts = config.maxSegments + 1
        fun choose(from: Int, chosen: MutableList<Cut>) {
            if (from == cuts.size) {
                if (chosen.containsAll(mandatory)) evaluate(chosen)
                return
            }
            val cut = cuts[from]
            if (chosen.lastOrNull()?.type == CutType.TAIL) {
                // The clause after a trailing cut runs to the end of the request.
                if (cut !in mandatory) choose(from + 1, chosen)
                return
            }
            if (cut in mandatory) {
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
                return
            }
            // Skip this cut.
            choose(from + 1, chosen)
            // Take it.
            if (chosen.size < maxCuts &&
                (chosen.isEmpty() || chosen.last().end < cut.end || cut.type == CutType.LEAD)
            ) {
                if (cut.type == CutType.IMPLICIT && !closesClause(chosen)) return
                if (cut.type == CutType.LEAD && chosen.isNotEmpty()) return
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
            }
        }
        choose(0, ArrayList())
        return best
    }

    /** An implicit cut must directly follow a trigger or condition marker cut, or the start of a leading clause. */
    private fun closesClause(chosen: List<Cut>): Boolean {
        val last = chosen.lastOrNull() ?: return false
        return last.type == CutType.TRIGGER || last.type == CutType.CONDITION || last.type == CutType.LEAD
    }

    private fun build(plan: Plan, repeat: Boolean, tokens: List<Token>): CompoundInterpretation {
        var trigger: Interpretation? = null
        val conditions = ArrayList<Interpretation>()
        val steps = ArrayList<Interpretation>()
        var triggerMarker = false
        var recurs = repeat
        for (s in plan.segments) {
            when (s.role) {
                Role.ACTION -> steps += s.interpretation

                Role.TRIGGER, Role.CONDITION, Role.UNMARKED -> {
                    if (s.role == Role.TRIGGER) triggerMarker = true
                    if (kindOf(s.interpretation.toolId) == IntentKind.TRIGGER) {
                        trigger = s.interpretation
                        // "כל יום בשבע", "בכל ערב שבת": the trigger's own words say it comes again and again.
                        if ((s.start.token until s.end).any { tokens[it].key in recurring }) recurs = true
                    } else {
                        conditions += s.interpretation
                    }
                }
            }
        }
        val automation = trigger != null || repeat || triggerMarker
        return CompoundInterpretation(
            kind = if (automation) CompoundKind.AUTOMATION else CompoundKind.IMMEDIATE,
            trigger = trigger,
            conditions = conditions,
            steps = steps,
            repeat = if (recurs && automation) Repeat.ALWAYS else Repeat.ONCE,
            score = plan.score,
        )
    }

    private companion object {
        val BOUNDARY_PUNCT = setOf(",", ".", "?", "!", ";", "،")
        val EMPTY = Interpretation(toolId = "", params = emptyMap(), score = 1.0)

        /** The most words a trigger clause without a marker at the end of a request has ("כל יום ראשון בשבע וחצי"). */
        const val MAX_TAIL_WORDS = 8
    }
}
