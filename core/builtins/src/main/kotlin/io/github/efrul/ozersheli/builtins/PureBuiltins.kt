package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.TemplateFilters
import io.github.efrul.ozersheli.engine.ValueFields
import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.EngineVersion
import io.github.efrul.ozersheli.skills.LocalizedText
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.ReturnSpec
import io.github.efrul.ozersheli.skills.SemVer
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
     * The pure builtins of this engine version ([catalog]). [numbers] reads Hebrew number words (core:nlu's
     * `HebrewNumbers::parse`); [HebrewNumberWords] is the fallback. [place] is where zmanim are calculated when a
     * request names no city, where `hebcal.today` starts the Hebrew day at sunset, and where zmanim triggers and the
     * Shabbat condition are worked out.
     */
    fun all(
        numbers: (String) -> Double? = { null },
        place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
    ): List<Builtin> = implemented(numbers, place).filter { it.id in catalog }

    /** Every pure builtin there is code for, also those of a later version than this engine's. */
    internal fun implemented(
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
        HebcalToday(place),
        HebcalConvert(hebrewDates),
        HebcalNext(hebrewDates),
        ZmanimGet(place),
        HebcalOmer(place),
        Gematria(),
        TriggerTimeAt(),
        TriggerZmanim(place),
        ConditionTimeBetween(),
        ConditionWeekday(),
        ConditionIsShabbat(place),
    )

    /** The standard template filters plus `hebdate`. */
    fun filters(base: TemplateFilters = TemplateFilters.STANDARD): TemplateFilters = base.withHebrewDates(hebrewDates)

    /** Value fields with Hebrew dates (`{d.hebrew}`, `{d.hebdate}`). */
    fun fields(zone: ZoneId = ZoneId.systemDefault()): ValueFields = ValueFields(hebrewDates, zone)

    /** [base] with the `hebdate` filter and Hebrew date fields. */
    fun engineOptions(base: EngineOptions = EngineOptions()): EngineOptions =
        base.copy(filters = filters(base.filters), fields = ValueFields(hebrewDates, base.fields.zone))

    /**
     * Every builtin of this engine version, pure and platform, by id: what `run.builtin` and `steps[].call` may name,
     * with params, returns and the permissions a pack must declare. Planned builtins are not in it, and neither is one
     * whose `since` is a later version than [EngineVersion] ([BuiltinCatalog.isReleased]).
     */
    val catalog: Map<String, BuiltinSpec> =
        (BuiltinCatalog.PURE + BuiltinCatalog.PLATFORM).filter { BuiltinCatalog.isReleased(it) }.associateBy { it.id }

    /** Specs of the pure builtins of this engine version. */
    val specs: List<BuiltinSpec> = BuiltinCatalog.PURE.filter { it.id in catalog }
}

/** Builtin specs (docs/skills-system/builtins.md). */
object BuiltinCatalog {
    /**
     * True when [spec] has come by [engine]: its `since` is that version or an earlier one. A builtin of a later
     * version (the automation triggers of 0.4 while VERSION is 0.3.0) has its code and its spec, but stays out of
     * [PureBuiltins.catalog] until the version it comes in is the one in development. Until then no pack can call
     * it, so no app is offered a pack that needs something it does not run yet.
     */
    fun isReleased(spec: BuiltinSpec, engine: SemVer = EngineVersion.semVer.release): Boolean =
        spec.sinceVersion <= engine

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
        pure: Boolean = false,
        description: String = "",
        since: String = BuiltinSpec.FIRST_VERSION,
    ) = BuiltinSpec(
        id = id,
        kind = kind,
        name = LocalizedText(he = he),
        description = description,
        params = params,
        returns = returns,
        permissions = permissions,
        undoable = undoable,
        pure = pure,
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
            mapOf("percent" to p(ParamType.NUMBER, true), "of" to p(ParamType.NUMBER, true)),
            r("value" to ValueType.NUMBER, TEXT to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "convert.unit",
            "המרת יחידות",
            mapOf(
                "value" to p(ParamType.NUMBER, true),
                "from" to p(ParamType.TEXT, true),
                "to" to p(ParamType.TEXT, true),
            ),
            r("value" to ValueType.NUMBER, TEXT to ValueType.TEXT, "unit" to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
            description = "Length, weight, volume (cup 240 ml, tablespoon 15, teaspoon 5), temperature and time.",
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
            "time.now",
            "השעה והתאריך",
            emptyMap(),
            r(
                "time" to ValueType.TIME,
                "date" to ValueType.DATE,
                "datetime" to ValueType.DATETIME,
                "weekday" to ValueType.TEXT,
                TEXT to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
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
            r("hebrew" to ValueType.TEXT, "parsha" to ValueType.TEXT, "holiday" to ValueType.TEXT),
            ToolKind.QUERY,
            pure = true,
        ),
        spec(
            "hebcal.next",
            "החג הבא",
            mapOf("event" to p(ParamType.TEXT, true)),
            r(
                "date" to ValueType.DATE,
                "daysLeft" to ValueType.INTEGER,
                TEXT to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "hebrew" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            pure = true,
            description = "event: shabbat, rosh_chodesh, holiday, or a holiday by id or Hebrew name.",
        ),
        spec(
            "zmanim.get",
            "זמני היום",
            mapOf("which" to p(ParamType.TEXT, true), "date" to p(ParamType.DATE), "city" to p(ParamType.TEXT)),
            r(
                "time" to ValueType.TIME,
                TEXT to ValueType.TEXT,
                "label" to ValueType.TEXT,
                "name" to ValueType.TEXT,
                "date" to ValueType.DATE,
                "city" to ValueType.TEXT,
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

    /** Time triggers and the pure conditions of automations (docs/platform/automation.md §3–4), from 0.4. */
    private val AUTOMATION: List<BuiltinSpec>
        get() = listOf(
            spec(
                "trigger.time.at",
                "בשעה קבועה",
                mapOf("time" to p(ParamType.TIME, true), "days" to p(ParamType.WEEKDAYS), "date" to p(ParamType.DATE)),
                TRIGGER_RETURNS,
                ToolKind.TRIGGER,
                pure = true,
                since = AUTOMATIONS,
                description = "Every day at time, on the weekdays of days (Sunday = 1), or once on date. " +
                    "Answers when it fires next.",
            ),
            spec(
                "trigger.zmanim",
                "בזמן מזמני היום",
                mapOf(
                    "event" to p(ParamType.TEXT, true),
                    "offset" to p(ParamType.DURATION),
                    "days" to p(ParamType.WEEKDAYS),
                    "city" to p(ParamType.TEXT),
                    "opinion" to p(ParamType.TEXT),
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
                description = "event: a zmanim.get id. offset in seconds or ISO-8601, negative is before. " +
                    "Candle lighting on the eve of each Shabbat and holiday, havdalah at its end.",
            ),
            spec(
                "condition.time.between",
                "בין השעות",
                mapOf("from" to p(ParamType.TIME, true), "to" to p(ParamType.TIME, true)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = AUTOMATIONS,
                description = "From from until to; a range that crosses midnight holds at night.",
            ),
            spec(
                "condition.weekday",
                "ביום בשבוע",
                mapOf("days" to p(ParamType.WEEKDAYS, true)),
                CONDITION_RETURNS,
                ToolKind.CONDITION,
                pure = true,
                since = AUTOMATIONS,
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

    private const val ZMANIM_DESCRIPTION =
        "which: a Zman id (candle_lighting, havdalah, sunrise, sunset, tzeit, chatzot; since 0.3 also alot, " +
            "misheyakir, sof_shma, sof_tefila, mincha_gedola, mincha_ketana, plag, tzeit_rt, chatzot_layla, " +
            "fast_start, fast_end). Jerusalem by default."

    private const val READ_CONTACTS = "android.permission.READ_CONTACTS"

    /** Platform builtins of engine 0.1, implemented by the app (`android/app/.../executors`). */
    val PLATFORM: List<BuiltinSpec> = listOf(
        spec(
            "notes.create",
            "פתק חדש",
            mapOf(TEXT to p(ParamType.TEXT, true)),
            r("id" to ValueType.TEXT),
            undoable = true,
        ),
        spec("notes.append", "הוספה לפתק", null, undoable = true),
        spec(
            "notes.search",
            "חיפוש בפתקים",
            mapOf("query" to p(ParamType.TEXT, true)),
            r("items" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec("notes.open", "פתיחת פתק", null),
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
            ),
            r("id" to ValueType.TEXT),
            undoable = true,
        ),
        spec(
            "reminders.list",
            "תזכורות",
            mapOf("range" to p(ParamType.TEXT)),
            r("items" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec("reminders.complete", "סימון תזכורת", null, undoable = true),
        spec("reminders.snooze", "דחיית תזכורת", null, undoable = true),
        spec("reminder.notify", "התראה", null),
        spec(
            "lists.add",
            "הוספה לרשימה",
            mapOf("list" to p(ParamType.LIST), "items" to p(ParamType.TEXT, true)),
            r("added" to ValueType.LIST),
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
            mapOf("list" to p(ParamType.LIST)),
            r("items" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec("lists.create", "רשימה חדשה", null, undoable = true),
        spec("lists.clear_done", "ניקוי רשימה", null, undoable = true),
        spec("history.last", "הפעולה האחרונה", null, kind = ToolKind.QUERY),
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
            emptyMap(),
            r("examples" to ValueType.LIST, "summary" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec("torch.set", "פנס", mapOf("state" to p(ParamType.TEXT)), undoable = true),
        spec("volume.set", "עוצמת קול", mapOf("level" to p(ParamType.PERCENT, true)), undoable = true),
        spec("volume.adjust", "שינוי עוצמה", mapOf("direction" to p(ParamType.TEXT, true)), undoable = true),
        spec(
            "ringer.set",
            "מצב צלצול",
            mapOf("mode" to p(ParamType.TEXT, true)),
            r("mode" to ValueType.TEXT, "text" to ValueType.TEXT),
            undoable = true,
            since = "0.2",
        ),
        spec(
            "dnd.set",
            "נא לא להפריע",
            mapOf("state" to p(ParamType.TEXT)),
            r("state" to ValueType.TEXT, "text" to ValueType.TEXT),
            undoable = true,
            since = "0.2",
        ),
        spec(
            "brightness.set",
            "בהירות",
            mapOf("level" to p(ParamType.PERCENT), "direction" to p(ParamType.TEXT)),
            r("level" to ValueType.INTEGER, "auto" to ValueType.BOOLEAN, "text" to ValueType.TEXT),
            undoable = true,
            since = "0.2",
        ),
        spec(
            "battery.status",
            "סוללה",
            emptyMap(),
            r("percent" to ValueType.INTEGER, "charging" to ValueType.BOOLEAN),
            ToolKind.QUERY,
        ),
        spec("storage.status", "אחסון", emptyMap(), kind = ToolKind.QUERY),
        spec("settings.open", "הגדרות", mapOf("panel" to p(ParamType.TEXT, true))),
        spec("media.control", "שליטה במדיה", mapOf("command" to p(ParamType.TEXT, true))),
        spec("apps.open", "פתיחת אפליקציה", mapOf("app" to p(ParamType.APP, true)), r("package" to ValueType.TEXT)),
        spec(
            "apps.find",
            "חיפוש אפליקציה",
            mapOf("query" to p(ParamType.TEXT, true)),
            r("found" to ValueType.BOOLEAN, "package" to ValueType.TEXT, "label" to ValueType.TEXT),
            ToolKind.QUERY,
        ),
        spec(
            "contacts.find",
            "חיפוש איש קשר",
            mapOf(
                "query" to p(ParamType.TEXT, true),
                "limit" to p(ParamType.INTEGER),
                "require" to p(ParamType.BOOLEAN),
            ),
            r(
                "found" to ValueType.BOOLEAN,
                "name" to ValueType.TEXT,
                "phone" to ValueType.TEXT,
                "phoneDigits" to ValueType.TEXT,
                "intl" to ValueType.TEXT,
            ),
            ToolKind.QUERY,
            permissions = setOf(READ_CONTACTS),
        ),
        spec("phone.dial", "חיוג", mapOf("number" to p(ParamType.PHONE, true))),
    )
}
