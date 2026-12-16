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
    TEXT, NUMBER, INTEGER, PERCENT, DURATION, TIME, DATE, DATETIME, WEEKDAYS, BOOLEAN, ENUM,
    CONTACT, APP, PLACE, LIST, PHONE, URL,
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
    /** Words that are never split into proclitic + stem ("בית", "לחם", "מים"). */
    val traps: Set<String> = emptySet(),
    /** Fuzzy substitution costs, keyed by the two letters in any order ("כח" to 0.3). */
    val confusions: Map<String, Double> = emptyMap(),
) {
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
        traps = traps + other.traps,
        confusions = confusions + other.confusions,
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
)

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
)

interface Recognizer {
    /** Ranked single-tool interpretations (best first), at most [RecognitionContext.maxResults]. */
    fun recognize(text: String, context: RecognitionContext): List<Interpretation>

    /** Multi-part reading of [text], or null when the request has a single part. */
    fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation?
}
