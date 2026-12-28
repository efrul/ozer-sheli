package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.TemplateFilters
import io.github.efrul.ozersheli.engine.ValueFields
import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.ConfirmPolicy
import io.github.efrul.ozersheli.skills.LocalizedText
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.ReturnSpec
import io.github.efrul.ozersheli.skills.ToolKind
import io.github.efrul.ozersheli.skills.ValueType
import java.time.ZoneId

/**
 * The pure builtins of docs/skills-system/builtins.md and the catalog the validator checks packs against.
 *
 * ```kotlin
 * val engine = DefaultAssistantEngine(
 *     recognizer, registry, PureBuiltins.all(numbers = HebrewNumbers::parse) + platformBuiltins, launcher,
 *     options = PureBuiltins.engineOptions(),
 * )
 * ```
 */
object PureBuiltins {
    /** Hebrew calendar dates for the `hebdate` filter and `{d.hebrew}` fields (Land of Israel calendar). */
    val hebrewDates: HebrewDates = HebrewDates()

    /**
     * The pure builtins. [numbers] reads Hebrew number words (core:nlu's `HebrewNumbers::parse`); [HebrewNumberWords] is
     * the fallback. [place] is where zmanim are calculated when a request names no city, where `hebcal.today` starts the
     * Hebrew day at sunset, and where zmanim triggers and the Shabbat condition are worked out.
     */
    fun all(
        numbers: (String) -> Double? = { null },
        place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
    ): List<Builtin> = listOf(
        CalcEvaluate(numbers),
        CalcPercent(numbers),
        ConvertUnit(numbers),
        TextMatch(),
        DateDiff(),
        DateAdd(),
        TimeNow(),
        TimeUntil(),
        TimeChange(),
        AssistantSay(),
        HebcalToday(place),
        HebcalConvert(hebrewDates),
        HebcalLearning(hebrewDates),
        HebcalNext(hebrewDates),
        ZmanimGet(place),
        HebcalOmer(place),
        HebcalPrayer(place),
        HebcalMonth(hebrewDates),
        DateSince(),
        MonthLength(),
        Gematria(),
        TriggerTimeAt(),
        TriggerZmanim(place),
        TriggerEvery(),
        TriggerBatteryBelow(),
        TriggerBatteryAbove(),
        TriggerCharging(),
        TriggerHeadphones(),
        TriggerBluetooth(),
        TriggerWifi(),
        TriggerInternet(),
        TriggerSaid(),
        TriggerScreen(),
        TriggerCall(),
        TriggerBoot(),
        TriggerMode(),
        TriggerMusic(),
        TriggerInstalls(),
        StepsWait(),
        StepsRestore(),
        ConditionTimeBetween(),
        ConditionWeekday(),
        ConditionMonthDay(),
        ConditionIsShabbat(place),
        ConditionZmanim(place),
        ConditionDate(place),
    )

    /** The standard template filters plus `hebdate`. */
    fun filters(base: TemplateFilters = TemplateFilters.STANDARD): TemplateFilters = base.withHebrewDates(hebrewDates)

    /** Value fields with Hebrew dates (`{d.hebrew}`, `{d.hebdate}`). */
    fun fields(zone: ZoneId = ZoneId.systemDefault()): ValueFields = ValueFields(hebrewDates, zone)

    /**
     * [base] with the `hebdate` filter and Hebrew date fields, and with the zmanim of [place], so that a time may be said
     * by one ("מחר עשרים דקות לפני השקיעה"), on the clock of the device.
     */
    fun engineOptions(
        base: EngineOptions = EngineOptions(),
        place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
    ): EngineOptions = base.copy(
        filters = filters(base.filters),
        fields = base.fields.withHebrewDates(hebrewDates),
        zmanim = { PlaceZmanim(place(), base.fields.zone) },
    )

    /** Specs of the pure builtins. */
    val specs: List<BuiltinSpec> = BuiltinCatalog.PURE

    /**
     * Every builtin of this engine version, pure and platform, by id: what `run.builtin` and `steps[].call` may name,
     * with params, returns and the permissions a pack must declare. Planned builtins are not in it.
     */
    val catalog: Map<String, BuiltinSpec> = (BuiltinCatalog.PURE + BuiltinCatalog.PLATFORM).associateBy { it.id }
}

/** Builtin specs (docs/skills-system/builtins.md). */
object BuiltinCatalog {
    private fun p(type: ParamType, required: Boolean = false) = ParamSpec(type, required = required)

    private fun r(vararg names: Pair<String, ValueType>): Map<String, ReturnSpec> =
        names.associate { (name, type) -> name to ReturnSpec(type) }

    private fun spec(
        id: String,
        he: String,
        params: Map<String, ParamSpec>?,
        returns: Map<String, ReturnSpec> = emptyMap(),
        kind: ToolKind = ToolKind.ACTION,
        permissions: Set<String> = emptySet(),
        undoable: Boolean = false,
        restorable: Boolean = false,
        opensScreen: Boolean = false,
        pure: Boolean = false,
        description: String = "",
        since: String = BuiltinSpec.FIRST_VERSION,
        confirm: ConfirmPolicy? = null,
    ) = BuiltinSpec(
        id = id,
        kind = kind,
        name = LocalizedText(he = he),
        description = description,
        params = params,
        returns = returns,
        permissions = permissions,
        undoable = undoable,
        restorable = restorable,
        opensScreen = opensScreen,
        pure = pure,
        confirm = confirm,
        since = since,
    )

    private const val TEXT = "text"

    val PURE: List<BuiltinSpec> = listOf(
        spec(
            "calc.evaluate",
            "מחשבון",
            mapOf("expression" to p(ParamType.TEXT, true)),
            r("value" to ValueType.NUMBER, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
            description = "Evaluates digits and Hebrew words: ועוד, פחות, כפול, חלקי, בחזקת, שורש, אחוז.",
        ),
        spec(
            "calc.percent",
            "אחוזים",
            mapOf("percent" to p(ParamType.NUMBER), "part" to p(ParamType.TEXT), "of" to p(ParamType.NUMBER, true)),
            r("value" to ValueType.NUMBER, TEXT to ValueType.TEXT, "said" to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "convert.unit",
            "המרת יחידות",
            mapOf(
                "value" to p(ParamType.NUMBER),
                "from" to p(ParamType.TEXT, true),
                "to" to p(ParamType.TEXT),
            ),
            r(
                "value" to ValueType.NUMBER,
                TEXT to ValueType.TEXT,
                "unit" to ValueType.TEXT,
                "said" to ValueType.TEXT,
                "opinions" to ValueType.LIST,
            ),
            ToolKind.QUERY,
            pure = true,
            description =
            "Length, weight, volume (cup 240 ml, tablespoon 15, teaspoon 5), temperature and time. Since " +
                "0.5 the measures of the Sages too (amah, tefach, kezayit, reviit…): text gives their size by each " +
                "opinion with its name, opinions lists them, said is the measure that was asked about, and to may be " +
                "left out.",
        ),
        spec(
            "text.match",
            "התאמת טקסט",
            mapOf(
                "query" to p(ParamType.TEXT, true),
                "items" to p(ParamType.TEXT, true),
                "limit" to p(ParamType.INTEGER),
            ),
            r(
                "matches" to ValueType.LIST,
                "scores" to ValueType.LIST,
                "best" to ValueType.TEXT,
                "found" to ValueType.BOOLEAN,
            ),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "date.diff",
            "הפרש תאריכים",
            mapOf("from" to p(ParamType.DATE), "to" to p(ParamType.DATE, true)),
            r(
                "days" to ValueType.INTEGER,
                "weeks" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
                "date" to ValueType.DATE,
            ),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "date.add",
            "חישוב תאריך",
            mapOf("date" to p(ParamType.DATETIME), "duration" to p(ParamType.DURATION, true)),
            r("date" to ValueType.DATE, "datetime" to ValueType.DATETIME, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "assistant.say",
            "תשובה בלבד",
            mapOf("text" to p(ParamType.TEXT)),
            r("nothing" to ValueType.BOOLEAN, "text" to ValueType.TEXT),
            kind = ToolKind.QUERY,
            pure = true,
            since = "0.5",
        ),
        spec(
            "time.now",
            "השעה והתאריך",
            mapOf("city" to p(ParamType.TEXT)),
            r(
                "time" to ValueType.TIME,
                "date" to ValueType.DATE,
                "datetime" to ValueType.DATETIME,
                "weekday" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
                "city" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "time.until",
            "כמה זמן עד שעה",
            mapOf(
                "when" to p(ParamType.DATETIME, true),
                "from" to p(ParamType.TIME),
                "past" to p(ParamType.TEXT),
            ),
            r("minutes" to ValueType.INTEGER, "length" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
            description = "How long from now to a time (an hour is its next one), since it with past, or from an hour.",
            since = "0.6",
        ),
        spec(
            "time.change",
            "מעבר לשעון קיץ או חורף",
            mapOf("which" to p(ParamType.TEXT)),
            r(
                "date" to ValueType.DATE,
                "time" to ValueType.TIME,
                "which" to ValueType.TEXT,
                "days" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
            description = "When the clock moves next to summer or winter time, in the phone's zone.",
            since = "0.6",
        ),
        spec(
            "hebcal.today",
            "התאריך העברי",
            emptyMap(),
            r(
                "hebrew" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
                "weekday" to ValueType.TEXT,
                "date" to ValueType.DATE,
                "parsha" to ValueType.TEXT,
                "holiday" to ValueType.TEXT,
                "omer" to ValueType.INTEGER,
                "dafYomi" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "hebcal.convert",
            "המרת תאריך",
            mapOf("date" to p(ParamType.DATE, true)),
            r(
                "hebrew" to ValueType.TEXT,
                "parsha" to ValueType.TEXT,
                "parshaText" to ValueType.TEXT,
                "holiday" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "hebcal.learning",
            "הלימוד היומי",
            mapOf("study" to p(ParamType.TEXT), "date" to p(ParamType.DATE)),
            r(
                TEXT to ValueType.TEXT,
                "dafYomi" to ValueType.TEXT,
                "rambam" to ValueType.TEXT,
                "rambam3" to ValueType.TEXT,
                "mishna" to ValueType.TEXT,
                "tehillim" to ValueType.TEXT,
                "date" to ValueType.DATE,
            ),
            ToolKind.QUERY,
            pure = true,
            description =
            "What the daily cycles learn on a day: the Rambam (one chapter and three), two mishnayot, Tehillim by " +
                "the day of the Hebrew month, and the daf yomi. study: rambam, rambam1, rambam3, mishna or tehillim; " +
                "without it all of them.",
            since = "0.6",
        ),
        spec(
            "hebcal.next",
            "החג הבא",
            mapOf("event" to p(ParamType.TEXT, true), "back" to p(ParamType.BOOLEAN)),
            r(
                "date" to ValueType.DATE,
                "daysLeft" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "hebrew" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
            description =
            "event: shabbat, rosh_chodesh, holiday, a holiday by id or Hebrew name, or a portion of the " +
                "Torah by id (noach); back: the last one before today.",
        ),
        spec(
            "zmanim.get",
            "זמני היום",
            mapOf(
                "which" to p(ParamType.TEXT, true),
                "date" to p(ParamType.DATE),
                "event" to p(ParamType.TEXT),
                "before" to p(ParamType.DURATION),
                "after" to p(ParamType.DURATION),
                "range" to p(ParamType.TEXT),
                "past" to p(ParamType.BOOLEAN),
                "city" to p(ParamType.TEXT),
            ),
            r(
                "time" to ValueType.TIME,
                TEXT to ValueType.TEXT,
                "label" to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "date" to ValueType.DATE,
                "city" to ValueType.TEXT,
                "place" to ValueType.TEXT,
                "mga" to ValueType.TIME,
                "gra" to ValueType.TIME,
            ),
            ToolKind.QUERY,
            pure = true,
            description = ZMANIM_DESCRIPTION,
        ),
        spec(
            "hebcal.omer",
            "ספירת העומר",
            emptyMap(),
            r(
                "day" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
                "hebrew" to ValueType.TEXT,
                "evening" to ValueType.BOOLEAN,
            ),
            ToolKind.QUERY,
            pure = true,
            since = "0.3",
            description = "From sunset at the place, the count of the coming night. Fails outside the Omer.",
        ),
        spec(
            "hebcal.prayer",
            "מה אומרים בתפילה",
            mapOf("part" to p(ParamType.TEXT, true), "date" to p(ParamType.DATE)),
            r("said" to ValueType.BOOLEAN, TEXT to ValueType.TEXT, "date" to ValueType.DATE),
            ToolKind.QUERY,
            pure = true,
            since = "0.6",
            description =
            "Whether tachanun, hallel or yaale (Yaaleh Veyavo) is said on a day, or what rain is said in " +
                "the Amidah and until when; part all is all that is said that day. said is null where communities " +
                "differ, and text says so.",
        ),
        spec(
            "hebcal.month",
            "המולד, ברכת הלבנה והשנה",
            mapOf("what" to p(ParamType.TEXT, true)),
            r(TEXT to ValueType.TEXT, "date" to ValueType.DATE),
            ToolKind.QUERY,
            pure = true,
            since = "0.6",
            description =
            "The next molad, levana (the times to bless the moon), mevarchim (the next Shabbat that blesses " +
                "a month) or tekufa; whether the year is a leap year (leap), and the next shmita.",
        ),
        spec(
            "date.since",
            "כמה זמן עבר מאז",
            mapOf("date" to p(ParamType.DATE), "year" to p(ParamType.INTEGER)),
            r(
                "date" to ValueType.DATE,
                "days" to ValueType.INTEGER,
                "years" to ValueType.INTEGER,
                "age" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
            since = "0.6",
            description =
            "How long ago a day was, and the age of who was born then. By a year alone the age is one of " +
                "two. A date with no year is the last one that was. Fails for a day that is not past.",
        ),
        spec(
            "date.month_days",
            "כמה ימים בחודש",
            mapOf("month" to p(ParamType.INTEGER, true), "year" to p(ParamType.INTEGER)),
            r("days" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
            since = "0.6",
            description = "How many days a month (1 to 12) has, this year or the next time it comes.",
        ),
        spec(
            "calc.gematria",
            "גימטריה",
            mapOf(TEXT to p(ParamType.TEXT, true)),
            r("value" to ValueType.INTEGER, "word" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
            since = "0.3",
            description = "Standard gematria: final letters count as their plain forms.",
        ),
    ) + AUTOMATION

    /**
     * Time and device triggers and the pure conditions of automations (docs/platform/automation.md §3–4), from 0.4. A
     * device trigger is pure too: it only says what the app watches.
     */
    private val AUTOMATION: List<BuiltinSpec>
        get() = listOf(
            spec(
                "trigger.time.at",
                "בשעה קבועה",
                mapOf(
                    "time" to p(ParamType.TIME, true),
                    "days" to p(ParamType.WEEKDAYS),
                    "date" to p(ParamType.DATE),
                    "until" to p(ParamType.TIME),
                    "night" to p(ParamType.BOOLEAN),
                ),
                TRIGGER_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "Every day at time, on the weekdays of days (Sunday = 1), or once on date. " +
                    "Answers when it fires next. until: the hour it lasts to; what the steps changed goes back then. " +
                    "night: seven to twelve are of the evening.",
            ),
            spec(
                "trigger.zmanim",
                "בזמן מזמני היום",
                mapOf(
                    "event" to p(ParamType.TEXT, true),
                    "offset" to p(ParamType.DURATION),
                    "before" to p(ParamType.DURATION),
                    "after" to p(ParamType.DURATION),
                    "days" to p(ParamType.WEEKDAYS),
                    "date" to p(ParamType.DATE),
                    "city" to p(ParamType.TEXT),
                    "opinion" to p(ParamType.TEXT),
                    "until" to p(ParamType.TEXT),
                ),
                TRIGGER_RETURNS + r(
                    "time" to ValueType.TIME,
                    "date" to ValueType.DATE,
                    "name" to ValueType.TEXT,
                    "event" to ValueType.TEXT,
                    "city" to ValueType.TEXT,
                ),
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "event: a zmanim.get id. offset in seconds or ISO-8601, negative is before; " +
                    "or before / after, a duration. Candle lighting on the eve of each Shabbat and holiday, " +
                    "havdalah at its end. until: the zman it lasts to; what the steps changed goes back then.",
            ),
            spec(
                "trigger.every",
                "כל כמה זמן",
                mapOf(
                    "every" to p(ParamType.TEXT, true),
                    "from" to p(ParamType.TIME),
                    "to" to p(ParamType.TIME),
                    "round" to p(ParamType.TEXT),
                    "days" to p(ParamType.WEEKDAYS),
                    "time" to p(ParamType.TIME),
                    "start" to p(ParamType.DATE),
                ),
                TRIGGER_RETURNS + r("repeats" to ValueType.BOOLEAN),
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description =
                "Every so long: 30m, 2h (from 08:00 to 22:00, or from/to, or round: day for the night too), " +
                    "2d, 2w, 3mo (at time, 08:00 by default, counted from the date start). At least 10 minutes.",
            ),
            spec(
                "trigger.battery.below",
                "כשהסוללה יורדת",
                mapOf("percent" to p(ParamType.PERCENT)),
                DEVICE_RETURNS + r("percent" to ValueType.INTEGER),
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "When the battery falls to percent or below (1-99, 15 by default), once each time. " +
                    "Answers what the app watches.",
            ),
            spec(
                "trigger.battery.above",
                "סוללה שעולה",
                mapOf("percent" to p(ParamType.PERCENT), "reaches" to p(ParamType.BOOLEAN)),
                DEVICE_RETURNS + r("percent" to ValueType.INTEGER),
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "When the battery rises to percent (default 80). reaches: under 50 it falls to it, as " +
                    "trigger.battery.below.",
            ),
            spec(
                "trigger.charging",
                "טעינה",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT),
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "state: connected (default), disconnected, or full (the battery is full while charging).",
            ),
            spec(
                "trigger.headphones",
                "אוזניות",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT),
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "state: connected (default) or disconnected. Wired, USB or Bluetooth.",
            ),
            spec(
                "trigger.bluetooth",
                "בלוטות'",
                mapOf("state" to p(ParamType.TEXT), "kind" to p(ParamType.TEXT), "device" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT, "kind" to ValueType.TEXT, "device" to ValueType.TEXT),
                ToolKind.TRIGGER,
                permissions = setOf(BLUETOOTH_CONNECT),
                pure = true,
                since = AUTOMATIONS,
                description = "state: connected (default) or disconnected. kind: car, speaker, watch, headphones; " +
                    "device: part of the device's name, which wins over kind.",
            ),
            spec(
                "trigger.wifi",
                "וויפי",
                mapOf("state" to p(ParamType.TEXT), "network" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT, "network" to ValueType.TEXT),
                ToolKind.TRIGGER,
                permissions = setOf(FINE_LOCATION, BACKGROUND_LOCATION),
                pure = true,
                since = AUTOMATIONS,
                description = "state: connected (default) or disconnected. network: the network's name, which " +
                    "Android gives only with location permission.",
            ),
            spec(
                "trigger.internet",
                "אינטרנט",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT),
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "state: connected (default) or disconnected. Over Wi-Fi or mobile data.",
            ),
            spec(
                "trigger.said",
                "כשאומרים",
                mapOf("phrase" to p(ParamType.TEXT, true), "also" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("phrases" to ValueType.ARRAY),
                ToolKind.TRIGGER,
                pure = true,
                since = "0.5",
                description = "A command: its steps run when phrase, or a line of also, is said to the assistant.",
            ),
            spec(
                "trigger.screen",
                "כשפותחים את הטלפון",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("state" to ValueType.TEXT),
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "state: unlocked (default), or the screen turns on or off.",
            ),
            spec(
                "trigger.call",
                "כשיש שיחה",
                mapOf(
                    "state" to p(ParamType.TEXT),
                    "from" to p(ParamType.TEXT),
                    "number" to p(ParamType.TEXT),
                    "who" to p(ParamType.TEXT),
                ),
                DEVICE_RETURNS + r(
                    "state" to ValueType.TEXT,
                    "from" to ValueType.TEXT,
                    "number" to ValueType.TEXT,
                    "who" to ValueType.TEXT,
                ),
                ToolKind.TRIGGER,
                permissions = setOf(PhoneEvents.PHONE_STATE, READ_CALL_LOG, READ_CONTACTS),
                pure = true,
                since = "0.6",
                description = "state: ringing (default), answered, ended, missed or outgoing. from, number: one " +
                    "person; who: unknown, for a number that is not a contact's.",
            ),
            spec(
                "steps.wait",
                "המתנה",
                mapOf("duration" to p(ParamType.DURATION), "until" to p(ParamType.DATETIME)),
                r("seconds" to ValueType.DURATION, "long" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
                pure = true,
                since = "0.6",
                description = "The steps after it come only after the duration, up to a day, or at `until`, up to a " +
                    "week from now. Not inside a tool's own steps, but for 10 seconds or less.",
            ),
            spec(
                "steps.restore",
                "להחזיר למה שהיה",
                emptyMap(),
                r(TEXT to ValueType.TEXT),
                pure = true,
                since = "0.6",
                description = "Puts back what the steps before it changed (the ringer, the torch), also after a wait.",
            ),
            spec(
                "trigger.mode",
                "כשמצב של הטלפון משתנה",
                mapOf("state" to p(ParamType.TEXT, true)),
                DEVICE_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "state: airplane_on, airplane_off, saver_on, saver_off, silent, vibrate or normal.",
            ),
            spec(
                "trigger.music",
                "כשמוזיקה מתחילה או נעצרת",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "state: started (default) or stopped.",
            ),
            spec(
                "trigger.installs",
                "כשאפליקציה מותקנת או מוסרת",
                mapOf("state" to p(ParamType.TEXT)),
                DEVICE_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "state: installed (default) or removed. An update is neither.",
            ),
            spec(
                "trigger.boot",
                "כשהטלפון נדלק",
                emptyMap(),
                DEVICE_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = "0.6",
                description = "When the phone has started up.",
            ),
            spec(
                "condition.time.between",
                "בין השעות",
                mapOf("from" to p(ParamType.TIME), "to" to p(ParamType.TIME), "period" to p(ParamType.TEXT)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = AUTOMATIONS,
                description = "From from until to; a range that crosses midnight holds at night. " +
                    "period (morning, noon, evening, night) instead of from and to.",
            ),
            spec(
                "condition.weekday",
                "ביום בשבוע",
                mapOf("days" to p(ParamType.WEEKDAYS), "day" to p(ParamType.TEXT)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = AUTOMATIONS,
                description = "days: weekday numbers, Sunday = 1. day: days by name (friday, weekdays, weekend), " +
                    "as a pack's list gives them.",
            ),
            spec(
                "condition.monthday",
                "ביום בחודש",
                mapOf("day" to p(ParamType.INTEGER), "to" to p(ParamType.INTEGER), "period" to p(ParamType.TEXT)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = "0.6",
                description = "Day day of the month (1-31), or the days from day until to, over the end of the month " +
                    "too. period (start, middle, end, last) instead of day and to.",
            ),
            spec(
                "condition.is_shabbat",
                "בשבת או בחג",
                mapOf("city" to p(ParamType.TEXT)),
                CONDITION_RETURNS + r("until" to ValueType.DATETIME, "name" to ValueType.TEXT),
                ToolKind.CONDITION,
                pure = true,
                since = AUTOMATIONS,
                description = "From candle lighting on the eve of a Shabbat or holiday until havdalah.",
            ),
            spec(
                "condition.zmanim",
                "לפי זמני היום",
                mapOf(
                    "after" to p(ParamType.TEXT),
                    "before" to p(ParamType.TEXT),
                    "light" to p(ParamType.TEXT),
                    "city" to p(ParamType.TEXT),
                    "opinion" to p(ParamType.TEXT),
                ),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = "0.6",
                description = "after, before: zmanim.get ids. After a zman of the evening holds until sunrise, after " +
                    "one of the day until midnight; both: between them. light: dark or light, instead of them.",
            ),
            spec(
                "condition.date",
                "בתאריך או ביום מיוחד",
                mapOf(
                    "day" to p(ParamType.NUMBER),
                    "month" to p(ParamType.TEXT),
                    "kind" to p(ParamType.TEXT),
                    "city" to p(ParamType.TEXT),
                ),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = "0.6",
                description = "day of the month; month: december, or elul, and then day is of the Hebrew month; " +
                    "kind: rosh_chodesh, fast, chol_hamoed, holiday_eve, chanukah, purim or omer. All that are given hold.",
            ),
        )

    /** The version automations come in. */
    private const val AUTOMATIONS = "0.4"

    private val TRIGGER_RETURNS
        get() = r(
            "at" to ValueType.TEXT,
            "next" to ValueType.DATETIME,
            TEXT to ValueType.TEXT,
            "nextText" to ValueType.TEXT,
        )

    private val CONDITION_RETURNS get() = r("value" to ValueType.BOOLEAN, TEXT to ValueType.TEXT)

    /** What a device trigger answers: what to watch, the card's text, and the permissions the app needs to see it. */
    private val DEVICE_RETURNS
        get() = r("watch" to ValueType.TEXT, TEXT to ValueType.TEXT, "permissions" to ValueType.LIST)

    private const val ZMANIM_DESCRIPTION =
        "which: a Zman id (candle_lighting, havdalah, sunrise, sunset, tzeit, chatzot; since 0.3 also alot, " +
            "misheyakir, sof_shma, sof_tefila, mincha_gedola, mincha_ketana, plag, tzeit_rt, chatzot_layla, " +
            "fast_start, fast_end). Jerusalem by default."

    private const val READ_CALENDAR = "android.permission.READ_CALENDAR"
    private const val READ_CONTACTS = "android.permission.READ_CONTACTS"
    private const val READ_CALL_LOG = "android.permission.READ_CALL_LOG"

    /** For the players that show nobody what they have; Android 12 and before call it READ_EXTERNAL_STORAGE. */
    private const val READ_MEDIA_AUDIO = "android.permission.READ_MEDIA_AUDIO"
    private const val SEND_SMS = "android.permission.SEND_SMS"
    private const val BLUETOOTH_CONNECT = DeviceEvents.BLUETOOTH_CONNECT
    private const val FINE_LOCATION = DeviceEvents.FINE_LOCATION
    private const val BACKGROUND_LOCATION = DeviceEvents.BACKGROUND_LOCATION

    /** Platform builtins of engine 0.1, implemented by the app (`android/app/.../executors`). */
    val PLATFORM: List<BuiltinSpec> = listOf(
        spec(
            "notes.create",
            "פתק חדש",
            mapOf(TEXT to p(ParamType.TEXT, true), "title" to p(ParamType.TEXT)),
            r("id" to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "notes.append",
            "הוספה לפתק",
            mapOf(TEXT to p(ParamType.TEXT, true), "note" to p(ParamType.TEXT), "id" to p(ParamType.NUMBER)),
            r("id" to ValueType.INTEGER, "title" to ValueType.TEXT, TEXT to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "notes.search",
            "חיפוש בפתקים",
            mapOf("query" to p(ParamType.TEXT)),
            r("items" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "notes.read",
            "הקראת פתק",
            mapOf("note" to p(ParamType.TEXT), "id" to p(ParamType.NUMBER)),
            r(
                "title" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
                "summary" to ValueType.TEXT,
                "more" to ValueType.BOOLEAN,
            ),
            ToolKind.QUERY,
            since = "0.6",
        ),
        spec("notes.open", "פתיחת פתק", null),
        spec(
            "apps.actions",
            "פעולות של אפליקציה",
            mapOf("app" to p(ParamType.APP, true)),
            r(
                "app" to ValueType.TEXT,
                "package" to ValueType.TEXT,
                "capabilities" to ValueType.LIST,
                "shortcuts" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description =
            "What an installed app declares in its shortcuts.xml: its App Actions (built-in intents) and " +
                "its static shortcuts. Experimental.",
            since = "0.3",
        ),
        spec(
            "screen.read",
            "הקראת המסך",
            emptyMap(),
            r(
                "text" to ValueType.TEXT,
                "numbers" to ValueType.LIST,
                "addresses" to ValueType.LIST,
                "address" to ValueType.TEXT,
                "gist" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description =
            "The text of the screen under the assistant, from Android when it is the default assistant or " +
                "from root, and the phone numbers in it. Kept in memory for the open window only. Since " +
                "0.5 also the street addresses in it, and gist: the line a reminder about it is for.",
            since = "0.3",
        ),
        spec(
            "screen.capture",
            "צילום מסך",
            emptyMap(),
            r("name" to ValueType.TEXT, "uri" to ValueType.URL, TEXT to ValueType.TEXT),
            description =
            "Saves a picture of the screen under the assistant to Pictures/Screenshots, from Android when " +
                "it is the default assistant or from root. Never the camera.",
            since = "0.5",
        ),
        spec(
            "screen.off",
            "כיבוי המסך",
            emptyMap(),
            r(TEXT to ValueType.TEXT),
            description = "Turns the screen off, as the power button does. Needs root and \"פעולות רוט\" on.",
            since = "0.6",
        ),
        spec("notes.delete", "מחיקת פתק", null, undoable = true),
        spec(
            "reminders.create",
            "תזכורת חדשה",
            mapOf(
                TEXT to p(ParamType.TEXT, true),
                "when" to p(ParamType.DATETIME, true),
                "repeat" to p(ParamType.TEXT),
                "days" to p(ParamType.WEEKDAYS),
                "day" to p(ParamType.INTEGER),
                "date" to p(ParamType.DATE),
                "style" to p(ParamType.TEXT),
            ),
            r("id" to ValueType.TEXT, "every" to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "reminders.list",
            "תזכורות",
            mapOf("range" to p(ParamType.TEXT)),
            r(
                "count" to ValueType.INTEGER,
                "items" to ValueType.LIST,
                "days" to ValueType.LIST,
                "summary" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
        ),
        spec("reminders.complete", "סימון תזכורת", null, undoable = true),
        spec("reminders.snooze", "דחיית תזכורת", null, undoable = true),
        spec(
            "reminders.move",
            "תזכורת בזמן אחר",
            mapOf(
                "text" to p(ParamType.TEXT),
                "at" to p(ParamType.TIME),
                "day" to p(ParamType.DATE),
                "which" to p(ParamType.TEXT),
                "date" to p(ParamType.DATE),
                "time" to p(ParamType.TIME),
                "by" to p(ParamType.DURATION),
                "in" to p(ParamType.DURATION),
            ),
            r(
                TEXT to ValueType.TEXT,
                "date" to ValueType.DATE,
                "time" to ValueType.TIME,
                "once" to ValueType.BOOLEAN,
            ),
            undoable = true,
            description = "Which: text, at, day, or which: rang. To when: in, by, or date and time.",
            since = "0.6",
        ),
        spec("reminder.notify", "התראה", null),
        spec(
            "lists.add",
            "הוספה לרשימה",
            mapOf("list" to p(ParamType.LIST), "to" to p(ParamType.TEXT), "items" to p(ParamType.TEXT, true)),
            r("list" to ValueType.TEXT, "items" to ValueType.LIST),
            undoable = true,
        ),
        spec(
            "lists.remove",
            "הסרה מרשימה",
            mapOf("list" to p(ParamType.LIST), "item" to p(ParamType.TEXT, true)),
            r("removed" to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "lists.show",
            "הצגת רשימה",
            mapOf("list" to p(ParamType.LIST), "to" to p(ParamType.TEXT)),
            r("list" to ValueType.TEXT, "items" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "lists.create",
            "רשימה חדשה",
            mapOf("name" to p(ParamType.TEXT, true)),
            r(
                "list" to ValueType.TEXT,
                "created" to ValueType.BOOLEAN,
                TEXT to ValueType.TEXT,
                "ask" to ValueType.TEXT,
            ),
            undoable = true,
        ),
        spec(
            "lists.clear_done",
            "ניקוי רשימה",
            mapOf("list" to p(ParamType.LIST)),
            r("list" to ValueType.TEXT, "count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "lists.all",
            "הרשימות שיש",
            emptyMap(),
            r("count" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            since = "0.6",
        ),
        spec(
            "lists.has",
            "האם פריט ברשימה",
            mapOf("item" to p(ParamType.TEXT, true), "list" to p(ParamType.LIST), "to" to p(ParamType.TEXT)),
            r("found" to ValueType.BOOLEAN, "list" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            since = "0.6",
        ),
        spec(
            "lists.change",
            "ריקון, מחיקה ושינוי שם של רשימה",
            mapOf("do" to p(ParamType.TEXT, true), "list" to p(ParamType.LIST, true), "name" to p(ParamType.TEXT)),
            r("list" to ValueType.TEXT, "count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            description = "do: empty, delete or rename (to name). Only the list of that very name.",
            since = "0.6",
        ),
        spec(
            "lists.move",
            "העברת פריט לרשימה אחרת",
            mapOf(
                "item" to p(ParamType.TEXT, true),
                "list" to p(ParamType.LIST),
                "to" to p(ParamType.TEXT, true),
            ),
            r("list" to ValueType.TEXT, "moved" to ValueType.LIST, TEXT to ValueType.TEXT),
            undoable = true,
            since = "0.6",
        ),
        spec(
            "history.last",
            "בקשות קודמות",
            mapOf("query" to p(ParamType.TEXT), "date" to p(ParamType.DATE)),
            r("count" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            description = "What was asked before: the last request and its answer, or those of a day or a word.",
            since = "0.6",
        ),
        spec("assistant.undo", "ביטול", emptyMap()),
        spec(
            "assistant.repeat",
            "חזרה על התשובה",
            emptyMap(),
            r(TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            since = "0.3",
        ),
        spec(
            "assistant.help",
            "עזרה",
            mapOf("examples" to p(ParamType.TEXT)),
            r("examples" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "torch.set",
            "פנס",
            mapOf("state" to p(ParamType.TEXT)),
            r("state" to ValueType.TEXT, TEXT to ValueType.TEXT),
            undoable = true,
            restorable = true,
            description = "Turns the flashlight on, off or over (toggle); text says the new state.",
        ),
        spec(
            "volume.set",
            "עוצמת קול",
            mapOf("level" to p(ParamType.PERCENT, true), "stream" to p(ParamType.TEXT)),
            undoable = true,
            restorable = true,
        ),
        spec(
            "volume.adjust",
            "שינוי עוצמה",
            mapOf(
                "direction" to p(ParamType.TEXT, true),
                "steps" to p(ParamType.INTEGER),
                "by" to p(ParamType.PERCENT),
                "stream" to p(ParamType.TEXT),
            ),
            undoable = true,
            restorable = true,
        ),
        spec(
            "volume.sound",
            "עוצמת הצלצול והשעון המעורר",
            mapOf(
                "sound" to p(ParamType.TEXT, true),
                "direction" to p(ParamType.TEXT),
                "level" to p(ParamType.PERCENT),
                "extreme" to p(ParamType.TEXT),
            ),
            r("level" to ValueType.PERCENT, TEXT to ValueType.TEXT),
            undoable = true,
            restorable = true,
            description = "The volume of `ring`, `alarm`, `notification` or `call`: a level, an extreme or a way.",
            since = "0.6",
        ),
        spec(
            "ringer.set",
            "מצב צלצול",
            mapOf("mode" to p(ParamType.TEXT, true)),
            r("mode" to ValueType.TEXT, "text" to ValueType.TEXT),
            undoable = true,
            restorable = true,
            since = "0.2",
        ),
        spec(
            "dnd.set",
            "נא לא להפריע",
            mapOf("state" to p(ParamType.TEXT)),
            r("state" to ValueType.TEXT, "text" to ValueType.TEXT),
            undoable = true,
            restorable = true,
            since = "0.2",
        ),
        spec(
            "setting.state",
            "האם הגדרה דלוקה",
            mapOf("setting" to p(ParamType.TEXT, true)),
            r(
                "known" to ValueType.BOOLEAN,
                "on" to ValueType.BOOLEAN,
                TEXT to ValueType.TEXT,
                "label" to ValueType.TEXT,
                "change" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "Whether a setting of device.toggle, `torch` or `dnd` is on, or how it rings (`ringer`).",
            since = "0.6",
        ),
        spec(
            "sound.status",
            "מצב הצלצול והעוצמות",
            mapOf("sound" to p(ParamType.TEXT)),
            r("mode" to ValueType.TEXT, "level" to ValueType.PERCENT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            description = "How loud `media`, `ring`, `alarm` or `call` is; without one, how the phone rings and all.",
            since = "0.6",
        ),
        spec(
            "change.hold",
            "שינוי לזמן קצוב",
            mapOf(
                "what" to p(ParamType.TEXT, true),
                "value" to p(ParamType.TEXT, true),
                "duration" to p(ParamType.DURATION),
                "until" to p(ParamType.DATETIME),
            ),
            r("until" to ValueType.TEXT, TEXT to ValueType.TEXT),
            undoable = true,
            description =
            "Changes `ringer`, `dnd`, `torch` or a setting of device.toggle for a duration or until a time, " +
                "at most a week, and puts back then what was before (change.back).",
            since = "0.6",
        ),
        spec(
            "change.back",
            "חזרה אחרי זמן קצוב",
            mapOf(
                "what" to p(ParamType.TEXT, true),
                "to" to p(ParamType.TEXT, true),
                "from" to p(ParamType.TEXT),
            ),
            r(TEXT to ValueType.TEXT),
            description = "The end of change.hold, which keeps this call for its time. Not for packs.",
            since = "0.6",
        ),
        spec(
            "brightness.set",
            "בהירות",
            mapOf(
                "level" to p(ParamType.PERCENT),
                "direction" to p(ParamType.TEXT),
                "steps" to p(ParamType.INTEGER),
                "by" to p(ParamType.PERCENT),
            ),
            r("level" to ValueType.INTEGER, "auto" to ValueType.BOOLEAN, "text" to ValueType.TEXT),
            undoable = true,
            restorable = true,
            since = "0.2",
        ),
        spec(
            "phone.vibrate",
            "רטט",
            emptyMap(),
            description = "Three short buzzes, also in silent mode.",
            since = "0.6",
        ),
        spec(
            "notify.show",
            "התראה",
            mapOf(TEXT to p(ParamType.TEXT, true)),
            r(TEXT to ValueType.TEXT),
            undoable = true,
            description = "A notification that says text, with a sound.",
            since = "0.6",
        ),
        spec(
            "clipboard.copy",
            "העתקה ללוח",
            mapOf(TEXT to p(ParamType.TEXT, true)),
            r(TEXT to ValueType.TEXT),
            since = "0.6",
        ),
        spec(
            "rotation.set",
            "סיבוב המסך",
            mapOf("state" to p(ParamType.TEXT)),
            r("state" to ValueType.TEXT, TEXT to ValueType.TEXT),
            undoable = true,
            restorable = true,
            description = "Whether the screen turns with the phone: on (the default) or off.",
            since = "0.6",
        ),
        spec(
            "screen.timeout",
            "זמן עד כיבוי המסך",
            mapOf("duration" to p(ParamType.DURATION, true)),
            r("seconds" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            restorable = true,
            description = "How long the screen stays on untouched, from 15 seconds to 30 minutes.",
            since = "0.6",
        ),
        spec(
            "compass.read",
            "מצפן",
            mapOf("to" to p(ParamType.TEXT)),
            r(
                "heading" to ValueType.INTEGER,
                "bearing" to ValueType.INTEGER,
                "turn" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description =
            "Which way the phone points, and the way to `north`, `east`, `south`, `west`, `jerusalem` or a " +
                "locality of the bundled list. Only a place takes the position.",
            since = "0.6",
        ),
        spec(
            "usage.time",
            "זמן מסך",
            mapOf("app" to p(ParamType.TEXT), "day" to p(ParamType.TEXT)),
            r("minutes" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            permissions = setOf(PhoneEvents.USAGE_ACCESS),
            description = "How long the phone or one app was used `today` or `yesterday`, and which apps the most.",
            since = "0.6",
        ),
        spec(
            "screen.turn",
            "המסך לרוחב או לאורך",
            mapOf("way" to p(ParamType.TEXT)),
            r("way" to ValueType.TEXT, TEXT to ValueType.TEXT),
            undoable = true,
            description = "Turns the screen `wide` or `tall` and holds it; without `way`, to the other of the two.",
            since = "0.6",
        ),
        spec(
            "text.size",
            "גודל הטקסט",
            mapOf("change" to p(ParamType.TEXT, true)),
            r("percent" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            description = "The size of the text on the whole phone: a step `bigger` or `smaller`, or `normal`.",
            since = "0.6",
        ),
        spec(
            "battery.status",
            "סוללה",
            emptyMap(),
            r("percent" to ValueType.INTEGER, "charging" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "storage.status",
            "אחסון",
            emptyMap(),
            r(
                "free" to ValueType.TEXT,
                "total" to ValueType.TEXT,
                "usedPercent" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            since = "0.6",
        ),
        spec(
            "media.latest",
            "התמונה או ההקלטה האחרונה",
            mapOf(
                "kind" to p(ParamType.TEXT, true),
                "share" to p(ParamType.BOOLEAN),
                "trash" to p(ParamType.BOOLEAN),
            ),
            r("what" to ValueType.TEXT, "name" to ValueType.TEXT, "when" to ValueType.TEXT, TEXT to ValueType.TEXT),
            description = "Opens the newest `photo`, `screenshot`, `video` or `recording`, shares or trashes it.",
            since = "0.6",
        ),
        spec(
            "clipboard.write",
            "העתקה ללוח",
            mapOf("text" to p(ParamType.TEXT, true)),
            r("copied" to ValueType.TEXT),
            since = "0.6",
        ),
        spec(
            "clipboard.read",
            "מה הועתק",
            emptyMap(),
            r("found" to ValueType.BOOLEAN, "copied" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            description = "The text on the clipboard. Not what was marked as sensitive, such as a password.",
            since = "0.6",
        ),
        spec("settings.open", "הגדרות", mapOf("panel" to p(ParamType.TEXT, true)), opensScreen = true),
        spec("media.control", "שליטה במדיה", mapOf("command" to p(ParamType.TEXT, true))),
        spec(
            "apps.open",
            "פתיחת אפליקציה",
            mapOf("app" to p(ParamType.APP, true)),
            r("package" to ValueType.TEXT),
            opensScreen = true,
        ),
        spec(
            "intent.send",
            "אינטנט",
            mapOf(
                "uri" to p(ParamType.TEXT, true),
                "how" to p(ParamType.TEXT),
                "label" to p(ParamType.TEXT),
            ),
            r("label" to ValueType.TEXT, TEXT to ValueType.TEXT),
            opensScreen = true,
            description = "Sends an intent, written as Android's own intent URI (Intent.toUri): opens a screen or a " +
                "shortcut of another app, or, with how = broadcast or service, sends it to a receiver or starts a " +
                "service. label is what it is called.",
            since = "0.5",
        ),
        spec(
            "apps.find",
            "חיפוש אפליקציה",
            mapOf("query" to p(ParamType.TEXT, true)),
            r("found" to ValueType.BOOLEAN, "package" to ValueType.TEXT, "label" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "contacts.numbers",
            "המספרים של איש קשר",
            mapOf("query" to p(ParamType.TEXT, true), "all" to p(ParamType.BOOLEAN)),
            r(
                "count" to ValueType.INTEGER,
                "name" to ValueType.TEXT,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description = "Every number of the contact, or of each one the name fits as well; with all, of everyone " +
                "with that name. No match is a failure.",
            since = "0.6",
        ),
        spec(
            "contacts.address",
            "הכתובת של איש קשר",
            mapOf("query" to p(ParamType.TEXT, true)),
            r(
                "count" to ValueType.INTEGER,
                "name" to ValueType.TEXT,
                "address" to ValueType.TEXT,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description =
            "The address on the contact's card, or a row for each one when there are several. No address is " +
                "a failure.",
            since = "0.6",
        ),
        spec(
            "contacts.who",
            "של מי המספר",
            mapOf("number" to p(ParamType.PHONE, true)),
            r(
                "found" to ValueType.BOOLEAN,
                "name" to ValueType.TEXT,
                "number" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description = "Whose number it is in the contacts, or that it is not there.",
            since = "0.6",
        ),
        spec(
            "contacts.mail",
            "המייל של איש קשר",
            mapOf("query" to p(ParamType.TEXT, true), "optional" to p(ParamType.BOOLEAN)),
            r(
                "count" to ValueType.INTEGER,
                "name" to ValueType.TEXT,
                "mail" to ValueType.TEXT,
                "ambiguous" to ValueType.BOOLEAN,
                "question" to ValueType.TEXT,
                "note" to ValueType.TEXT,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description = "The mail address on the contact's card, or a row for each contact that the name fits as " +
                "well. No address is a failure, unless optional.",
            since = "0.6",
        ),
        spec(
            "contacts.whatsapp",
            "שורת השיחה של וואטסאפ",
            mapOf("number" to p(ParamType.PHONE, true), "video" to p(ParamType.BOOLEAN)),
            r("uri" to ValueType.TEXT, "type" to ValueType.TEXT),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description =
            "The row that WhatsApp keeps in the contacts to call the number, for an intent. A number that " +
                "is not in WhatsApp is a failure.",
            since = "0.6",
        ),
        spec(
            "contacts.find",
            "חיפוש איש קשר",
            mapOf(
                "query" to p(ParamType.TEXT, true),
                "limit" to p(ParamType.INTEGER),
                "require" to p(ParamType.BOOLEAN),
                "line" to p(ParamType.TEXT),
            ),
            r(
                "found" to ValueType.BOOLEAN,
                "name" to ValueType.TEXT,
                "phone" to ValueType.TEXT,
                "phoneDigits" to ValueType.TEXT,
                "uri" to ValueType.TEXT,
                "intl" to ValueType.TEXT,
                "ambiguous" to ValueType.BOOLEAN,
                "card" to ValueType.TEXT,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
            description = "Since 0.5, ambiguous when several contacts fit the name as well, with text and " +
                "items, a row for each; a full name picked right after is remembered for that name. line (mobile, " +
                "home or work) is for that number of theirs, and without one, ambiguous with the numbers there are.",
        ),
        spec(
            "phone.dial",
            "חיוג",
            mapOf(
                "number" to p(ParamType.PHONE, true),
                "direct" to p(ParamType.BOOLEAN),
                "name" to p(ParamType.TEXT),
                "speaker" to p(ParamType.BOOLEAN),
                "digits" to p(ParamType.TEXT),
            ),
            r(
                "number" to ValueType.TEXT,
                "direct" to ValueType.BOOLEAN,
                "action" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            opensScreen = true,
            description =
            "Opens the dialer on a number, or calls right away when direct is true or the \"חיוג ישיר\" " +
                "setting is on (needs CALL_PHONE). direct: false always opens the dialer. Since 0.5, text says " +
                "what was done, to name when given, speaker starts the call on the speaker, and " +
                "digits are pressed once it is answered.",
        ),
        spec(
            "phone.end",
            "סיום שיחה",
            emptyMap(),
            r("done" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            description =
            "Ends the call that goes on, or turns down the one that rings (needs ANSWER_PHONE_CALLS, or " +
                "root). With no call, done is false and text says so.",
            since = "0.6",
        ),
        spec(
            "phone.answer",
            "מענה לשיחה",
            emptyMap(),
            r("done" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            description =
            "Answers the call that rings (needs ANSWER_PHONE_CALLS, or root). With none, done is false and text says so.",
            since = "0.6",
        ),
        spec(
            "events.add",
            "אירוע חדש ביומן של העוזר",
            mapOf(
                "title" to p(ParamType.TEXT, true),
                "when" to p(ParamType.DATETIME),
                "repeat" to p(ParamType.TEXT),
                "days" to p(ParamType.WEEKDAYS),
                "day" to p(ParamType.INTEGER),
                "time" to p(ParamType.TIME),
                "until" to p(ParamType.TIME),
                "length" to p(ParamType.DURATION),
                "last" to p(ParamType.DATE),
                "hebrew" to p(ParamType.BOOLEAN),
                "before" to p(ParamType.DURATION),
            ),
            r(
                "id" to ValueType.TEXT,
                "title" to ValueType.TEXT,
                "date" to ValueType.DATE,
                "time" to ValueType.TIME,
                "until" to ValueType.TIME,
                "allDay" to ValueType.BOOLEAN,
                "hebrew" to ValueType.BOOLEAN,
                "when" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            undoable = true,
            description = "A new event in the assistant's own calendar, with no calendar app, account or permission. " +
                "A day without an hour (an as_said param) is an event of the whole day, and one said by its Hebrew " +
                "date is kept and repeats by it. repeat: yearly, monthly, weekly or daily; or days with an optional " +
                "time, for an event of every week; or repeat: month_end, hebrew_month_end or hebrew_monthly (with " +
                "day) and an optional time.",
            since = "0.5",
        ),
        spec(
            "events.change",
            "ביטול, העברה או אורך של אירוע ביומן",
            mapOf(
                "do" to p(ParamType.TEXT, true),
                "text" to p(ParamType.TEXT),
                "day" to p(ParamType.DATE),
                "at" to p(ParamType.TIME),
                "date" to p(ParamType.DATE),
                "time" to p(ParamType.TIME),
                "by" to p(ParamType.DURATION),
                "length" to p(ParamType.DURATION),
            ),
            r(
                "id" to ValueType.TEXT,
                "title" to ValueType.TEXT,
                "date" to ValueType.DATE,
                "time" to ValueType.TIME,
                "until" to ValueType.TIME,
                "when" to ValueType.TEXT,
            ),
            undoable = true,
            description =
            "Cancels an event of the assistant's own calendar (do: delete) or moves it (do: move) to date " +
                "and time, or later by a duration (sooner with do: earlier). do: longer and do: shorter change how " +
                "long it is, by that duration or to length. It is the next one whose name is text, or the only one " +
                "of its day and hour (at). An event that repeats, and one of the phone's calendars, are not changed.",
            since = "0.6",
        ),
        spec(
            "calendar.events",
            "אירועים ביומן",
            mapOf(
                "date" to p(ParamType.DATE),
                "range" to p(ParamType.TEXT),
                "time" to p(ParamType.TIME),
                "text" to p(ParamType.TEXT),
            ),
            r(
                "count" to ValueType.INTEGER,
                "reminders" to ValueType.INTEGER,
                "items" to ValueType.LIST,
                "days" to ValueType.LIST,
                "date" to ValueType.DATE,
                "day" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description =
            "What there is on one day (today by default), all-day things first: the events of the assistant's own " +
                "calendar, those of the phone's calendars when they may be read (READ_CALENDAR) and are shown (the " +
                "settings), and since 0.5 the reminders. range: week is the seven days from it, two_days it and the " +
                "day after it, next the first event after now, birthdays the next five in the coming year, and " +
                "free when the day is free, or whether it is at time. " +
                "text instead looks for an event or a reminder by its name: the next one in the coming year, or else " +
                "the last one of the past year.",
            since = "0.3",
        ),
        spec(
            "notifications.read",
            "ההתראות",
            mapOf("app" to p(ParamType.TEXT), "from" to p(ParamType.TEXT), "limit" to p(ParamType.INTEGER)),
            r(
                "count" to ValueType.INTEGER,
                "items" to ValueType.LIST,
                "first" to ValueType.OBJECT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The notifications on the phone, newest first, filtered by app or by who wrote; needs " +
                "notification access, which the user gives in the system settings.",
            since = "0.3",
        ),
        spec(
            "notifications.aloud",
            "הקראה של מה שהגיע",
            emptyMap(),
            r("spoken" to ValueType.BOOLEAN, "from" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.ACTION,
            description = "Reads aloud the message that the automation ran on (trigger.notification), or the newest " +
                "notification. Not spoken in silent mode without headphones.",
            since = "0.6",
        ),
        spec(
            "assistant.voice",
            "הקול של העוזר",
            mapOf("speed" to p(ParamType.TEXT), "replies" to p(ParamType.TEXT)),
            r(TEXT to ValueType.TEXT),
            ToolKind.ACTION,
            description =
            "speed: `slower`, `faster` or `normal`; or replies, when it answers aloud: `always`, `spoken` " +
                "(to what was said to it) or `never`.",
            since = "0.6",
        ),
        spec(
            "speech.say",
            "אמירה בקול",
            mapOf(TEXT to p(ParamType.TEXT, true)),
            r("spoken" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            ToolKind.ACTION,
            description = "Says text aloud with the phone's Hebrew voice, and waits until it was said. Not spoken in " +
                "silent mode without headphones. Fails with no_voice when the phone has no Hebrew voice.",
            since = "0.6",
        ),
        spec(
            "hearing.fix",
            "תיקון שמיעה",
            mapOf("heard" to p(ParamType.TEXT, true), "meant" to p(ParamType.TEXT, true)),
            r(
                "heard" to ValueType.TEXT,
                "meant" to ValueType.TEXT,
                "again" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            undoable = true,
            description = "Keeps that what speech recognition writes as heard is meant: from then on it is put right " +
                "before a spoken request is understood. again is the last request, put right.",
            since = "0.6",
        ),
        spec(
            "hearing.list",
            "תיקוני השמיעה",
            emptyMap(),
            r("count" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            since = "0.6",
        ),
        spec(
            "hearing.forget",
            "מחיקת תיקון שמיעה",
            mapOf("word" to p(ParamType.TEXT, true)),
            r("removed" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            since = "0.6",
        ),
        spec(
            "notifications.reply",
            "תשובה להתראה",
            mapOf(
                "from" to p(ParamType.TEXT, true),
                "text" to p(ParamType.TEXT, true),
                "app" to p(ParamType.TEXT),
            ),
            r("to" to ValueType.TEXT, "app" to ValueType.TEXT, TEXT to ValueType.TEXT),
            confirm = ConfirmPolicy.ALWAYS,
            description = "Replies through the reply action of the newest notification from someone; sends a message.",
            since = "0.3",
        ),
        spec(
            "notifications.latest",
            "למי עונים",
            mapOf("text" to p(ParamType.TEXT, true)),
            r(
                "from" to ValueType.TEXT,
                "app" to ValueType.TEXT,
                "message" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
                "request" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The newest notification that takes a reply, and the request that answers it with `text`.",
            since = "0.6",
        ),
        spec(
            "notifications.clear",
            "ניקוי ההתראות",
            emptyMap(),
            r("count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            description = "Dismisses the notifications that the user could swipe away; needs notification access.",
            since = "0.6",
        ),
        spec(
            "media.seek",
            "מעבר בתוך מה שמתנגן",
            mapOf("way" to p(ParamType.TEXT, true), "by" to p(ParamType.DURATION)),
            r("done" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            description =
            "Moves what is playing `forward` or `back` by a duration (half a minute without one), or to " +
                "its `start`; needs notification access.",
            since = "0.6",
        ),
        spec(
            "media.session",
            "מה מתנגן",
            mapOf("command" to p(ParamType.TEXT), "app" to p(ParamType.TEXT)),
            r(
                "playing" to ValueType.BOOLEAN,
                "title" to ValueType.TEXT,
                "artist" to ValueType.TEXT,
                "app" to ValueType.TEXT,
                "done" to ValueType.BOOLEAN,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "What a player plays, from the media sessions, or a command (play, pause, next, previous, " +
                "stop) to a player by name; needs notification access.",
            since = "0.3",
        ),
        spec(
            "music.find",
            "מה זה השם שביקשו לנגן",
            mapOf(
                "name" to p(ParamType.TEXT, true),
                "kind" to p(ParamType.TEXT),
                "order" to p(ParamType.TEXT),
                "player" to p(ParamType.TEXT),
            ),
            r("kind" to ValueType.TEXT, "search" to ValueType.BOOLEAN),
            description = "What a name to play is of: a song, an artist, an album, a playlist or a folder, as it was " +
                "said, as the library of the player has it, or as the user usually means. When none of them tells it " +
                "asks for the param `kind` of the tool, or lets the player search.",
            permissions = setOf(READ_MEDIA_AUDIO),
            since = "0.6",
        ),
        spec(
            "music.start",
            "ניגון מהספרייה של הנגן",
            mapOf(
                "name" to p(ParamType.TEXT, true),
                "kind" to p(ParamType.TEXT),
                "order" to p(ParamType.TEXT),
                "player" to p(ParamType.TEXT),
            ),
            r(
                "done" to ValueType.BOOLEAN,
                "kind" to ValueType.TEXT,
                "title" to ValueType.TEXT,
                "player" to ValueType.TEXT,
                "items" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            description = "Plays an artist, an album, a playlist or a folder from the library of a player, by its " +
                "name, also in random order. Several of one name, or none, are items to choose from. For a name " +
                "alone it only has the text: every player takes that by itself, from the pack (`music.find`).",
            permissions = setOf(READ_MEDIA_AUDIO),
            since = "0.6",
        ),
        spec(
            "music.library",
            "מה יש בנגן",
            mapOf(
                "kind" to p(ParamType.TEXT, true),
                "by" to p(ParamType.TEXT),
                "name" to p(ParamType.TEXT),
                "player" to p(ParamType.TEXT),
            ),
            r(
                "count" to ValueType.INTEGER,
                "player" to ValueType.TEXT,
                "items" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The artists, albums, playlists or folders of a player, with a request that " +
                "plays each; with `name`, whether there is one of that name.",
            permissions = setOf(READ_MEDIA_AUDIO),
            since = "0.6",
        ),
        spec(
            "music.mode",
            "סדר אקראי וחזרה",
            mapOf("mode" to p(ParamType.TEXT, true), "on" to p(ParamType.TEXT), "player" to p(ParamType.TEXT)),
            r("done" to ValueType.BOOLEAN, "player" to ValueType.TEXT, TEXT to ValueType.TEXT),
            description = "The order and the repeating of the player that plays: shuffle, in_order, repeat_one or " +
                "repeat_all, on or off.",
            since = "0.6",
        ),
        spec(
            "device.toggle",
            "הדלקה וכיבוי של הגדרה",
            mapOf("setting" to p(ParamType.TEXT, true), "on" to p(ParamType.TEXT, true)),
            r(
                "setting" to ValueType.TEXT,
                "on" to ValueType.BOOLEAN,
                "via" to ValueType.TEXT,
                "label" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            undoable = false,
            description = "Switches wifi, internet, bluetooth, airplane, location, dark_mode, battery_saver, nfc or " +
                "night_light itself: with WRITE_SECURE_SETTINGS, or as root once the user turned root actions on. " +
                "Fails with no_access otherwise, and the pack opens the panel.",
            since = "0.3",
        ),
        spec(
            "bluetooth.connect",
            "התחברות למכשיר בלוטות׳",
            mapOf("device" to p(ParamType.TEXT), "kind" to p(ParamType.TEXT), "on" to p(ParamType.TEXT)),
            r(
                "done" to ValueType.BOOLEAN,
                "name" to ValueType.TEXT,
                "on" to ValueType.BOOLEAN,
                "via" to ValueType.TEXT,
                "items" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            permissions = setOf("android.permission.BLUETOOTH_CONNECT"),
            description = "Connects a paired Bluetooth device by its name or by what it is, or disconnects it: up to " +
                "Android 10 by itself, from Android 11 as root once the user turned root actions on. Otherwise it " +
                "opens the Bluetooth settings. Several that fit are items to choose from.",
            since = "0.6",
        ),
        spec(
            "bluetooth.devices",
            "מכשירי בלוטות׳",
            emptyMap(),
            r(
                "count" to ValueType.INTEGER,
                "connected" to ValueType.LIST,
                "items" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf("android.permission.BLUETOOTH_CONNECT"),
            description = "The paired Bluetooth devices, which are connected, and a request that connects each.",
            since = "0.6",
        ),
        spec(
            "bluetooth.battery",
            "סוללה של מכשיר בלוטות׳",
            mapOf("device" to p(ParamType.TEXT), "kind" to p(ParamType.TEXT)),
            r("name" to ValueType.TEXT, "percent" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            permissions = setOf("android.permission.BLUETOOTH_CONNECT"),
            description = "How much battery a connected Bluetooth device has left, when it tells the phone.",
            since = "0.6",
        ),
        spec(
            "wifi.network",
            "השם של הוויפי",
            emptyMap(),
            r("connected" to ValueType.BOOLEAN, "name" to ValueType.TEXT, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            permissions = setOf("android.permission.ACCESS_FINE_LOCATION"),
            description = "The Wi-Fi that the phone is on. Android tells its name only with location.",
            since = "0.6",
        ),
        spec(
            "phone.about",
            "על הטלפון",
            mapOf("what" to p(ParamType.TEXT, true)),
            r(TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            description = "The `version` of Android, the `model` of the phone, or since when it is on (`uptime`).",
            since = "0.6",
        ),
        spec(
            "wiki.answer",
            "תשובה מוויקיפדיה",
            mapOf("query" to p(ParamType.TEXT), "random" to p(ParamType.BOOLEAN)),
            r(
                "file" to ValueType.BOOLEAN,
                "found" to ValueType.BOOLEAN,
                "title" to ValueType.TEXT,
                "more" to ValueType.BOOLEAN,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "What the opening of an article says, by its name, out of the file of Wikipedia (ZIM) that " +
                "the user chose in the settings. Without a file there is no text. Several meanings are items to " +
                "choose from. With random it is any article.",
            since = "0.6",
        ),
        spec(
            "wiki.fact",
            "פרט מוויקיפדיה",
            mapOf(
                "query" to p(ParamType.TEXT, true),
                "what" to p(ParamType.TEXT, true),
                "event" to p(ParamType.TEXT),
            ),
            r(
                "file" to ValueType.BOOLEAN,
                "found" to ValueType.BOOLEAN,
                "title" to ValueType.TEXT,
                "question" to ValueType.TEXT,
                "more" to ValueType.BOOLEAN,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "One thing that an article of the file of Wikipedia says of its subject: where or when " +
                "they were born or died, their age, the capital of a country, how high a mountain is. As wiki.answer.",
            since = "0.6",
        ),
        spec(
            "wiki.next",
            "המשך הערך",
            emptyMap(),
            r(
                "open" to ValueType.BOOLEAN,
                "title" to ValueType.TEXT,
                "more" to ValueType.BOOLEAN,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The next part of the article that wiki.answer opened in the last few minutes, if one is.",
            since = "0.6",
        ),
        spec(
            "wiki.save",
            "ערך מוויקיפדיה בפתק",
            mapOf("query" to p(ParamType.TEXT)),
            r(
                "file" to ValueType.BOOLEAN,
                "saved" to ValueType.BOOLEAN,
                "id" to ValueType.TEXT,
                "title" to ValueType.TEXT,
                "items" to ValueType.LIST,
                TEXT to ValueType.TEXT,
            ),
            undoable = true,
            description =
            "Writes a note of what was just read of an article of Wikipedia, by its name or the last one; " +
                "of one that was not, how it opens. Several meanings are items to choose from, as in wiki.answer.",
            since = "0.6",
        ),
        spec(
            "places.saved",
            "כתובת שמורה",
            mapOf("place" to p(ParamType.TEXT, true)),
            r(
                "place" to ValueType.TEXT,
                "address" to ValueType.TEXT,
                "label" to ValueType.TEXT,
                "to" to ValueType.TEXT,
                "geo" to ValueType.URL,
            ),
            ToolKind.QUERY,
            description = "The address saved in the settings for home or work; fails when none was saved.",
            since = "0.3",
        ),
        spec(
            "alarm.next",
            "השעון המעורר הבא",
            emptyMap(),
            r(
                "found" to ValueType.BOOLEAN,
                "time" to ValueType.TEXT,
                "date" to ValueType.TEXT,
                "day" to ValueType.TEXT,
                "in" to ValueType.TEXT,
                "package" to ValueType.TEXT,
                "app" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "When the next alarm clock rings, from AlarmManager, whichever app set it; " +
                "none is not a failure.",
            since = "0.3",
        ),
        spec(
            "calllog.last",
            "השיחה האחרונה",
            mapOf("type" to p(ParamType.TEXT), "many" to p(ParamType.BOOLEAN)),
            r(
                "found" to ValueType.BOOLEAN,
                "name" to ValueType.TEXT,
                "number" to ValueType.TEXT,
                "saved" to ValueType.BOOLEAN,
                "kind" to ValueType.TEXT,
                "time" to ValueType.TEXT,
                "day" to ValueType.TEXT,
                "count" to ValueType.INTEGER,
                "items" to ValueType.LIST,
                "rows" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CALL_LOG),
            description =
            "type: any (default), missed, incoming or outgoing. The last call of that kind; for missed, " +
                "the missed calls of the last week, up to 3.",
            since = "0.3",
        ),
        spec(
            "calllog.find",
            "שאלות על שיחות",
            mapOf("contact" to p(ParamType.TEXT), "type" to p(ParamType.TEXT), "day" to p(ParamType.TEXT)),
            r(
                "found" to ValueType.BOOLEAN,
                "count" to ValueType.INTEGER,
                "name" to ValueType.TEXT,
                "number" to ValueType.TEXT,
                "callback" to ValueType.TEXT,
                "callTo" to ValueType.TEXT,
                "kind" to ValueType.TEXT,
                "time" to ValueType.TEXT,
                "day" to ValueType.TEXT,
                "items" to ValueType.LIST,
                "ask" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CALL_LOG),
            description =
            "The calls with a contact (by name), of a day (today, yesterday), or not returned: type any (default), " +
                "from, to, missed or unreturned (the numbers whose latest call of the last week was missed).",
            since = "0.4",
        ),
        spec(
            "sms.send",
            "שליחת SMS",
            mapOf(
                "number" to p(ParamType.PHONE, true),
                TEXT to p(ParamType.TEXT, true),
                "name" to p(ParamType.TEXT),
            ),
            r("sent" to ValueType.BOOLEAN, "opened" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
            permissions = setOf(SEND_SMS),
            confirm = ConfirmPolicy.ALWAYS,
            description = "Sends by itself with SEND_SMS; without it, or when sending fails, opens the message ready " +
                "in the messaging app.",
            since = "0.3",
        ),
        spec(
            "places.remember",
            "שמירת מיקום של מקום",
            mapOf("place" to p(ParamType.TEXT, true)),
            r(
                "place" to ValueType.TEXT,
                "label" to ValueType.TEXT,
                "latitude" to ValueType.NUMBER,
                "longitude" to ValueType.NUMBER,
                "accuracy" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            permissions = setOf(FINE_LOCATION),
            undoable = true,
            description = "Saves where the phone is now as the position of place (home or work), which trigger.place " +
                "watches. Fails on a position older than two minutes or less precise than 500 meters.",
            since = AUTOMATIONS,
        ),
        spec(
            "location.here",
            "איפה אני",
            emptyMap(),
            r(
                "latitude" to ValueType.NUMBER,
                "longitude" to ValueType.NUMBER,
                "lat" to ValueType.TEXT,
                "lon" to ValueType.TEXT,
                "accuracy" to ValueType.INTEGER,
                "place" to ValueType.TEXT,
                "distanceKm" to ValueType.NUMBER,
                "inside" to ValueType.BOOLEAN,
                "geo" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(FINE_LOCATION),
            description = "The position from GPS (offline) and the locality it is in or nearest to, from the bundled " +
                "GeoNames list (Localities).",
            since = "0.3",
        ),
        spec(
            "transit.departures",
            "זמני יציאה בתחנה",
            mapOf("stop" to p(ParamType.TEXT, true), "line" to p(ParamType.TEXT)),
            r(
                "code" to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "address" to ValueType.TEXT,
                "lat" to ValueType.NUMBER,
                "lon" to ValueType.NUMBER,
                "dial" to ValueType.TEXT,
                "call" to ValueType.TEXT,
                "count" to ValueType.INTEGER,
                "next" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The next departures at a stop (its code, or a name to search for), from Moovidos's query " +
                "API, offline and by the timetable.",
            since = "0.3",
        ),
        spec(
            "transit.nearby",
            "תחנות קרובות",
            mapOf(
                "lat" to p(ParamType.NUMBER),
                "lon" to p(ParamType.NUMBER),
                "place" to p(ParamType.TEXT),
                "line" to p(ParamType.TEXT),
                "limit" to p(ParamType.INTEGER),
            ),
            r(
                "code" to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "address" to ValueType.TEXT,
                "distance" to ValueType.INTEGER,
                "count" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description =
            "The stops nearest a point or a named place, with their lines, from Moovidos; with line, only " +
                "the stops it goes through.",
            since = "0.3",
        ),
        spec(
            "transit.route",
            "מסלול בתחבורה ציבורית",
            mapOf(
                "to" to p(ParamType.TEXT, true),
                "from" to p(ParamType.TEXT),
                "lat" to p(ParamType.NUMBER),
                "lon" to p(ParamType.NUMBER),
                "time" to p(ParamType.TEXT),
                "date" to p(ParamType.TEXT),
                "arrive_by" to p(ParamType.BOOLEAN),
            ),
            r(
                "departure" to ValueType.TEXT,
                "arrival" to ValueType.TEXT,
                "minutes" to ValueType.INTEGER,
                "transfers" to ValueType.INTEGER,
                "from" to ValueType.TEXT,
                "to" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "The recommended trip by bus or train, from a named place or a point, from Moovidos.",
            since = "0.3",
        ),
        spec(
            "transit.line",
            "קו וכיווניו",
            mapOf("line" to p(ParamType.TEXT, true)),
            r(
                "line" to ValueType.TEXT,
                "agency" to ValueType.TEXT,
                "count" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "A line's directions, from Moovidos.",
            since = "0.3",
        ),
        spec(
            "transit.dial",
            "חיוג למוקד הקווים",
            mapOf("stop" to p(ParamType.TEXT, true), "line" to p(ParamType.TEXT), "direct" to p(ParamType.BOOLEAN)),
            r(
                "code" to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "number" to ValueType.TEXT,
                "lines" to ValueType.TEXT,
                "direct" to ValueType.BOOLEAN,
                "action" to ValueType.TEXT,
            ),
            opensScreen = true,
            description = "The lines' call-center number for a stop and its lines (one, several or all), from " +
                "Moovidos: opens the dialer, or calls right away when direct is true or the \"חיוג ישיר\" setting " +
                "is on (needs CALL_PHONE).",
            since = "0.3",
        ),
        spec(
            "app.query",
            "שאילתה לאפליקציה",
            // Free arguments: every one but app, type, list, line, title and limit goes into the query.
            null,
            r("app" to ValueType.TEXT, "type" to ValueType.TEXT, "count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            description = "Asks an app that implements the inter-app query contract (ozer-app-query/1) and returns " +
                "its answer's data as fields, with an optional list read as lines (list, line, title, limit).",
            since = "0.3",
        ),
        spec(
            "content.query",
            "קריאה מספק תוכן",
            // Free arguments, checked by the validator's content-query rule: uri, projection, selection, args, sort,
            // where, limit, require, line and title.
            null,
            r(
                "authority" to ValueType.TEXT,
                "count" to ValueType.INTEGER,
                "rows" to ValueType.LIST,
                "first" to ValueType.OBJECT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            description = "Rows from another app's content provider (uri, projection, selection, args, sort), " +
                "filtered by where and capped by limit; first is the first row, and line reads them as lines.",
            since = "0.3",
        ),
        spec(
            "stopwatch.start",
            "הפעלת סטופר",
            emptyMap(),
            r("started" to ValueType.BOOLEAN, "seconds" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            description = "The assistant's own stopwatch; says how long it has run when it is running already.",
            since = "0.3",
        ),
        spec(
            "stopwatch.stop",
            "עצירת סטופר",
            emptyMap(),
            r(
                "stopped" to ValueType.BOOLEAN,
                "seconds" to ValueType.INTEGER,
                "clock" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            undoable = true,
            since = "0.3",
        ),
        spec(
            "stopwatch.status",
            "כמה זמן בסטופר",
            emptyMap(),
            r(
                "running" to ValueType.BOOLEAN,
                "seconds" to ValueType.INTEGER,
                "clock" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            since = "0.3",
        ),
        spec(
            "timers.start",
            "הפעלת טיימר של העוזר",
            mapOf("duration" to p(ParamType.DURATION, true), "label" to p(ParamType.TEXT)),
            r(
                "id" to ValueType.TEXT,
                "seconds" to ValueType.INTEGER,
                "until" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            undoable = true,
            description = "The assistant's own timer: needs no clock app, several at once, rings until it is stopped.",
            since = "0.5",
        ),
        spec(
            "timers.stop",
            "עצירת טיימר של העוזר",
            mapOf(
                "label" to p(ParamType.TEXT),
                "duration" to p(ParamType.DURATION),
                "which" to p(ParamType.TEXT),
            ),
            r("stopped" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            undoable = true,
            description = "The one that rings, or the one that runs; by name or length; `which: all` for every one.",
            since = "0.5",
        ),
        spec(
            "timers.change",
            "הוספת זמן לטיימר, השהיה והמשך",
            mapOf("do" to p(ParamType.TEXT, true), "by" to p(ParamType.DURATION), "label" to p(ParamType.TEXT)),
            r("changed" to ValueType.INTEGER, TEXT to ValueType.TEXT),
            undoable = true,
            description = "do: add (by: how long), pause or resume. The one that is named, or the only one it fits.",
            since = "0.6",
        ),
        spec(
            "timers.left",
            "כמה זמן נשאר בטיימר של העוזר",
            mapOf("label" to p(ParamType.TEXT), "duration" to p(ParamType.DURATION)),
            r("count" to ValueType.INTEGER, "items" to ValueType.LIST, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            since = "0.5",
        ),
    ) + DEVICE_CONDITIONS + PLACE_TRIGGERS + MINYANIM + AUTOMATION_CONTROLS

    /**
     * The saved automations by voice, from 0.4 (docs/platform/automation.md §3 and §6): pausing and resuming all of
     * them, listing them, and running one now by its name (the manual trigger). The app keeps them, so none is pure.
     */
    private val AUTOMATION_CONTROLS: List<BuiltinSpec>
        get() = listOf(
            spec(
                "automations.pause",
                "השהיית כל האוטומציות",
                emptyMap(),
                r("paused" to ValueType.BOOLEAN, "changed" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
                undoable = true,
                since = AUTOMATIONS,
                description = "Turns on \"pause all automations\": none runs until they are resumed. changed: false " +
                    "when they were paused already.",
            ),
            spec(
                "automations.resume",
                "חידוש האוטומציות",
                emptyMap(),
                r("paused" to ValueType.BOOLEAN, "changed" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
                undoable = true,
                since = AUTOMATIONS,
                description = "Turns off \"pause all automations\". changed: false when they were not paused.",
            ),
            spec(
                "automations.list",
                "האוטומציות השמורות",
                mapOf("commands" to p(ParamType.BOOLEAN)),
                r(
                    "count" to ValueType.INTEGER,
                    "active" to ValueType.INTEGER,
                    "paused" to ValueType.BOOLEAN,
                    "items" to ValueType.LIST,
                    TEXT to ValueType.TEXT,
                ),
                ToolKind.QUERY,
                since = AUTOMATIONS,
                description = "The saved automations: how many, how many are on, whether all are paused, and each " +
                    "one's name or when it runs (items, up to 5 in text). commands: the user's own commands instead, " +
                    "by the words that run them.",
            ),
            spec(
                "automations.run",
                "הפעלת אוטומציה עכשיו",
                mapOf("name" to p(ParamType.TEXT, true)),
                r("id" to ValueType.TEXT, "name" to ValueType.TEXT, "ran" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
                since = AUTOMATIONS,
                description = "Runs the steps of the saved automation called name now, without its trigger and " +
                    "conditions, as \"הרצה עכשיו\" on its page does. When several are called so, runs none (ran: " +
                    "false) and says which. Fails with \"automations.run: not_found\".",
            ),
            spec(
                "automations.delete",
                "מחיקת אוטומציה או פקודה",
                mapOf("name" to p(ParamType.TEXT, true)),
                r(
                    "id" to ValueType.TEXT,
                    "name" to ValueType.TEXT,
                    "deleted" to ValueType.BOOLEAN,
                    TEXT to ValueType.TEXT,
                ),
                since = "0.6",
                description =
                "Deletes the saved automation or command called name, found as automations.run finds it. " +
                    "When several are called so, deletes none (deleted: false) and says which. Undo brings it back. " +
                    "Fails with \"automations.delete: not_found\".",
            ),
        )

    /**
     * Arriving at a saved place and leaving it (`PlaceTriggers.kt`), from 0.4. The logic is in the JVM, but the app keeps
     * where the places are and watches them, so it is not pure: `ozer` runs it with every place saved. The triggers of
     * an app and of a notification need the names of the installed apps in the same way.
     */
    private val PLACE_TRIGGERS: List<BuiltinSpec>
        get() = listOf(
            spec(
                "trigger.alarm",
                "השעון המעורר מצלצל",
                mapOf("before" to p(ParamType.DURATION)),
                TRIGGER_RETURNS + r("repeats" to ValueType.BOOLEAN),
                ToolKind.TRIGGER,
                since = "0.6",
                description = "The phone's next alarm clock, whichever app set it, or before (a duration) it.",
            ),
            spec(
                "trigger.calendar.event",
                "אירוע ביומן",
                mapOf("edge" to p(ParamType.TEXT), "before" to p(ParamType.DURATION), "words" to p(ParamType.TEXT)),
                TRIGGER_RETURNS + r(
                    "title" to ValueType.TEXT,
                    "start" to ValueType.TIME,
                    "end" to ValueType.TIME,
                    "location" to ValueType.TEXT,
                    "permissions" to ValueType.LIST,
                ),
                ToolKind.TRIGGER,
                permissions = setOf(READ_CALENDAR),
                since = "0.6",
                description = "edge: start (default) or end of an event with a time, or before (a duration) it. " +
                    "words: in its title. The next event's title, start, end and location are there for the steps.",
            ),
            spec(
                "trigger.calendar.change",
                "כשמשתנה משהו ביומן",
                mapOf("state" to p(ParamType.TEXT), "words" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r(
                    "state" to ValueType.TEXT,
                    "words" to ValueType.TEXT,
                    "title" to ValueType.TEXT,
                ),
                ToolKind.TRIGGER,
                permissions = setOf(READ_CALENDAR),
                since = "0.6",
                description = "state: added, changed or removed; without it, any of them. words: in the event's title.",
            ),
            spec(
                "trigger.nfc",
                "כשמצמידים תג NFC",
                mapOf("tag" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("tag" to ValueType.TEXT),
                ToolKind.TRIGGER,
                since = "0.6",
                description = "tag: what the user calls it; the first unknown tag that is tapped gets the name. " +
                    "Without it, any tag. Fails on a phone without NFC.",
            ),
            spec(
                "trigger.app",
                "כשפותחים אפליקציה",
                mapOf("app" to p(ParamType.TEXT, true), "state" to p(ParamType.TEXT)),
                DEVICE_RETURNS + r("app" to ValueType.TEXT, "label" to ValueType.TEXT, "state" to ValueType.TEXT),
                ToolKind.TRIGGER,
                permissions = setOf(PhoneEvents.USAGE_ACCESS),
                since = "0.6",
                description = "app: a name or a package. state: opened (default) or closed. Needs usage access.",
            ),
            spec(
                "trigger.notification",
                "כשמגיעה הודעה או התראה",
                mapOf(
                    "kind" to p(ParamType.TEXT),
                    "from" to p(ParamType.TEXT),
                    "app" to p(ParamType.TEXT),
                    "words" to p(ParamType.TEXT),
                ),
                DEVICE_RETURNS + r(
                    "kind" to ValueType.TEXT,
                    "from" to ValueType.TEXT,
                    "app" to ValueType.TEXT,
                    "words" to ValueType.TEXT,
                    "label" to ValueType.TEXT,
                    "message" to ValueType.TEXT,
                    "chat" to ValueType.TEXT,
                ),
                ToolKind.TRIGGER,
                permissions = setOf(PhoneEvents.NOTIFICATION_ACCESS),
                since = "0.6",
                description = "kind: message, for what somebody wrote. from: a person or a group. app: a name or a " +
                    "package. words: said in it. The event has from, message and label for the steps. Needs " +
                    "notification access.",
            ),
            spec(
                "trigger.place",
                "כשמגיעים למקום",
                mapOf(
                    "place" to p(ParamType.TEXT, true),
                    "state" to p(ParamType.TEXT),
                    "radius" to p(ParamType.INTEGER),
                ),
                DEVICE_RETURNS + r(
                    "place" to ValueType.TEXT,
                    "state" to ValueType.TEXT,
                    "radius" to ValueType.INTEGER,
                    "latitude" to ValueType.NUMBER,
                    "longitude" to ValueType.NUMBER,
                ),
                ToolKind.TRIGGER,
                permissions = setOf(FINE_LOCATION, BACKGROUND_LOCATION),
                since = AUTOMATIONS,
                description = "place: home or work, with a position saved for it. state: arrive (default) or leave. " +
                    "radius: whole meters, 50-10000, 150 by default.",
            ),
            spec(
                "condition.place",
                "כשנמצאים במקום",
                mapOf("place" to p(ParamType.TEXT, true), "radius" to p(ParamType.INTEGER)),
                CONDITION_RETURNS + r("permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                permissions = setOf(FINE_LOCATION, BACKGROUND_LOCATION),
                since = "0.6",
                description = "Whether the phone is at place, home, work or a place the user added, with a position " +
                    "saved for it. radius: as in trigger.place.",
            ),
            spec(
                "condition.event",
                "כשיש אירוע ביומן",
                mapOf("words" to p(ParamType.TEXT)),
                CONDITION_RETURNS + r("title" to ValueType.TEXT, "permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether an event of the calendar goes on now, with words in its title when they are " +
                    "given. Not an all-day event.",
            ),
            spec(
                "condition.alert",
                "כשיש התראה",
                mapOf("app" to p(ParamType.TEXT), "from" to p(ParamType.TEXT), "words" to p(ParamType.TEXT)),
                CONDITION_RETURNS + r("permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether a notification waits on the phone now: of app, of a person or a group from, " +
                    "with words, or any.",
            ),
            spec(
                "condition.app",
                "כשאפליקציה על המסך",
                mapOf("app" to p(ParamType.TEXT, true)),
                CONDITION_RETURNS + r("permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether app, a name or a package, is on the screen now.",
            ),
        )

    /**
     * The prayers of the user's synagogues (`Minyanim.kt`, ADR-0024). When each comes is worked out in the JVM, but the app
     * keeps them, so they are not pure: `ozer` runs them with the synagogues of [Minyanim.SAMPLE].
     */
    private val MINYANIM: List<BuiltinSpec>
        get() = listOf(
            spec(
                "minyanim.next",
                "המניין הקרוב",
                mapOf(
                    "prayer" to p(ParamType.TEXT),
                    "shul" to p(ParamType.TEXT),
                    "after" to p(ParamType.TIME),
                    "until" to p(ParamType.TIME),
                    "date" to p(ParamType.DATE),
                    "before" to p(ParamType.DURATION),
                    "count" to p(ParamType.INTEGER),
                    "last" to p(ParamType.TEXT),
                    "lat" to p(ParamType.NUMBER),
                    "lon" to p(ParamType.NUMBER),
                ),
                MINYAN_RETURNS + r(
                    "count" to ValueType.INTEGER,
                    "place" to ValueType.TEXT,
                    "meters" to ValueType.INTEGER,
                    "shulId" to ValueType.TEXT,
                    "at" to ValueType.DATETIME,
                    "remindAt" to ValueType.DATETIME,
                    "remindText" to ValueType.TEXT,
                    "wakeText" to ValueType.TEXT,
                    "items" to ValueType.LIST,
                    "none" to ValueType.TEXT,
                    TEXT to ValueType.TEXT,
                ),
                ToolKind.QUERY,
                since = "0.6",
                description =
                "The coming prayers of the user's own synagogues, on the first day that has any. prayer: shacharit, " +
                    "mincha or arvit. shul: one of them, by its id or name, or the neighborhood of some. after and " +
                    "until: hours. before: how long before the prayer remindAt is, and remindText says that a " +
                    "reminder was set for it, and wakeText an alarm. last: only the last one of the day. lat and " +
                    "lon: the next one in each that is near there, nearest first. With none, count is 0 and text " +
                    "says why.",
            ),
            spec(
                "minyanim.times",
                "זמני התפילות",
                mapOf("shul" to p(ParamType.TEXT)),
                r("count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
                ToolKind.QUERY,
                since = "0.6",
                description =
                "The times of the prayers as they were saved, a line for each, to read or to share: of the synagogue " +
                    "or the neighborhood shul, or of all. With none, count is 0 and text says why.",
            ),
            spec(
                "minyanim.add",
                "הוספת תפילה בבית כנסת",
                mapOf(
                    "prayer" to p(ParamType.TEXT),
                    "shul" to p(ParamType.TEXT, true),
                    "time" to p(ParamType.TIME),
                    "zman" to p(ParamType.TEXT),
                    "before" to p(ParamType.DURATION),
                    "after" to p(ParamType.DURATION),
                    "days" to p(ParamType.WEEKDAYS),
                    "day" to p(ParamType.TEXT),
                ),
                r(
                    "id" to ValueType.TEXT,
                    "shul" to ValueType.TEXT,
                    "shulId" to ValueType.TEXT,
                    "added" to ValueType.BOOLEAN,
                    TEXT to ValueType.TEXT,
                ),
                undoable = true,
                since = "0.6",
                description = "Saves a prayer of a synagogue, and the synagogue when there is none of that name: at " +
                    "time, or at zman (a zmanim.get id), before or after it. On days or on one day, 1 to 7; without " +
                    "them Sunday to Thursday, or the day of candle_lighting or havdalah. shul alone saves the synagogue.",
            ),
            spec(
                "minyanim.remind",
                "תזכורת לפני כל מניין",
                mapOf(
                    "prayer" to p(ParamType.TEXT),
                    "shul" to p(ParamType.TEXT),
                    "before" to p(ParamType.DURATION),
                    "off" to p(ParamType.BOOLEAN),
                ),
                r("count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
                undoable = true,
                since = "0.6",
                description =
                "A reminder before every saved prayer, each time it comes: of prayer, of shul, or of all. " +
                    "before: a quarter of an hour without one. off stops them.",
            ),
            spec(
                "minyanim.change",
                "שינוי תפילה בבית כנסת",
                mapOf(
                    "prayer" to p(ParamType.TEXT, true),
                    "shul" to p(ParamType.TEXT),
                    "time" to p(ParamType.TIME),
                    "zman" to p(ParamType.TEXT),
                    "before" to p(ParamType.DURATION),
                    "after" to p(ParamType.DURATION),
                    "days" to p(ParamType.WEEKDAYS),
                ),
                r("count" to ValueType.INTEGER, TEXT to ValueType.TEXT),
                undoable = true,
                since = "0.6",
                description = "Moves a saved prayer to another time, zman or days; what is not given stays. With " +
                    "several such prayers, or none, count is 0 and text says so.",
            ),
            spec(
                "minyanim.remove",
                "מחיקת תפילה או בית כנסת",
                mapOf(
                    "prayer" to p(ParamType.TEXT),
                    "shul" to p(ParamType.TEXT),
                    "time" to p(ParamType.TIME),
                ),
                r("count" to ValueType.INTEGER, "removed" to ValueType.BOOLEAN, TEXT to ValueType.TEXT),
                undoable = true,
                since = "0.6",
                description =
                "Deletes a saved prayer, and without prayer the synagogue shul with all of its prayers. " +
                    "time: which of several. With several such prayers, or none, removed is false and text says so.",
            ),
            spec(
                "trigger.minyan",
                "לפני מניין",
                mapOf(
                    "prayer" to p(ParamType.TEXT),
                    "shul" to p(ParamType.TEXT),
                    "before" to p(ParamType.DURATION),
                    "days" to p(ParamType.WEEKDAYS),
                ),
                TRIGGER_RETURNS + MINYAN_RETURNS,
                ToolKind.TRIGGER,
                since = "0.6",
                description =
                "At each coming prayer of the user's own synagogues, or before it: of prayer, of shul, on " +
                    "days, or of all. Fails when none is saved.",
            ),
        )

    private val MINYAN_RETURNS
        get() = r(
            "prayer" to ValueType.TEXT,
            "prayerName" to ValueType.TEXT,
            "shul" to ValueType.TEXT,
            "where" to ValueType.TEXT,
            "time" to ValueType.TIME,
            "date" to ValueType.DATE,
        )

    /**
     * The conditions that read the phone (`DeviceConditions.kt`), from 0.4. Their logic is in the JVM, but the app
     * reads the phone for them, so they are not pure: `ozer` runs them dry, where they say themselves and read nothing.
     */
    private val DEVICE_CONDITIONS: List<BuiltinSpec>
        get() = listOf(
            spec(
                "condition.battery.below",
                "כשהסוללה חלשה",
                mapOf("percent" to p(ParamType.PERCENT)),
                CONDITION_RETURNS + r("level" to ValueType.INTEGER),
                ToolKind.CONDITION,
                since = AUTOMATIONS,
                description = "Whether the battery is at percent or below (1-99, 15 by default). level: the battery " +
                    "level read.",
            ),
            spec(
                "condition.battery.above",
                "כשהסוללה מעל אחוז",
                mapOf("percent" to p(ParamType.PERCENT)),
                CONDITION_RETURNS + r("level" to ValueType.INTEGER),
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether the battery is above percent (default 50).",
            ),
            spec(
                "condition.charging",
                "בזמן טעינה",
                emptyMap(),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                since = AUTOMATIONS,
                description = "Whether the phone is connected to power, charging or full.",
            ),
            spec(
                "condition.headphones",
                "כשאוזניות מחוברות",
                emptyMap(),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                since = AUTOMATIONS,
                description = "Whether headphones or a headset are connected: wired, USB or Bluetooth.",
            ),
            spec(
                "condition.bluetooth",
                "כשמחובר בבלוטות'",
                mapOf("kind" to p(ParamType.TEXT), "device" to p(ParamType.TEXT)),
                CONDITION_RETURNS + r("permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                permissions = setOf(BLUETOOTH_CONNECT),
                since = AUTOMATIONS,
                description = "Whether a Bluetooth device is connected: any, of kind (car, speaker, watch, " +
                    "headphones), or whose name contains device.",
            ),
            spec(
                "condition.wifi",
                "כשמחובר לוויפי",
                mapOf("network" to p(ParamType.TEXT)),
                CONDITION_RETURNS + r("permissions" to ValueType.LIST),
                ToolKind.CONDITION,
                permissions = setOf(FINE_LOCATION, BACKGROUND_LOCATION),
                since = AUTOMATIONS,
                description = "Whether the phone is on Wi-Fi, or on the network named network, which Android tells " +
                    "only with location permission.",
            ),
            spec(
                "condition.internet",
                "כשיש אינטרנט",
                emptyMap(),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether there is internet, over Wi-Fi or mobile data.",
            ),
            spec(
                "condition.ringer",
                "מצב הצלצול",
                mapOf("mode" to p(ParamType.TEXT, true)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                since = AUTOMATIONS,
                description = "Whether the ringer is in mode: silent, vibrate or normal.",
            ),
            spec(
                "condition.phone",
                "מצב הטלפון",
                mapOf("state" to p(ParamType.TEXT, true)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                since = "0.6",
                description = "Whether the phone is in state: locked, unlocked, screen_on, screen_off, call, music, " +
                    "airplane, saver, dnd, wifi_on, wifi_off, bluetooth_on or bluetooth_off.",
            ),
        )
}
