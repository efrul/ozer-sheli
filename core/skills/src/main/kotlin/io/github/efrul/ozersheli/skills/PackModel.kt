package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.TimePreference
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/*
 * The `ozer-pack/1` model. Spec: docs/skills-system/pack-format.md, schema: schemas/ozer-pack.schema.json.
 * Field names follow the YAML keys. Instances come from [PackLoader], which checks the closed schema first
 * (with readable errors) and then decodes with [PackJson]. Flexible shapes (examples as a string or an object,
 * intent extras as a string or a one-key object) have custom serializers that accept both forms and write the
 * shortest one.
 */

/** Format identifier of a pack manifest. */
const val PACK_FORMAT = "ozer-pack/1"

/** A skill pack: manifest, lexicon, enum lists and tools. */
@Serializable
data class Pack(
    val format: String = PACK_FORMAT,
    val id: String,
    val version: String,
    val engine: String,
    val name: LocalizedText,
    val description: LocalizedText? = null,
    /**
     * One line, for someone who does not know the pack yet: what can be done with it. The skills screen shows it under
     * the pack's name; `ozer validate` warns when it is longer than [PackValidator.MAX_SUMMARY] characters.
     */
    val summary: LocalizedText? = null,
    /** Default category of the pack's tools; must exist in `skills/categories.yaml`. */
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val author: String? = null,
    val license: String? = null,
    val homepage: String? = null,
    /** Every Android permission the pack's builtins or intents need. */
    val permissions: List<String> = emptyList(),
    /** Tool ids of other packs that this pack replaces on purpose. */
    val overrides: List<String> = emptyList(),
    /**
     * The raw `lexicon:` section (`{he: {verbs, rules, fillers}}`). Kept raw so core:nlu's lexicon parser can read it
     * (see [LexiconParser]); [PackLexicons] has a minimal standalone conversion.
     */
    val lexicon: JsonObject? = null,
    /** Enum lists by name. Enum params refer to them; the registry qualifies them as `<packId>/<name>`. */
    val lists: Map<String, List<ListItem>> = emptyMap(),
    val tools: List<Tool> = emptyList(),
) {
    fun tool(id: String): Tool? = tools.firstOrNull { it.id == id }
}

/** Text in several languages. `he` is required by the schema; `en` is optional. */
@Serializable
data class LocalizedText(val he: String? = null, val en: String? = null) {
    /** Hebrew text, else English, else an empty string. */
    val text: String get() = he ?: en ?: ""
}

/**
 * One value of an enum list with its synonyms. An item with [known] in place of an [id] stands for the names of that
 * kind the device knows (the user's saved places): the registry puts one item for each, with the name's own id, said in
 * the forms of [he], where `{name}` is the name ("ל{name}"). Without such names there is nothing in its place.
 */
@Serializable
data class ListItem(
    val id: String = "",
    val he: List<String> = emptyList(),
    val en: List<String> = emptyList(),
    val known: KnownKind? = null,
)

@Serializable
enum class ToolKind(val intentKind: IntentKind) {
    @SerialName("action")
    ACTION(IntentKind.ACTION),

    @SerialName("query")
    QUERY(IntentKind.QUERY),

    @SerialName("trigger")
    TRIGGER(IntentKind.TRIGGER),

    @SerialName("condition")
    CONDITION(IntentKind.CONDITION),
    ;

    /** The YAML spelling. */
    val key: String get() = name.lowercase()
}

@Serializable
enum class ConfirmPolicy {
    /** Runs at once (reversible actions). */
    @SerialName("never")
    NEVER,

    /** Asks only when the score is medium or there are several matches. */
    @SerialName("ambiguous")
    AMBIGUOUS,

    /** Always shows a preview first (sending messages, deleting). */
    @SerialName("always")
    ALWAYS,
    ;

    val key: String get() = name.lowercase()
}

/** A tool: one action or query with typed params, a way to run it, sentences and examples. */
@Serializable
data class Tool(
    val id: String,
    val kind: ToolKind = ToolKind.ACTION,
    val name: LocalizedText,
    val description: LocalizedText? = null,
    /** Defaults to the pack's category. */
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val params: Map<String, ParamSpec> = emptyMap(),
    val returns: Map<String, ReturnSpec> = emptyMap(),
    val run: RunSpec,
    val confirm: ConfirmPolicy? = null,
    val say: SaySpec? = null,
    val requires: Requirements? = null,
    /** Tools tried in order when this one cannot run (no app handles the intent, unmet requirements). */
    val fallback: List<String> = emptyList(),
    val sentences: Sentences? = null,
    val examples: List<Example> = emptyList(),
    val negatives: List<Negative> = emptyList(),
    /** Requests that only the learned layer learns from (pack-format.md §5.8): the sentences do not have to match them. */
    val phrasings: List<String> = emptyList(),
    /** Chips under the result card after the tool succeeded (pack-format.md §5.9). */
    val followups: List<FollowUpSpec> = emptyList(),
    /** The answer as rows (pack-format.md §5.10), one for each item of a list in the result. */
    val rows: RowsSpec? = null,
    /** The question that the answer ends with (pack-format.md §5.11): "לחייג לאחת מהן?". */
    val ask: LocalizedText? = null,
) {
    /** `confirm`, or the default by kind: `never` for queries, triggers and conditions, `ambiguous` for actions. */
    val effectiveConfirm: ConfirmPolicy
        get() = confirm ?: if (kind == ToolKind.ACTION) ConfirmPolicy.AMBIGUOUS else ConfirmPolicy.NEVER

    val hebrewSentences: List<String> get() = sentences?.he.orEmpty()
}

@Serializable
enum class ParamType(val slotType: SlotType) {
    @SerialName("text")
    TEXT(SlotType.TEXT),

    @SerialName("number")
    NUMBER(SlotType.NUMBER),

    @SerialName("integer")
    INTEGER(SlotType.INTEGER),

    @SerialName("percent")
    PERCENT(SlotType.PERCENT),

    @SerialName("duration")
    DURATION(SlotType.DURATION),

    @SerialName("time")
    TIME(SlotType.TIME),

    @SerialName("date")
    DATE(SlotType.DATE),

    @SerialName("datetime")
    DATETIME(SlotType.DATETIME),

    @SerialName("weekdays")
    WEEKDAYS(SlotType.WEEKDAYS),

    @SerialName("boolean")
    BOOLEAN(SlotType.BOOLEAN),

    @SerialName("enum")
    ENUM(SlotType.ENUM),

    @SerialName("contact")
    CONTACT(SlotType.CONTACT),

    @SerialName("app")
    APP(SlotType.APP),

    @SerialName("place")
    PLACE(SlotType.PLACE),

    @SerialName("list")
    LIST(SlotType.LIST),

    @SerialName("phone")
    PHONE(SlotType.PHONE),

    @SerialName("url")
    URL(SlotType.URL),

    @SerialName("expression")
    EXPRESSION(SlotType.EXPRESSION),
    ;

    val key: String get() = name.lowercase()

    /** Contacts, apps, places and user lists are captured as text and resolved when the tool runs. */
    val isEntity: Boolean get() = slotType.isEntity

    companion object {
        fun parse(value: String): ParamType? = entries.firstOrNull { it.key == value }
    }
}

/** Time placement policy of `time`/`datetime` params, or `calendar` for a `date` param (`prefer:`). */
@Serializable
enum class TimePrefer(val preference: TimePreference) {
    @SerialName("future")
    FUTURE(TimePreference.FUTURE),

    @SerialName("morning")
    MORNING(TimePreference.MORNING),

    @SerialName("daytime")
    DAYTIME(TimePreference.DAYTIME),

    /** A `date` param reads only a day of a month, not "שבת" or "מחר". */
    @SerialName("calendar")
    CALENDAR(TimePreference.CALENDAR),
}

/**
 * Kinds of names the device knows (`known:`): what the value of a param can be, or what an item of a list is.
 *
 * @property paramTypes the types of the params that can hold such a name; none for a kind of list items.
 */
@Serializable
enum class KnownKind(val key: String, vararg val paramTypes: ParamType) {
    /** The saved automations, for a text param (U64). */
    @SerialName("automations")
    AUTOMATIONS(io.github.efrul.ozersheli.nlu.Known.AUTOMATIONS, ParamType.TEXT),

    /** The people in the contacts. */
    @SerialName("contacts")
    CONTACTS(io.github.efrul.ozersheli.nlu.Known.CONTACTS, ParamType.CONTACT, ParamType.TEXT),

    /** The bus stops the user asked about before: Moovidos finds a stop by its name, and gives no list of them. */
    @SerialName("stops")
    STOPS(io.github.efrul.ozersheli.nlu.Known.STOPS, ParamType.PLACE, ParamType.TEXT),

    /** The lists. */
    @SerialName("lists")
    LISTS(io.github.efrul.ozersheli.nlu.Known.LISTS, ParamType.LIST, ParamType.TEXT),

    /** The titles of the notes. */
    @SerialName("notes")
    NOTES(io.github.efrul.ozersheli.nlu.Known.NOTES, ParamType.TEXT),

    /** The artists in the music on the phone: "תפעילו את <artist>" is music. */
    @SerialName("artists")
    ARTISTS(io.github.efrul.ozersheli.nlu.Known.ARTISTS, ParamType.TEXT),

    /** Towns, streets with a house, and sites by their kind: the same on every phone. */
    @SerialName("addresses")
    ADDRESSES(io.github.efrul.ozersheli.nlu.Known.ADDRESSES, ParamType.PLACE),

    /** The places the user saved besides home and work, for an item of a list. */
    @SerialName("places")
    PLACES(io.github.efrul.ozersheli.nlu.Known.PLACES),

    /** The synagogues the user saved, for an item of a list (ADR-0024). */
    @SerialName("shuls")
    SHULS(io.github.efrul.ozersheli.nlu.Known.SHULS),
    ;

    /** Whether it says what a param's value is, and not what an item of a list is. */
    val ofParams: Boolean get() = paramTypes.isNotEmpty()

    companion object {
        /** The names of the kinds of params, or of the kinds of list items, as a pack writes them. */
        internal fun names(ofParams: Boolean): List<String> =
            entries.filter { it.ofParams == ofParams }.map { it.name.lowercase() }
    }
}

/** A typed tool parameter. */
@Serializable
data class ParamSpec(
    val type: ParamType,
    val required: Boolean = false,
    val prefer: TimePrefer? = null,
    /** Question asked when a required value is missing. */
    val ask: LocalizedText? = null,
    /** Ready answers shown as chips with the question. */
    val suggest: List<String> = emptyList(),
    /** Value used when the param is missing (any JSON value). */
    val default: JsonElement? = null,
    /** For `enum` params: a list name from the pack's `lists` (or a global lexicon list). */
    val list: String? = null,
    /** The names the value is one of, when the device knows them (`automations`, `contacts`). */
    val known: KnownKind? = null,
    /**
     * Whether the value must be one of the [known] names: a request with another name does not match (engine 0.6.0).
     */
    @SerialName("known_only")
    val knownOnly: Boolean = false,
    /**
     * For `datetime` params: a day said without a time stays a day, with the calendar it was said by. For `text` params:
     * every word that was said, with the fillers at its edges.
     */
    @SerialName("as_said")
    val asSaid: Boolean = false,
)

/** Types of returned fields: the param types plus generic containers. */
@Serializable
enum class ValueType {
    @SerialName("text")
    TEXT,

    @SerialName("number")
    NUMBER,

    @SerialName("integer")
    INTEGER,

    @SerialName("percent")
    PERCENT,

    @SerialName("duration")
    DURATION,

    @SerialName("time")
    TIME,

    @SerialName("date")
    DATE,

    @SerialName("datetime")
    DATETIME,

    @SerialName("weekdays")
    WEEKDAYS,

    @SerialName("boolean")
    BOOLEAN,

    @SerialName("enum")
    ENUM,

    @SerialName("contact")
    CONTACT,

    @SerialName("app")
    APP,

    @SerialName("place")
    PLACE,

    @SerialName("list")
    LIST,

    @SerialName("phone")
    PHONE,

    @SerialName("url")
    URL,

    @SerialName("object")
    OBJECT,

    @SerialName("array")
    ARRAY,
    ;

    val key: String get() = name.lowercase()
}

/** A field a tool returns, for `say` templates and later steps. */
@Serializable
data class ReturnSpec(val type: ValueType)

/** How a tool runs: exactly one of [builtin], [intent] or [steps]. */
@Serializable
data class RunSpec(
    val builtin: String? = null,
    /** Builtin arguments (values or templates). Default: the params as they are. */
    val args: Map<String, JsonElement>? = null,
    val intent: IntentTemplate? = null,
    val steps: List<StepSpec>? = null,
) {
    val kind: RunKind
        get() = when {
            builtin != null -> RunKind.BUILTIN
            intent != null -> RunKind.INTENT
            else -> RunKind.STEPS
        }
}

enum class RunKind { BUILTIN, INTENT, STEPS }

@Serializable
enum class IntentTargetKind {
    @SerialName("activity")
    ACTIVITY,

    @SerialName("broadcast")
    BROADCAST,

    @SerialName("service")
    SERVICE,
}

/** An Android intent with `{placeholders}`; rendered by the engine into a `ResolvedIntent`. */
@Serializable
data class IntentTemplate(
    val action: String,
    val data: String? = null,
    @SerialName("package") val packageName: String? = null,
    /**
     * `<package>/<class>`, or `<package>/.<Class>` under the package: one component, even when its filter does not
     * declare the action (an app's shortcut target, a screen without a public action). Since engine 0.3.0.
     */
    val component: String? = null,
    /** MIME type. */
    val type: String? = null,
    val categories: List<String> = emptyList(),
    val extras: Map<String, ExtraSpec> = emptyMap(),
    val flags: List<String> = emptyList(),
    val target: IntentTargetKind = IntentTargetKind.ACTIVITY,
)

/** Type keys of intent extras. */
enum class ExtraType(val key: String) {
    STRING("string"),
    INT("int"),
    LONG("long"),
    BOOL("bool"),
    DOUBLE("double"),
    STRING_LIST("stringList"),
    INT_LIST("intList"),
    ;

    companion object {
        fun parse(key: String): ExtraType? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A typed intent extra. YAML: a plain string (`"{label}"`, type string) or a one-key object (`{ int: "{time.hour}" }`).
 * [value] is a template string, a literal, or (for list types) a list of them.
 */
@Serializable(with = ExtraSpecSerializer::class)
data class ExtraSpec(val type: ExtraType, val value: JsonElement)

object ExtraSpecSerializer : KSerializer<ExtraSpec> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("io.github.efrul.ozersheli.skills.ExtraSpec", JsonElement.serializer().descriptor)

    override fun deserialize(decoder: Decoder): ExtraSpec {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        if (element is JsonPrimitive) {
            return ExtraSpec(
                ExtraType.STRING,
                if (element is JsonNull) JsonPrimitive("") else element,
            )
        }
        val obj = element.jsonObject
        val (key, value) = obj.entries.singleOrNull()
            ?: throw IllegalArgumentException("an extra object needs exactly one type key")
        val type = ExtraType.parse(key) ?: throw IllegalArgumentException("unknown extra type '$key'")
        return ExtraSpec(type, value)
    }

    override fun serialize(encoder: Encoder, value: ExtraSpec) {
        val element =
            if (value.type == ExtraType.STRING && value.value is JsonPrimitive) {
                value.value
            } else {
                buildJsonObject { put(value.type.key, value.value) }
            }
        (encoder as JsonEncoder).encodeJsonElement(element)
    }
}

@Serializable
enum class OnError {
    /** A failed step stops the run (default). */
    @SerialName("stop")
    STOP,

    /** A failed step is recorded and the run continues. */
    @SerialName("continue")
    CONTINUE,
}

/** One step of `run.steps`. */
@Serializable
data class StepSpec(
    val id: String? = null,
    val call: String,
    val args: Map<String, JsonElement> = emptyMap(),
    /** Name for the step's result in later steps and in `say`. */
    @SerialName("as") val alias: String? = null,
    /** Condition (docs/skills-system/plan-ir.md §4); the step is skipped when false. */
    @SerialName("if") val condition: String? = null,
    val onError: OnError? = null,
)

/**
 * A follow-up chip under a tool's result card (pack-format.md §5.9, ADR-0010): the next thing people often ask after
 * this tool, such as "להתקשר ל-{contact}" after a contact's number. [label] and [request] are templates over the same
 * names as `say`; a follow-up with a placeholder that has no value is left out, as is one whose [condition] is false.
 */
@Serializable
data class FollowUpSpec(
    /** The chip's text; without [request], also the request that a tap sends. */
    val label: LocalizedText,
    val request: LocalizedText? = null,
    /** A tap opens the request in the keyboard, to be finished, instead of sending it. */
    val prefill: Boolean = false,
    /** Shown only when this condition holds (the language of `steps[].if`, plan-ir.md §4). */
    @SerialName("if") val condition: String? = null,
)

/**
 * The answer as rows under its first line (pack-format.md §5.10, docs/design/screens.md §18): one row for each item of
 * the list at [each] (`result.items`, or a step's `c.items`), rendered after a success with that item as `item`. A row
 * whose [title] has a placeholder without a value is left out; [detail], [value] and [request] are then left empty.
 */
@Serializable
data class RowsSpec(
    /** The list: `result.<field>` or `<step>.<field>`. */
    val each: String,
    val title: LocalizedText,
    /** The smaller line under the title ("היום ב-14:32"). */
    val detail: LocalizedText? = null,
    /** At the row's end, emphasized ("4 דק׳"). */
    val value: LocalizedText? = null,
    /** A short text on a colored tile at the row's start, such as a line number; takes the place of an icon. */
    val badge: String? = null,
    /** A Material Symbols name, or a template that gives one. */
    val icon: String? = null,
    /** A tap sends this request, as a follow-up chip does (§5.9). */
    val request: LocalizedText? = null,
)

/** Response texts: `he`, `he.variants` (rotated) and `he.fail`, and the same for `en`. */
@Serializable
data class SaySpec(
    val he: String? = null,
    @SerialName("he.variants") val heVariants: List<String> = emptyList(),
    @SerialName("he.fail") val heFail: String? = null,
    val en: String? = null,
    @SerialName("en.variants") val enVariants: List<String> = emptyList(),
    @SerialName("en.fail") val enFail: String? = null,
)

/** Conditions for a tool to be offered and run. */
@Serializable
data class Requirements(
    /** All of these apps must be installed. */
    val apps: List<String> = emptyList(),
    /** At least one of these apps must be installed. */
    val anyApp: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    val minSdk: Int? = null,
    /** Builtins the app version must provide. */
    val builtins: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = apps.isEmpty() && anyApp.isEmpty() && permissions.isEmpty() && minSdk == null && builtins.isEmpty()
}

/** Sentence templates by language (ozer-sentences/1). Only Hebrew is used for now. */
@Serializable
data class Sentences(val he: List<String> = emptyList())

/** An example sentence that must select the tool: a plain string or `{text, params, now}`. */
@Serializable(with = ExampleSerializer::class)
data class Example(
    val text: String,
    /** Expected param values (partial is fine), in plan-argument form ("07:00", 600, "2026-12-17"). */
    val params: Map<String, JsonElement> = emptyMap(),
    /** Reference time, ISO-8601 local date-time. */
    val now: String? = null,
)

/** A sentence that must not select the tool: a plain string or `{text, now}`. */
@Serializable(with = NegativeSerializer::class)
data class Negative(val text: String, val now: String? = null)

@Serializable
@SerialName("Example")
private data class ExampleObject(
    val text: String,
    val params: Map<String, JsonElement> = emptyMap(),
    val now: String? = null,
)

@Serializable
@SerialName("Negative")
private data class NegativeObject(val text: String, val now: String? = null)

object ExampleSerializer : KSerializer<Example> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("io.github.efrul.ozersheli.skills.Example", ExampleObject.serializer().descriptor)

    override fun deserialize(decoder: Decoder): Example {
        val input = decoder as JsonDecoder
        val element = input.decodeJsonElement()
        if (element is JsonPrimitive) return Example(element.contentOrNull.orEmpty())
        val obj = input.json.decodeFromJsonElement(ExampleObject.serializer(), element)
        return Example(obj.text, obj.params, obj.now)
    }

    override fun serialize(encoder: Encoder, value: Example) {
        val output = encoder as JsonEncoder
        if (value.params.isEmpty() && value.now == null) {
            output.encodeString(value.text)
        } else {
            output.encodeSerializableValue(
                ExampleObject.serializer(),
                ExampleObject(value.text, value.params, value.now),
            )
        }
    }
}

object NegativeSerializer : KSerializer<Negative> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("io.github.efrul.ozersheli.skills.Negative", NegativeObject.serializer().descriptor)

    override fun deserialize(decoder: Decoder): Negative {
        val input = decoder as JsonDecoder
        val element = input.decodeJsonElement()
        if (element is JsonPrimitive) return Negative(element.contentOrNull.orEmpty())
        val obj = input.json.decodeFromJsonElement(NegativeObject.serializer(), element)
        return Negative(obj.text, obj.now)
    }

    override fun serialize(encoder: Encoder, value: Negative) {
        val output = encoder as JsonEncoder
        if (value.now == null) {
            output.encodeString(value.text)
        } else {
            output.encodeSerializableValue(NegativeObject.serializer(), NegativeObject(value.text, value.now))
        }
    }
}

/** `tests.yaml`: checks that do not belong to one tool (compound requests, dialog context). */
@Serializable
data class PackTests(val tests: List<PackTestCase> = emptyList())

@Serializable
data class PackTestCase(
    val id: String? = null,
    val text: String,
    val now: String? = null,
    val context: TestContext? = null,
    /** Expected top tool of a single-part request. */
    val tool: String? = null,
    /** Expected params of [tool] (partial is fine). */
    val params: Map<String, JsonElement> = emptyMap(),
    /** Expected shape of a compound request. */
    val plan: PlanExpectation? = null,
)

/** Dialog context of a test case. `lastTool` is the spec name; `lastToolId` is accepted as an alias. */
@Serializable
data class TestContext(val lastTool: String? = null, val lastToolId: String? = null) {
    val previousTool: String? get() = lastTool ?: lastToolId
}

@Serializable
data class PlanExpectation(
    /** `immediate` or `automation`. */
    val kind: String? = null,
    val trigger: String? = null,
    /** Tool ids of the conditions; `not condition.is_shabbat` for one said in the negative ("אם זה לא שבת"). */
    val conditions: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
)
