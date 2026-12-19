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
 * The marker says what its clause is. After a trigger marker something happens, and the clause is the trigger when any
 * trigger reads it: "כשהסוללה מתחת ל-20" is the moment the battery goes below 20, though a condition reads the same
 * words. After a condition marker something is so, and the clause is a condition when one reads it about as well as
 * the best reading ([CONDITION_MARGIN]): "אם הסוללה מתחת ל-20" is checked now, while "אם הסוללה יורדת מתחת ל-20" says
 * a change, which only the trigger reads.
 *
 * A condition can be said in the negative: with a negation word in its clause ("אם זה לא שבת", "אם אין חג"), or after
 * an unless marker ("אלא אם זה שבת"). Its clause is recognized without the word, against condition tools only, and the
 * reading is [Interpretation.negated]. A clause that mixes the two ("אם זה שבת ולא חג"), a trigger said in the
 * negative, and a part that starts with a negation word ("ואל תדליק") are not read, since dropping the word reverses
 * them.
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
    /**
     * Whether the template a reading matched has a slot that every way through it passes: a condition read with
     * such a template and without any param ("אם היום…" by "[היום] {days}") skipped its slot, and is no condition.
     */
    private val needsSlot: (Interpretation) -> Boolean = { false },
    private val recognizeSpan: (String, RecognitionContext) -> List<Interpretation>,
    /** False when no tool is a trigger: then no clause without a marker is tried. */
    private val hasTriggers: Boolean = true,
) {
    private enum class MarkerType { SEQUENCE, TRIGGER, CONDITION, UNLESS, REPEAT, THEN }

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
        add(lexicon.unlessMarkers, MarkerType.UNLESS)
        add(lexicon.repeatMarkers, MarkerType.REPEAT)
        add(listOf("אז", "אזי"), MarkerType.THEN)
    }.sortedByDescending { it.keys.size + (if (it.glued != null) 1 else 0) }

    /** Keys of the words that make a trigger clause repeat ("כל", "בכל", "בימי"), with and without a leading ו. */
    private val recurring: Set<String> = lexicon.recurringWords
        .flatMap { word -> Tokenizer.tokenize(word).filter { it.type != TokenType.PUNCT }.map { it.key } }
        .flatMap { listOf(it, "ו$it") }
        .toSet()

    /** Keys of the words that say a clause in the negative ("לא", "אין", "אל"). */
    private val negations: Set<String> = lexicon.negations
        .flatMap { word -> Tokenizer.tokenize(word).filter { it.type != TokenType.PUNCT }.map { it.key } }
        .toSet()

    /**
     * What a part is recognized as. [UNMARKED] is a trigger clause without a marker, at the start or the end of the
     * request: it is recognized against trigger tools only. [UNLESS] is a condition that holds when its clause does not.
     */
    private enum class Role { ACTION, TRIGGER, CONDITION, UNLESS, UNMARKED }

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
        val usesMarker = plan.segments.any { it.role != Role.ACTION && it.role != Role.UNMARKED }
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

                    MarkerType.UNLESS -> {
                        cuts += Cut(i, hit, CutType.CONDITION, Role.UNLESS, hard = true)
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
                    when {
                        // "ולא", "ואין": one more thing that is not so ("לא שבת ולא חג"), not a new command.
                        rest in negations -> Unit

                        rest in commandForms -> cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = true)

                        rest in infinitives || rest in startWords ->
                            cuts += Cut(i, Pos(i, 1), CutType.VAV, Role.ACTION, hard = false)
                    }
                }
            }
            i++
        }
        // A trigger or condition clause has no end marker: any later word boundary up to the next clear cut may end
        // it. A cut that only might start a new part does not stop it: in "אם יש וויפי תדליק" the ו of "וויפי" could
        // be "and" before a word a template starts with, and the clause still runs past it.
        val explicit = cuts.toList()
        fun implicitCuts(from: Int, until: Int) {
            for (k in from + 1 until until) {
                if (tokens[k].type == TokenType.PUNCT || tokens[k - 1].type == TokenType.PUNCT) continue
                cuts += Cut(k, Pos(k, 0), CutType.IMPLICIT, Role.ACTION, hard = startsCommand(tokens[k].key))
            }
        }
        for (start in clauseStarts) {
            val next = explicit.filter { it.end > start.token && it.hard }.minOfOrNull { it.end }
            implicitCuts(start.token, next ?: tokens.size)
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
     *
     * Neither starts with a command verb: "תחבר את האוזניות ותדליק את הפנס" asks for two things, even though "תחבר" is
     * one letter away from the "מחבר" of a trigger ("כשאני מחבר אוזניות"), which fuzzy matching forgives.
     */
    private fun unmarkedClauses(
        tokens: List<Token>,
        explicit: List<Cut>,
        cuts: MutableList<Cut>,
        implicitCuts: (Int, Int) -> Unit,
    ) {
        if (explicit.none { it.end == 0 } && !isCommand(tokens[0])) {
            cuts += Cut(0, Pos(0, 0), CutType.LEAD, Role.UNMARKED, hard = false)
            implicitCuts(0, explicit.filter { it.hard }.minOfOrNull { it.end } ?: tokens.size)
        }
        val after = explicit.maxOfOrNull { it.next.token } ?: 1
        for (k in maxOf(after, 1, tokens.size - MAX_TAIL_WORDS) until tokens.size) {
            if (tokens[k].type == TokenType.PUNCT || isCommand(tokens[k])) continue
            cuts += Cut(k, Pos(k, 0), CutType.TAIL, Role.UNMARKED, hard = false)
        }
    }

    /** Whether [token] is a verb that asks the assistant to do something: "תחבר", "חבר", "לחבר", "ותחבר". */
    private fun isCommand(token: Token): Boolean {
        if (token.type != TokenType.WORD) return false
        val key = token.key
        val bare = if (key.length > 3 && key[0] == 'ו') key.substring(1) else key
        return key in commandForms || key in infinitives || bare in commandForms || bare in infinitives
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
                val negation = negation(tokens, s, e, role) ?: return@getOrPut null
                // The clause without its negation words: "זה לא שבת" is recognized as "זה שבת", and "לא שבת ולא חג"
                // as "שבת או חג", which is what it says is not so.
                val parts = ArrayList<String>()
                var k = s.token
                while (k < e) {
                    when (k) {
                        in negation.drop -> k++

                        in negation.or -> {
                            parts += OR
                            k++
                        }

                        else -> {
                            val first = k
                            while (k < e && k !in negation.drop && k !in negation.or) k++
                            val a = if (first == s.token) tokens[first].startOf(s.offset) else tokens[first].start
                            parts += normalized.originalSpan(a, tokens[k - 1].end)
                        }
                    }
                }
                val text = parts.joinToString(" ")
                if (text.isBlank()) return@getOrPut null
                val kinds = when {
                    negation.negated -> setOf(IntentKind.CONDITION)
                    role == Role.ACTION -> setOf(IntentKind.ACTION, IntentKind.QUERY)
                    role == Role.UNMARKED -> setOf(IntentKind.TRIGGER)
                    else -> setOf(IntentKind.TRIGGER, IntentKind.CONDITION)
                }
                val allowed = context.kinds?.let { kinds intersect it } ?: kinds
                if (allowed.isEmpty()) return@getOrPut null
                // Without a marker only a clear trigger makes a clause: "בשבע" alone is not one.
                val threshold = if (role == Role.UNMARKED) config.executeThreshold else config.suggestThreshold
                val readings = recognizeSpan(text, context.copy(kinds = allowed, maxResults = READINGS))
                    .filter { it.score >= threshold }
                marked(readings, role)
                    ?.takeIf { !emptyCondition(it) }
                    ?.let { if (negation.negated) it.copy(negated = true) else it }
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

    /**
     * How a part is said: [negated], the tokens of its negation word, which its reading leaves out ([drop]), and of the
     * ones that join another thing to it ("ולא"), which it reads as "או" ([or]).
     */
    private class Negation(val negated: Boolean, val drop: Set<Int> = emptySet(), val or: Set<Int> = emptySet())

    /**
     * Whether the part from [s] to [e] with [role] is said in the negative, or null when it cannot be read: a part that
     * starts with a negation word ("ואל תדליק", "לא להדליק") would be read as its own opposite, a trigger clause
     * ("כשאני לא בבית") says something that happens and is not read in the negative, and neither is the clause of an
     * unless marker ("אלא אם זה לא שבת"). A condition clause is negated by one negation word ("זה לא שבת"), or by one
     * for each thing it names ("לא שבת ולא חג"); a clause that mixes the two ("שבת ולא חג") is not read, and neither is
     * one where the word ends the clause or comes before a command, since then it is the command's ("אם זה שבת אל
     * תדליק").
     */
    private fun negation(tokens: List<Token>, s: Pos, e: Int, role: Role): Negation? {
        val bare = ArrayList<Int>()
        val joined = ArrayList<Int>()
        for (k in s.token until e) {
            val token = tokens[k]
            if (token.type != TokenType.WORD) continue
            val inside = k == s.token && s.offset > 0
            val key = if (inside) HebrewNormalizer.key(token.text.substring(s.offset)) else token.key
            when {
                key in negations -> bare += k
                key.length > 1 && key[0] == 'ו' && key.substring(1) in negations -> joined += k
            }
        }
        val first = (bare + joined).minOrNull() ?: return Negation(negated = role == Role.UNLESS)
        val last = (bare + joined).max()
        return when (role) {
            Role.ACTION -> if (first == s.token) null else Negation(negated = false)

            Role.CONDITION -> {
                val one = bare.size == 1 && bare[0] == first
                // "אם זה שבת אל תדליק": a negation before a command is the command's, not the condition's.
                val command = (bare + joined).any { k ->
                    tokens.getOrNull(k + 1)?.key?.let { it in commandForms || it in infinitives } == true
                }
                if (one && last < e - 1 && !command) {
                    Negation(negated = true, drop = bare.toSet(), or = joined.toSet())
                } else {
                    null
                }
            }

            Role.TRIGGER, Role.UNLESS, Role.UNMARKED -> null
        }
    }

    /**
     * The reading of a clause after [role]'s marker, out of [readings] (best first): a trigger after a trigger marker
     * whenever one reads it, a condition after a condition marker when it is at most [CONDITION_MARGIN] below the best.
     */
    private fun marked(readings: List<Interpretation>, role: Role): Interpretation? {
        val best = readings.firstOrNull() ?: return null
        return when (role) {
            Role.TRIGGER -> readings.firstOrNull { kindOf(it.toolId) == IntentKind.TRIGGER }

            Role.CONDITION -> readings.firstOrNull {
                kindOf(it.toolId) == IntentKind.CONDITION && it.score >= best.score - CONDITION_MARGIN
            }

            else -> null
        } ?: best
    }

    /**
     * A condition read without any param, by a template that cannot do without one: "אם היום תדליק" is not "אם היום
     * {days}" with no days, it says no condition at all. The template matched only its leading words ("היום", "זה"),
     * and its slot was left out. A template with no slot of its own ("<battery> חלשה") needs none.
     */
    private fun emptyCondition(reading: Interpretation): Boolean =
        reading.params.isEmpty() && kindOf(reading.toolId) == IntentKind.CONDITION && needsSlot(reading)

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

                Role.TRIGGER, Role.CONDITION, Role.UNLESS, Role.UNMARKED -> {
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

        /** What "ולא" joins in a negated clause: "לא שבת ולא חג" is "שבת או חג". */
        const val OR = "או"

        /** The most words a trigger clause without a marker at the end of a request has ("כל יום ראשון בשבע וחצי"). */
        const val MAX_TAIL_WORDS = 8

        /** How many readings of a clause after a marker are weighed, so that the marker can choose its kind. */
        const val READINGS = 5

        /**
         * How far below the best reading a condition after a condition marker may be and still be the clause: a state
         * read by a trigger and a condition alike scores alike, while a change ("יורדת") leaves a condition's words
         * short by more.
         */
        const val CONDITION_MARGIN = 0.03
    }
}
