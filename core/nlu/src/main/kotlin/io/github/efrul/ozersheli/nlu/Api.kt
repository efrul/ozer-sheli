package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer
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

/**
 * How a bare time ("בשמונה") is placed in the day, and for a `date` slot which dates it reads. See
 * docs/nlu/stage1-rules.md §4.
 */
enum class TimePreference {
    FUTURE,
    MORNING,
    DAYTIME,

    /**
     * For [SlotType.DATE]: only a day of a month, Hebrew or Gregorian ("כ״ו בטבת", "5 בינואר", "15/1"), and not a
     * weekday or a day said relative to today ("שבת", "מחר"). For a question about a date, whose words a named day
     * ("לשבת") would otherwise read too.
     */
    CALENDAR,
}

data class SlotSpec(
    val type: SlotType,
    val required: Boolean = false,
    /** For [SlotType.ENUM]: key in [Lexicon.lists] (core:skills qualifies pack lists as "<packId>/<name>"). */
    val list: String? = null,
    val prefer: TimePreference = TimePreference.FUTURE,
    /**
     * The kind of names the value is ([Known]): with names of that kind in [RecognitionContext.known], a reading whose
     * value is one of them ranks above an equal one, and a reading whose value is none of them ranks lower (U64,
     * docs/nlu/stage1-rules.md §2.4). An [SlotType.APP] slot is [Known.APPS] without saying so.
     */
    val known: String? = null,
    /**
     * Whether the value must be one of the [known] names: a reading whose value is none of them is none at all, also
     * when the device does not say which names there are. For a sentence that would take anything ("תפעילו {artist}"),
     * or with the name next to a free text, without a word that says what it is: "תוסיפו לסידורים לקנות מתנה" is the list
     * "סידורים" and what goes into it. One name may be new, that of a list before a colon ("לרשימה סידורים: …").
     */
    val knownOnly: Boolean = false,
    /**
     * For [SlotType.DATETIME]: the value also says how it was said, [SlotValue.DateTime.dayOnly] and
     * [SlotValue.DateTime.calendar]. For what differs without a time, like an event of a calendar. For [SlotType.TEXT]:
     * the value is every word of it, with the fillers at its edges that a text otherwise goes without ("שלום" of
     * "כשאני אומר שלום בית"). For words that are kept to be said again.
     * For [SlotType.TIME]: the value also says which other hour it may be, [SlotValue.Time.other]. For an hour that what is
     * there already tells: a meeting at four that is put off to eight.
     * For [SlotType.WEEKDAYS]: only days said without a word that repeats them ("כל", "בימי").
     */
    val asSaid: Boolean = false,
    /**
     * Whether the tool has a question for the value. A [required] one without a question has to be in the request: a
     * reading that lacks it ranks lower ("רכבת מחיפה" is no trip home, though "רכבת מחיפה הביתה" is).
     */
    val asked: Boolean = true,
    /**
     * For an optional [SlotType.TEXT]: whether it says which of several things the tool is about ("ביטול תזכורת"), so that
     * without it the tool takes another one. When such a tool was only guessed, the words after what it is about are the
     * value ([Recognizer.readAs]), and a request that does not say what it is about is asked.
     */
    val which: Boolean = false,
    /**
     * Whether the value may be said by a zman ("שעה לפני הזריחה", [Zmanim]). The recognizer sets it itself: for every
     * [SlotType.DATETIME], and for the [SlotType.TIME] of a tool that does its thing once. In one that repeats, today's
     * sunset would be the hour of every day.
     */
    val byZmanim: Boolean = false,
    /**
     * For [SlotType.DATETIME]: whether the value is only the day, or a part of it ("מחר בערב"), and never an hour. The
     * recognizer sets it itself for an [asSaid] slot of a tool that has the hour or another day apart: "מעשר עד אחת |
     * עשרה" is no day, and "בשני ורביעי" does not start at two.
     */
    val dayAlone: Boolean = false,
) {
    /** The kind of names the value is ([Known]), or null when any value goes. */
    val kindOfNames: String? get() = known ?: if (type == SlotType.APP) Known.APPS else null
}

/** The calendar a day of a month was said by: "כ״ו בטבת" or "5 בינואר". */
enum class SaidCalendar { HEBREW, GREGORIAN }

/** Kinds of names the device knows, for [SlotSpec.known]. */
object Known {
    /** The installed apps ([RecognitionContext.apps]). */
    const val APPS = "apps"

    /** The names of the saved automations. */
    const val AUTOMATIONS = "automations"

    /** The names of the places the user saved, besides home and work. */
    const val PLACES = "places"

    /** The names of the people in the contacts. */
    const val CONTACTS = "contacts"

    /** The names of the bus stops the user asked about before. */
    const val STOPS = "stops"

    /** The names of the user's lists ("סידורים"). */
    const val LISTS = "lists"

    /** The titles of the user's notes ("רעיונות"). */
    const val NOTES = "notes"

    /**
     * The artists in the music on the phone, and those that its player was seen to have. Not all music is there, so a
     * name that is none of them says nothing.
     */
    const val ARTISTS = "artists"

    /** The names of the synagogues the user saved. */
    const val SHULS = "shuls"

    /**
     * Places that are where to go with no other word beside them: a town, a street and a house, a site by its kind. They
     * are the same on every phone, so the recognizer knows them itself ([RecognitionContext.known] has none). Only a
     * sentence with no word of its own ("ל{destination}") asks for one: in any other a place may have any name.
     */
    const val ADDRESSES = "addresses"
}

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
    /** What the tool is called: said alone, a name is a request for it ("ניווט ליעד", docs/nlu/stage1-rules.md §2.8). */
    val names: List<String> = emptyList(),
    /** The tool never runs before the user agrees to it, as one that sends a message: it can be one for each person. */
    val asksFirst: Boolean = false,
    /** What it changes can be put back later: it may be asked for a while ("לעשרים דקות", "עד שש", §5). */
    val restorable: Boolean = false,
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
    /**
     * Fillers that are skipped only at the start of a request, before anything but other fillers and punctuation:
     * "טוב, תזכירו לי…", "היי עוזר". Elsewhere they are words ("יום טוב", "כשאני אומר שלום"). Global only.
     */
    val leadingFillers: Set<String> = emptySet(),
    /**
     * Fillers that are skipped only at the end of a request, after which come only fillers and punctuation: "…, תודה".
     * Elsewhere they are words ("תכתבו תודה רבה לדנה"). Global only.
     */
    val trailingFillers: Set<String> = emptySet(),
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
    /**
     * Words that people say. One of them is what it is, and not a misspelling of a word it resembles: "קניון" is not
     * "קנינו". Global only. See docs/nlu/stage1-rules.md §3.1.
     */
    val words: Set<String> = emptySet(),
    /**
     * Names of places that people go to and leave from: "תל אביב", "גילה", "חוף הכרמל". They tell where the name of a
     * place ends, "ליבנה | מאשקלון", and are not all the places there are. Global only. See docs/nlu/stage1-rules.md §3.
     */
    val places: Set<String> = emptySet(),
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
        leadingFillers = leadingFillers + other.leadingFillers,
        trailingFillers = trailingFillers + other.trailingFillers,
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
        words = words + other.words,
        places = places + other.places,
    )
}

/** A value captured for a slot. [raw] is the original text span the value came from. */
sealed interface SlotValue {
    val raw: String

    data class Text(val value: String, override val raw: String = value) : SlotValue
    data class Number(val value: Double, override val raw: String) : SlotValue
    data class Duration(val seconds: Long, override val raw: String) : SlotValue

    /** With [SlotSpec.asSaid], [other] is the hour that was as much said: "לשמונה" is 08:00 and 20:00. */
    data class Time(val time: LocalTime, override val raw: String, val other: LocalTime? = null) : SlotValue
    data class Date(val date: LocalDate, override val raw: String) : SlotValue

    /**
     * With [SlotSpec.asSaid], [dayOnly] is a day said without a time, whose hour in [dateTime] nobody asked for, and
     * [calendar] is the one its date was said by, or null for a day said otherwise ("מחר", "ביום שלישי").
     */
    data class DateTime(
        val dateTime: LocalDateTime,
        override val raw: String,
        val dayOnly: Boolean = false,
        val calendar: SaidCalendar? = null,
    ) : SlotValue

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
    /**
     * Parts of the request that carry a value (a time, a duration, a date, a number) and went into no slot, as said
     * ("לעשרים דקות" in "תשתיקו את הטלפון לעשרים דקות"). Such a reading is not run as it is (U12,
     * docs/nlu/stage1-rules.md §3.2): the assistant says what it understood and asks about the rest.
     */
    val unparsed: List<String> = emptyList(),
    /**
     * Words of the request that went nowhere and may make it another one: those that no sentence of any tool has ("סלון"
     * of "תכבו את האור בסלון", which is not about the torch), "לא", "תבטלו", and what comes after "של". A word that
     * only this tool has no use for ("אפשר לדעת מה השעה") is none.
     */
    val strange: List<String> = emptyList(),
    /** How specific the reading is, when the recognizer knows (the rules engine does). */
    val specificity: Specificity? = null,
    /**
     * A condition said in the negative ("אם זה לא שבת", "אלא אם זה שבת"): it holds when its tool's condition does not.
     * Only the conditions of a [CompoundInterpretation] are negated.
     */
    val negated: Boolean = false,
    /**
     * What goes into a list holds the command of another request: "חלב ותתקשר" of "תוסיף חלב ותתקשר לאמא". A list takes
     * any words, so this reading is as clear as that of one item, and the parts of the request are to be looked for as
     * well ([Recognizer.recognizeCompound], docs/nlu/stage1-rules.md §5). So is a text that starts with one: "ותתקשר
     * לסבתא" of "תבטל את התזכורת ותתקשר לסבתא", and a message to two people ("לאמא ולאבא").
     */
    val mayBeSeveral: Boolean = false,
    /**
     * Words of the request that the sentence does not have, without those that lead into it ("אפשר לדעת מה השעה"): they
     * may change what is asked ("מה השעה בלונדון").
     */
    val leftOut: List<String> = emptyList(),
    /**
     * The request is only where to go ([Known.ADDRESSES]): "חיפה", "הרצל 14 חולון", "מחיפה לירושלים". Tools for that are
     * alike in it, and are what is offered.
     */
    val isAddress: Boolean = false,
)

/**
 * How specific a reading is (docs/nlu/stage1-rules.md §3.2): [typedSlots] values read as times, numbers, list entries
 * and so on, [freeWords] input words left to free-text or entity slots, and [literalWords] template words and
 * proclitics matched.
 */
data class Specificity(
    val typedSlots: Int = 0,
    val freeWords: Int = 0,
    val literalWords: Int = 0,
    /** Typed values that are items of a closed list ("שבת", "ט״ו בשבט" of the holidays), among [typedSlots]. */
    val listItems: Int = 0,
    /** All of the tool's sentence was said: no word, letter or value that it must have is missing. */
    val whole: Boolean = false,
    /** Free texts that start with a word that the template gives: "{text:to_do}". */
    val headed: Int = 0,
    /** Those of [headed] that are this word alone, "לצאת". Each is still one of [freeWords]. */
    val heads: Int = 0,
) {
    /** Words the template accounts for itself: as template words or as typed values. */
    val anchored: Int get() = typedSlots + literalWords

    /**
     * True when this reading is more specific than [other]: it leaves no more words to free text, accounts for at
     * least as many itself, and is ahead on one of these, or else matches more of them as the template's own words
     * ("מה התאריך העברי היום": the word "היום" written in the template beats a date slot that happens to read it), or
     * as items of a closed list ("מתי ט״ו בשבט": the holiday by its name beats a date slot that reads its date).
     */
    fun dominates(other: Specificity): Boolean {
        if (!covers(other)) return false
        return freeWords < other.freeWords || anchored > other.anchored || literalWords > other.literalWords ||
            listItems > other.listItems
    }

    /**
     * True when this reading leaves no more words to free text than [other] and accounts for at least as many. Between two
     * that have a text with a given first word, that word alone is not free: "שעתיים לפני הטיסה לצאת" is an event and what
     * to do before it, more than an event of the name "טיסה לצאת".
     */
    fun covers(other: Specificity): Boolean {
        val given = headed > 0 && other.headed > 0
        val free = if (given) freeWords - heads else freeWords
        val others = if (given) other.freeWords - other.heads else other.freeWords
        return free <= others && anchored >= other.anchored
    }
}

data class RecognitionContext(
    /** Reference time for relative dates and times. */
    val now: LocalDateTime,
    /** Tool of the previous request (for follow-ups such as "ותוסיף גם לחם"). */
    val lastToolId: String? = null,
    /** Restrict matching to these kinds (null = all). */
    val kinds: Set<IntentKind>? = null,
    val maxResults: Int = 5,
    /** The apps installed on the device: a template that is only an app slot (`{app}`) matches one of their names. */
    val apps: InstalledApps = InstalledApps.NONE,
    /**
     * Other names the device knows, by kind ([Known]): the saved automations. A kind that is missing is not known; a
     * kind with no names is known to have none.
     */
    val known: Map<String, InstalledApps> = emptyMap(),
    /** When the zmanim are where the user is, for a request that says a time by one ("לפני השקיעה"); null: not known. */
    val zmanim: Zmanim? = null,
) {
    /** The names of [kind] ([Known]) that the device knows, or null when it does not know them. */
    fun names(kind: String): InstalledApps? = if (kind == Known.APPS) apps.takeUnless { it.isEmpty } else known[kind]
}

/**
 * The names of the apps installed on the device, their labels and the names people call them by ("וואטסאפ",
 * "Waze"), kept as the matcher compares words: normalized, final letters folded ([HebrewNormalizer.key]).
 *
 * A template that is only an app slot (`{app}`) matches a request that is one of these names and nothing else, so
 * "מחשבון" alone opens the calculator while "עומר אדם" stays no app (docs/nlu/stage1-rules.md §2.3). Without names it
 * matches nothing. Build it once when the list of apps changes, and pass the same instance with every request.
 */
open class InstalledApps(names: Iterable<String>) {
    private val keys = HashSet<String>()
    private val skeletons = HashSet<String>()

    /** The names of several words, by their words. */
    private val several = LinkedHashMap<List<String>, String>()

    /** Words in the longest name: no longer span is looked up. */
    open val maxWords: Int get() = longest

    private val longest: Int

    init {
        var longest = 0
        for (name in names) {
            val words = wordsOf(name)
            if (words.isEmpty()) continue
            keys += words.joinToString(" ")
            if (words.size > 1) several.putIfAbsent(words, name.trim())
            skeletonOf(words)?.let { skeletons += it }
            longest = maxOf(longest, words.size)
        }
        this.longest = longest
    }

    /** True when there are no names: the device's apps are not known. */
    open val isEmpty: Boolean get() = keys.isEmpty()

    /**
     * How far [words] (as the tokenizer gives them) are from an installed app's name: 0.0 when they are one exactly,
     * also after an article ("המצלמה"), [SKELETON_PENALTY] when only the spelling differs ("ספוטיפי" for "ספוטיפיי",
     * ktiv male and haser; only in names of 5 letters or more, each word at least 4), or null when they name no
     * installed app.
     */
    open fun distance(words: List<String>): Double? {
        if (words.isEmpty() || words.size > maxWords) return null
        val keyed = words.map { HebrewNormalizer.key(it) }
        val first = keyed[0]
        val bare = if (first.length > 2 && first[0] == ARTICLE) listOf(first.substring(1)) + keyed.drop(1) else null
        if (keyed.joinToString(" ") in keys || bare?.joinToString(" ") in keys) return 0.0
        val skeleton = skeletonOf(keyed) ?: return null
        if (skeleton in skeletons || bare?.let { skeletonOf(it) } in skeletons) return SKELETON_PENALTY
        return null
    }

    /**
     * The name that [words] are but for the first word, which only starts with the same letter: "ממש ירקות" is how the speech
     * engine heard "ציוד לטיול". Null when there is none, or more than one, and when the first word is a name of its own.
     */
    fun near(words: List<String>): String? {
        val keyed = words.map { HebrewNormalizer.key(it) }
        val first = keyed.firstOrNull()?.takeIf { it !in keys } ?: return null
        val rest = keyed.drop(1).takeIf { it.any { word -> word.length >= MIN_SKELETON_WORD } } ?: return null
        fun isNear(name: List<String>) = name.drop(1) == rest && name[0] != first && name[0][0] == first[0]
        return several.filterKeys(::isNear).values.distinct().singleOrNull()
    }

    companion object {
        /** No installed apps known: templates that are only an app slot match nothing. */
        val NONE = InstalledApps(emptyList())

        /** The cost of a name matched by its skeleton only, as for template words (stage1-rules.md §3.1). */
        const val SKELETON_PENALTY = 0.1

        private const val ARTICLE = 'ה'

        /**
         * Shorter names are compared exactly: their skeletons are too often another word's ("יומן" and "ימין"). A
         * request that is a whole name has no other words to tell them apart.
         */
        private const val MIN_SKELETON_LETTERS = 5

        /** So are names with a word this short or shorter: "טוק טוק" is no "טיק טוק". */
        private const val MIN_SKELETON_WORD = 4

        private fun wordsOf(name: String): List<String> =
            Tokenizer.tokenize(name).filter { it.type != TokenType.PUNCT }.map { HebrewNormalizer.key(it.text) }

        private fun skeletonOf(keys: List<String>): String? {
            if (keys.sumOf { it.length } < MIN_SKELETON_LETTERS) return null
            if (keys.any { it.length < MIN_SKELETON_WORD }) return null
            return keys.joinToString(" ") { HebrewNormalizer.skeleton(it) }
        }
    }
}

enum class CompoundKind { IMMEDIATE, AUTOMATION }

enum class Repeat { ONCE, ALWAYS }

/**
 * A request with several parts: sequence, immediate condition or trigger. See docs/nlu/stage1-rules.md §5.
 *
 * [marked]: a word says when the steps are done or whether they are ("כשאגיע הביתה", "אם הסוללה חלשה"). Without one it is
 * only read that way: that "תדליק את הפנס בשבע" waits for an hour, or that a "ו" starts another request.
 *
 * [said]: the words of each of [steps], when they are known.
 *
 * [leftOut]: words that say when the automation holds, and that no condition says ("מחר" of "כשאמא מתקשרת מחר תדליק את
 * הפנס"). As with [Interpretation.unparsed], it is not saved as it is: the assistant asks whether to do without them.
 *
 * [putBack]: when the trigger is over, what the steps changed goes back to what it was ("ותחזיר כשאני יוצא").
 *
 * [askFirst]: the automation asks each time before its steps run ("תשאל אותי אם להדליק את הפנס").
 */
data class CompoundInterpretation(
    val kind: CompoundKind,
    val trigger: Interpretation? = null,
    val conditions: List<Interpretation> = emptyList(),
    val steps: List<Interpretation>,
    val repeat: Repeat = Repeat.ONCE,
    val score: Double,
    val marked: Boolean = false,
    val said: List<String> = emptyList(),
    val leftOut: List<String> = emptyList(),
    val putBack: Boolean = false,
    val askFirst: Boolean = false,
)

data class NluConfig(
    val executeThreshold: Double = 0.85,
    val marginThreshold: Double = 0.08,
    val suggestThreshold: Double = 0.60,
    /** The most parts of a compound request: a trigger, conditions and steps ([CompoundInterpretation]). */
    val maxSegments: Int = 6,
    val splitPenalty: Double = 0.05,
    /** [Recognizer.recognize] drops interpretations that score below this. */
    val minScore: Double = 0.5,
    /** The tools of a [Guess] are offered when the first of them is at least this likely ([offers]). */
    val offerThreshold: Double = 0.20,
    /** Any other tool is offered only when a [Guess] that knows it finds it at least this likely. */
    val alsoOfferThreshold: Double = 0.02,
    /** When a [Guess] is this sure that the reading that would run is not what was meant, the assistant asks ([doubts]). */
    val askThreshold: Double = 0.90,
    /** A whole sentence with no free words is not doubted from this score ([isExact]). */
    val exactThreshold: Double = 0.95,
) {
    /**
     * True when [top] can run without asking "did you mean" (docs/nlu/stage1-rules.md §3.2). It must score at least
     * [executeThreshold], and either lead [runnerUp] (the best reading of another tool) by [marginThreshold], or score
     * at least as high and be more specific ([Specificity.dominates]): a generic tool that swallows the same words as
     * free text ("תפתח את {app}" for "תפתח את יומן השיחות") does not make a specific match ambiguous. A complete
     * reading also beats one that lacks a required value, when it accounts for the same words ([Specificity.covers]):
     * "מה התאריך העברי" is today's date, not a conversion still waiting for its date. When both lack one, so does the
     * reading whose sentence was said in full ([Specificity.whole]): "מתי הרכבת" is the sentence that asks at which
     * station, and only a part of "מתי הרכבת הביתה".
     */
    fun isClearWinner(top: Interpretation, runnerUp: Interpretation?): Boolean {
        if (top.score < executeThreshold) return false
        if (top.unparsed.isNotEmpty()) return false
        if (runnerUp == null) return true
        val margin = top.score - runnerUp.score
        if (margin >= marginThreshold) return true
        if (margin < 0.0) return false
        val mine = top.specificity ?: return false
        val theirs = runnerUp.specificity ?: return false
        if (mine.dominates(theirs)) return true
        if (runnerUp.missing.isEmpty() || !mine.covers(theirs)) return false
        return top.missing.isEmpty() || (mine.whole && !theirs.whole)
    }

    /**
     * The tools to ask about ("התכוונתם ל…?") when no reading runs, best first, at most [MAX_OFFERS]
     * (docs/nlu/learned-layer.md §4). [read] are the tools that the rules would offer, best first.
     *
     * The first tool of the [guess] and the first of [read] lead; the rest are the guess's and then the rules', without
     * those that the guess finds unlikely. A guess that is not sure of anything offers nothing of its own, and what it
     * finds unlikely is then not offered at all: "ספר לי בדיחה" is like "ספר לי מה בחדשות" to the rules alone. What the
     * guess does not know stays: a tool of a pack that was just installed, and [named], tools that were read because the
     * request says a name of this device.
     */
    fun offers(read: List<String>, guess: Guess?, named: Set<String> = emptySet()): List<String> {
        val known = guess?.tools.orEmpty().associate { it.toolId to it.probability }
        fun mayBe(toolId: String) = toolId in named || (known[toolId] ?: 1.0) >= alsoOfferThreshold
        val likely = guess?.tools?.takeIf { it.isNotEmpty() && it.first().probability >= offerThreshold }
            ?: return read.filter(::mayBe).take(MAX_OFFERS)
        val guessed = likely.take(MAX_OFFERS).map { it.toolId }
        val leading = guessed.take(1) + read.take(1)
        return (leading + (guessed.drop(1) + read.drop(1)).filter(::mayBe)).distinct().take(MAX_OFFERS)
    }

    /**
     * Whether [guess] is sure that a request is about another tool than [toolId], which the rules are about to run, or
     * about none: "הוסף אירוע לאפליקציית היומן" reads as a list named "אפליקציית היומן", and "תעשה לי כוס קפה" as
     * skipping to the next song. The assistant then asks. That no tool fits is believed only of a guess that knows
     * [toolId]: a pack that was just installed is still being learned.
     */
    fun doubts(toolId: String, guess: Guess?): Boolean {
        if (guess == null) return false
        val other = guess.tools.firstOrNull { it.toolId != toolId }?.probability ?: 0.0
        val none = if (guess.tools.any { it.toolId == toolId }) guess.none else 0.0
        return other + none >= askThreshold
    }

    /**
     * Whether [guess] is so sure of the tool of [top] that it runs, though the sentence alone was not enough: "אפשר לדעת מה
     * השעה". Two ways of reading a request that agree are more than each of them. Not when a word that was left out may
     * make it another request ([Interpretation.strange]): the guess does not see that "מה השעה בלונדון" asks for more.
     * [asksOnly]: the tool only answers. One that does something must say where its free words come from.
     */
    fun agrees(top: Interpretation, guess: Guess?, asksOnly: Boolean): Boolean {
        val sure = guess?.tools?.firstOrNull()?.takeIf { it.toolId == top.toolId } ?: return false
        if (sure.probability < askThreshold || top.score < suggestThreshold) return false
        if (top.unparsed.isNotEmpty() || top.strange.isNotEmpty()) return false
        val specificity = top.specificity ?: return asksOnly
        return asksOnly || specificity.whole || specificity.freeWords == 0
    }

    /**
     * Whether [reading] is a whole sentence of its tool, word for word, with no free words: "מה חדש בוואטסאפ" is the
     * messages, whatever the words remind the guess of. It is not doubted ([doubts]).
     */
    fun isExact(reading: Interpretation): Boolean = reading.score >= exactThreshold && reading.leftOut.isEmpty() &&
        reading.specificity?.let { it.whole && it.freeWords == 0 } == true

    companion object {
        /** How many tools are offered together. */
        const val MAX_OFFERS = 3
    }
}

interface Recognizer {
    /** Ranked single-tool interpretations (best first), at most [RecognitionContext.maxResults]. */
    fun recognize(text: String, context: RecognitionContext): List<Interpretation>

    /** Multi-part reading of [text], or null when the request has a single part. */
    fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation?

    /**
     * [text] as a request for [toolId], a tool that was guessed ([ToolGuesser]) and whose sentences do not read it: the
     * values it says in words of their own kind, wherever they stand (a time, a number, an item of a list), and in
     * [Interpretation.missing] what is left to ask for. A text, a contact or a place is where [guesser] finds it
     * ([ToolGuesser.locate]). The score is 0: no sentence was matched. Null when the tool is not known.
     */
    fun readAs(
        toolId: String,
        text: String,
        context: RecognitionContext,
        guesser: ToolGuesser? = null,
    ): Interpretation? = null
}

/**
 * Guesses which tool a request is about, from requests that it learned (docs/nlu/learned-layer.md). Unlike a
 * [Recognizer] it reads no values, so its tools are only offered: they never run without being asked about.
 */
fun interface ToolGuesser {
    fun guess(text: String): Guess

    /**
     * Where [words], a request for [toolId], say its value of [type], a free text or a name: at most [most] words, and none
     * of [taken], which say other values. Null when it says none, and when the guesser does not know.
     */
    fun locate(toolId: String, type: SlotType, words: List<String>, taken: Set<Int>, most: Int): ValueSpan? = null
}

/**
 * The [words] of a request that say a value.
 *
 * @property afterLetter whether the value starts after the first letter of the first word: "סבתא" of "לסבתא".
 */
data class ValueSpan(val words: IntRange, val afterLetter: Boolean)

/**
 * What a [ToolGuesser] makes of a request.
 *
 * @property tools every tool that it knows, the likeliest first. Some may not be installed.
 * @property none how likely it is that no tool answers the request.
 */
data class Guess(val tools: List<LikelyTool>, val none: Double) {
    companion object {
        /** Of a request without words. */
        val NOTHING = Guess(emptyList(), none = 1.0)
    }
}

/** A tool and how likely it is, from 0 to 1. */
data class LikelyTool(val toolId: String, val probability: Double)
