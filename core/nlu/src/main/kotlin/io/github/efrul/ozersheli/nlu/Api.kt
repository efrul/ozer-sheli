package io.github.efrul.ozersheli.nlu

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/*
 * Public contract of core:nlu (stage 1, rules). Spec: docs/nlu/stage1-rules.md.
 * core:skills builds [IntentSpec]s and a [Lexicon] from packs and nlu-data; core:engine turns results into plans.
 * Additive changes are fine; breaking changes need an ADR.
 */

enum class IntentKind { ACTION, QUERY, TRIGGER, CONDITION }

enum class SlotType {
    TEXT,
    NUMBER,
    INTEGER,
    PERCENT,
    DURATION,
    TIME,
    DATE,
    DATETIME,
    WEEKDAYS,
    BOOLEAN,
    ENUM,
    CONTACT,
    APP,
    PLACE,
    LIST,
    PHONE,
    URL,

    /** Spoken arithmetic: numbers joined by operators ("15 כפול 4", "שורש של 81"), captured as said. */
    EXPRESSION,
    ;

    /** Entity slots are captured as text and resolved at execution time (contacts, apps, places, user lists). */
    val isEntity: Boolean get() = this == CONTACT || this == APP || this == PLACE || this == LIST

    companion object {
        fun parse(value: String): SlotType? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/** How a bare time ("בשמונה") is placed in the day. See docs/nlu/stage1-rules.md §4. */
enum class TimePreference { FUTURE, MORNING, DAYTIME }

data class SlotSpec(
    val type: SlotType,
    val required: Boolean = false,
    /** For [SlotType.ENUM]: key in [Lexicon.lists] (core:skills qualifies pack lists as "<packId>/<name>"). */
    val list: String? = null,
    val prefer: TimePreference = TimePreference.FUTURE,
)

/** One tool as the recognizer sees it. */
data class IntentSpec(
    val toolId: String,
    val kind: IntentKind = IntentKind.ACTION,
    /** Hebrew templates in ozer-sentences/1 syntax. */
    val sentences: List<String>,
    val slots: Map<String, SlotSpec> = emptyMap(),
    /** Tie-break between equal scores: bundled/official packs get a higher priority than imported ones. */
    val priority: Int = 0,
    /**
     * The tool's own pack lexicon (the pack's `lexicon:` section). It is an overlay used only for this tool's templates
     * ([Lexicon.overlay]): other packs never see its verbs, rules, fillers or lists. Tools of one pack share it.
     */
    val lexicon: Lexicon = Lexicon(),
)

data class VerbForms(
    /** Future, 2nd person m/f/pl: תזכיר, תזכירי, תזכירו. */
    val fut: List<String> = emptyList(),
    /** Imperative: הזכר, הזכירי, הזכירו. */
    val imp: List<String> = emptyList(),
    /** Infinitive: להזכיר. */
    val inf: List<String> = emptyList(),
) {
    val all: List<String> get() = fut + imp + inf
}

data class ListEntry(val id: String, val synonyms: List<String>)

/** Language data. The global lexicon (nlu-data/he) plus every pack's `lexicon:` section, merged. */
data class Lexicon(
    val verbs: Map<String, VerbForms> = emptyMap(),
    /** Named template fragments, referenced as `<name>` in sentences. */
    val rules: Map<String, String> = emptyMap(),
    /** Skippable words and phrases ("בבקשה", "אני רוצה ש"). */
    val fillers: Set<String> = emptySet(),
    /** Enum lists for [SlotType.ENUM] slots. */
    val lists: Map<String, List<ListEntry>> = emptyMap(),
    /** Sequence connectors: "ואז", "ואחר כך", "וגם". */
    val sequenceConnectors: List<String> = emptyList(),
    /** Trigger markers that make an automation: "כש", "כאשר", "ברגע ש", "בכל פעם ש". */
    val triggerMarkers: List<String> = emptyList(),
    /** Markers of an immediate condition: "אם". */
    val conditionMarkers: List<String> = emptyList(),
    /** Markers of a condition that holds when its clause does not: "אלא אם", "אלא אם כן". */
    val unlessMarkers: List<String> = emptyList(),
    /**
     * Words that say a clause in the negative: "לא", "אין", "אל". A condition clause with one holds when its tool's
     * condition does not ("אם זה לא שבת"), and a part of a sequence that starts with one is not read as a command.
     */
    val negations: List<String> = emptyList(),
    /** Words that are never split into proclitic + stem ("בית", "לחם", "מים"). */
    val traps: Set<String> = emptySet(),
    /**
     * Fuzzy edit costs. A two-letter key is a substitution cost for that pair in any order ("כח" to 0.3);
     * a one-letter key is the insertion/deletion cost of that letter ("ו" to 0.25). Other edits cost 1.
     */
    val confusions: Map<String, Double> = emptyMap(),
    /** Markers that make a trigger or condition repeat (`Repeat.ALWAYS`): "בכל פעם ש", "כל פעם ש", "תמיד". */
    val repeatMarkers: List<String> = emptyList(),
    /**
     * Words that make an automation repeat when they are in its trigger's clause, and stay part of it: "כל" ("כל יום
     * בשבע"), "בכל" ("בכל ערב שבת"), "בימי" ("בימי חול").
     */
    val recurringWords: List<String> = emptyList(),
) {
    /**
     * The lexicon one pack's templates see: this (global) lexicon plus [pack]'s entries. A pack adds and never replaces:
     * verb forms with the same name are unioned, a rule with the same name becomes an alternative of the global one
     * (`(global|pack)`), fillers are unioned, and a list with the same name gets the pack's extra entries.
     * Connectors, markers, traps and confusions stay global. See docs/nlu/stage1-rules.md §2.2.
     */
    fun overlay(pack: Lexicon): Lexicon {
        if (pack.verbs.isEmpty() && pack.rules.isEmpty() && pack.fillers.isEmpty() && pack.lists.isEmpty()) return this
        return copy(
            verbs = (verbs.keys + pack.verbs.keys).associateWith { key ->
                val a = verbs[key] ?: VerbForms()
                val b = pack.verbs[key] ?: VerbForms()
                VerbForms((a.fut + b.fut).distinct(), (a.imp + b.imp).distinct(), (a.inf + b.inf).distinct())
            },
            rules = rules + pack.rules.mapValues { (name, body) ->
                val global = rules[name]
                if (global == null || global == body) body else "($global|$body)"
            },
            fillers = fillers + pack.fillers,
            lists = lists + pack.lists.mapValues { (name, entries) ->
                val global = lists[name] ?: return@mapValues entries
                val ids = global.mapTo(HashSet()) { it.id }
                global + entries.filter { it.id !in ids }
            },
        )
    }

    /** Union of both lexicons; on conflicting rules/lists the [other] one wins, verb forms are unioned. */
    fun merge(other: Lexicon): Lexicon = Lexicon(
        verbs = (verbs.keys + other.verbs.keys).associateWith { key ->
            val a = verbs[key] ?: VerbForms()
            val b = other.verbs[key] ?: VerbForms()
            VerbForms((a.fut + b.fut).distinct(), (a.imp + b.imp).distinct(), (a.inf + b.inf).distinct())
        },
        rules = rules + other.rules,
        fillers = fillers + other.fillers,
        lists = lists + other.lists,
        sequenceConnectors = (sequenceConnectors + other.sequenceConnectors).distinct(),
        triggerMarkers = (triggerMarkers + other.triggerMarkers).distinct(),
        conditionMarkers = (conditionMarkers + other.conditionMarkers).distinct(),
        unlessMarkers = (unlessMarkers + other.unlessMarkers).distinct(),
        negations = (negations + other.negations).distinct(),
        traps = traps + other.traps,
        confusions = confusions + other.confusions,
        repeatMarkers = (repeatMarkers + other.repeatMarkers).distinct(),
        recurringWords = (recurringWords + other.recurringWords).distinct(),
    )
}

/** A value captured for a slot. [raw] is the original text span the value came from. */
sealed interface SlotValue {
    val raw: String

    data class Text(val value: String, override val raw: String = value) : SlotValue
    data class Number(val value: Double, override val raw: String) : SlotValue
    data class Duration(val seconds: Long, override val raw: String) : SlotValue
    data class Time(val time: LocalTime, override val raw: String) : SlotValue
    data class Date(val date: LocalDate, override val raw: String) : SlotValue
    data class DateTime(val dateTime: LocalDateTime, override val raw: String) : SlotValue
    data class Weekdays(val days: Set<DayOfWeek>, override val raw: String) : SlotValue
    data class Bool(val value: Boolean, override val raw: String) : SlotValue
    data class Enum(val id: String, override val raw: String) : SlotValue

    /** Contact, app, place or user list: resolved at execution time. */
    data class Entity(val type: SlotType, val query: String, override val raw: String = query) : SlotValue
}

enum class Source { RULES, MODEL, PLANNER }

data class Interpretation(
    val toolId: String,
    val params: Map<String, SlotValue>,
    /** 0..1. See docs/nlu/stage1-rules.md §3. */
    val score: Double,
    val source: Source = Source.RULES,
    /** The template that matched, for explanations and debugging. */
    val matchedSentence: String? = null,
    /** Required slots that were not found. */
    val missing: List<String> = emptyList(),
    /** How specific the reading is, when the recognizer knows (the rules engine does). */
    val specificity: Specificity? = null,
    /**
     * A condition said in the negative ("אם זה לא שבת", "אלא אם זה שבת"): it holds when its tool's condition does not.
     * Only the conditions of a [CompoundInterpretation] are negated.
     */
    val negated: Boolean = false,
)

/**
 * How specific a reading is (docs/nlu/stage1-rules.md §3.2): [typedSlots] values read as times, numbers, list entries
 * and so on, [freeWords] input words left to free-text or entity slots, and [literalWords] template words and
 * proclitics matched.
 */
data class Specificity(val typedSlots: Int = 0, val freeWords: Int = 0, val literalWords: Int = 0) {
    /** Words the template accounts for itself: as template words or as typed values. */
    val anchored: Int get() = typedSlots + literalWords

    /**
     * True when this reading is more specific than [other]: it leaves no more words to free text, accounts for at
     * least as many itself, and is ahead on one of these, or else matches more of them as the template's own words
     * ("מה התאריך העברי היום": the word "היום" written in the template beats a date slot that happens to read it).
     */
    fun dominates(other: Specificity): Boolean {
        if (!covers(other)) return false
        return freeWords < other.freeWords || anchored > other.anchored || literalWords > other.literalWords
    }

    /** True when this reading leaves no more words to free text than [other] and accounts for at least as many. */
    fun covers(other: Specificity): Boolean = freeWords <= other.freeWords && anchored >= other.anchored
}

data class RecognitionContext(
    /** Reference time for relative dates and times. */
    val now: LocalDateTime,
    /** Tool of the previous request (for follow-ups such as "ותוסיף גם לחם"). */
    val lastToolId: String? = null,
    /** Restrict matching to these kinds (null = all). */
    val kinds: Set<IntentKind>? = null,
    val maxResults: Int = 5,
)

enum class CompoundKind { IMMEDIATE, AUTOMATION }

enum class Repeat { ONCE, ALWAYS }

/** A request with several parts: sequence, immediate condition or trigger. See docs/nlu/stage1-rules.md §5. */
data class CompoundInterpretation(
    val kind: CompoundKind,
    val trigger: Interpretation? = null,
    val conditions: List<Interpretation> = emptyList(),
    val steps: List<Interpretation>,
    val repeat: Repeat = Repeat.ONCE,
    val score: Double,
)

data class NluConfig(
    val executeThreshold: Double = 0.85,
    val marginThreshold: Double = 0.08,
    val suggestThreshold: Double = 0.60,
    val maxSegments: Int = 3,
    val splitPenalty: Double = 0.05,
    /** [Recognizer.recognize] drops interpretations that score below this. */
    val minScore: Double = 0.5,
) {
    /**
     * True when [top] can run without asking "did you mean" (docs/nlu/stage1-rules.md §3.2). It must score at least
     * [executeThreshold], and either lead [runnerUp] (the best reading of another tool) by [marginThreshold], or score
     * at least as high and be more specific ([Specificity.dominates]): a generic tool that swallows the same words as
     * free text ("תפתח את {app}" for "תפתח את יומן השיחות") does not make a specific match ambiguous. A complete
     * reading also beats one that lacks a required value, when it accounts for the same words ([Specificity.covers]):
     * "מה התאריך העברי" is today's date, not a conversion still waiting for its date.
     */
    fun isClearWinner(top: Interpretation, runnerUp: Interpretation?): Boolean {
        if (top.score < executeThreshold) return false
        if (runnerUp == null) return true
        val margin = top.score - runnerUp.score
        if (margin >= marginThreshold) return true
        if (margin < 0.0) return false
        val mine = top.specificity ?: return false
        val theirs = runnerUp.specificity ?: return false
        if (mine.dominates(theirs)) return true
        return top.missing.isEmpty() && runnerUp.missing.isNotEmpty() && mine.covers(theirs)
    }
}

interface Recognizer {
    /** Ranked single-tool interpretations (best first), at most [RecognitionContext.maxResults]. */
    fun recognize(text: String, context: RecognitionContext): List<Interpretation>

    /** Multi-part reading of [text], or null when the request has a single part. */
    fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation?
}
