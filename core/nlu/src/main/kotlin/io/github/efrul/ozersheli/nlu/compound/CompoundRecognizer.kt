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
 * A sequence wins over the single reading when that one is weak, when the compound scores higher, or when every part is
 * strong and every cut is a clear one (connector, "ו" + a command verb). This keeps "תזכיר לי לקנות חלב וגם ביצים"
 * a single reminder.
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

    private enum class Role { ACTION, TRIGGER, CONDITION }

    /** A position: token index and character offset inside the token. */
    private data class Pos(val token: Int, val offset: Int)

    private enum class CutType { SEQUENCE, THEN, PUNCT, VAV, TRIGGER, CONDITION, IMPLICIT }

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
        val usesMarker = plan.segments.any { it.role != Role.ACTION }
        if (!usesMarker) {
            // A plain sequence must beat the single reading, unless every part and every cut is clear.
            val strong = plan.segments.all { it.interpretation.score >= config.executeThreshold } &&
                plan.cuts.all { it.hard }
            if (!strong && single != null && plan.score <= single.score) return null
        }
        return build(plan, analysis.repeat)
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
        for (start in clauseStarts) {
            val clauseEnd = explicit.filter { it.end > start.token }.minOfOrNull { it.end } ?: tokens.size
            for (k in start.token + 1 until clauseEnd) {
                if (tokens[k].type == TokenType.PUNCT || tokens[k - 1].type == TokenType.PUNCT) continue
                cuts += Cut(k, Pos(k, 0), CutType.IMPLICIT, Role.ACTION, hard = startsCommand(tokens[k].key))
            }
        }
        cuts.sortWith(compareBy({ it.end }, { it.type.ordinal }))
        return Analysis(cuts.distinctBy { it.end to it.next }, ignored, repeat)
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
                }
                val allowed = context.kinds?.let { kinds intersect it } ?: kinds
                if (allowed.isEmpty()) return@getOrPut null
                recognizeSpan(text, context.copy(kinds = allowed, maxResults = 1)).firstOrNull()
                    ?.takeIf { it.score >= config.suggestThreshold }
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
            if (cut in mandatory) {
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
                return
            }
            // Skip this cut.
            choose(from + 1, chosen)
            // Take it.
            if (chosen.size < maxCuts && (chosen.isEmpty() || chosen.last().end < cut.end)) {
                if (cut.type == CutType.IMPLICIT && !closesClause(chosen)) return
                chosen += cut
                choose(from + 1, chosen)
                chosen.removeAt(chosen.size - 1)
            }
        }
        choose(0, ArrayList())
        return best
    }

    /** An implicit cut must directly follow a trigger or condition marker cut. */
    private fun closesClause(chosen: List<Cut>): Boolean {
        val last = chosen.lastOrNull() ?: return false
        return last.type == CutType.TRIGGER || last.type == CutType.CONDITION
    }

    private fun build(plan: Plan, repeat: Boolean): CompoundInterpretation {
        var trigger: Interpretation? = null
        val conditions = ArrayList<Interpretation>()
        val steps = ArrayList<Interpretation>()
        var triggerMarker = false
        for (s in plan.segments) {
            when (s.role) {
                Role.ACTION -> steps += s.interpretation

                Role.TRIGGER, Role.CONDITION -> {
                    if (s.role == Role.TRIGGER) triggerMarker = true
                    if (kindOf(s.interpretation.toolId) == IntentKind.TRIGGER) {
                        trigger = s.interpretation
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
            repeat = if (repeat) Repeat.ALWAYS else Repeat.ONCE,
            score = plan.score,
        )
    }

    private companion object {
        val BOUNDARY_PUNCT = setOf(",", ".", "?", "!", ";", "،")
        val EMPTY = Interpretation(toolId = "", params = emptyMap(), score = 1.0)
    }
}
