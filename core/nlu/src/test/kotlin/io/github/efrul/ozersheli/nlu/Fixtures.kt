package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import java.time.LocalDateTime

/** Shared test data: the real global lexicon (nlu-data/he) and ~20 fixture tools modeled on the official packs. */
object Fixtures {
    /** Wednesday 2026-12-16, 14:00 (Asia/Jerusalem). */
    val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 16, 14, 0)

    val context: RecognitionContext = RecognitionContext(now = NOW)

    /** The global lexicon, loaded from the repository (tests run in core/nlu). */
    val global: Lexicon by lazy { LexiconYaml.loadDir("../../nlu-data/he") }

    /** A pack lexicon, as core.device would have it: rules and lists used only by its own tools. */
    val devicePack: Lexicon = LexiconYaml.parse(
        """
        lexicon:
          he:
            rules:
              torch_word: "(פנס|הפנס|פלאש)"
              volume_word: "(ווליום|עוצמה|עוצמת השמע|קול)"
              battery_word: "(סוללה|בטריה|הסוללה|הבטריה)"
        lists:
          settings:
            - { id: wifi, he: [וויפי, ווי פיי, אינטרנט אלחוטי] }
            - { id: bluetooth, he: [בלוטות׳, בלוטוס] }
            - { id: battery_saver, he: [חיסכון, חיסכון בסוללה, מצב חיסכון] }
          places:
            - { id: home, he: [הביתה, הבית] }
            - { id: work, he: [לעבודה, העבודה, עבודה] }
        """.trimIndent(),
    )

    /** A pack lexicon, as core.automation and core.automation.device would have it: what their triggers read. */
    private val automationPack: Lexicon = LexiconYaml.parse(
        """
        lists:
          zman:
            - { id: candle_lighting, he: [הדלקת נרות, כניסת שבת, נכנסת שבת, שבת נכנסת] }
            - { id: havdalah, he: [צאת שבת, יוצאת שבת, שבת יוצאת, מוצאי שבת] }
            - { id: sunset, he: [שקיעה, השמש שוקעת] }
          zman_lead:
            - { id: "1800", he: [לפני] }
          link_state:
            - { id: connected, he: [מחבר, מחברת, מחברים, מתחבר] }
            - { id: disconnected, he: [מנתק, מנתקת, מנתקים, מתנתק] }
          bt_kind:
            - { id: speaker, he: [רמקול, רמקולים] }
        """.trimIndent(),
    )

    private val listsPack: Lexicon = Lexicon(rules = mapOf("list_word" to "(רשימת|רשימה של|הרשימה של)"))

    private fun spec(
        type: SlotType,
        required: Boolean = true,
        list: String? = null,
        prefer: TimePreference = TimePreference.FUTURE,
    ) = SlotSpec(type, required, list, prefer)

    val intents: List<IntentSpec> = listOf(
        IntentSpec(
            "reminders.create",
            sentences = listOf(
                "~remind [<me>] {when} [ש]{text}",
                "~remind [<me>] [ש]{text} {when}",
                "~remind [<me>] [ש]{text}",
                "~set [לי] תזכורת {when} [על|ש]{text}",
            ),
            slots = mapOf("when" to spec(SlotType.DATETIME), "text" to spec(SlotType.TEXT)),
        ),
        IntentSpec(
            "alarm.set",
            sentences = listOf(
                "~wake [אותי|אותנו] [מחר] [ב]{time}",
                "~set [לי] (שעון מעורר|שעון|השכמה) [ל|ב]{time}",
            ),
            slots = mapOf("time" to spec(SlotType.TIME, prefer = TimePreference.MORNING)),
        ),
        IntentSpec(
            "timer.set",
            sentences = listOf("~set [לי] טיימר [ל|של]{duration}", "טיימר [ל|של]{duration}", "~count [לי] {duration}"),
            slots = mapOf("duration" to spec(SlotType.DURATION)),
        ),
        IntentSpec(
            "torch.set",
            sentences = listOf("{state} [את] <torch_word>", "<torch_word> {state}"),
            slots = mapOf("state" to spec(SlotType.BOOLEAN)),
            lexicon = devicePack,
        ),
        IntentSpec(
            "notes.create",
            sentences = listOf(
                "~write [לי] [פתק|הערה] [ש]{text}",
                "~remember [ש]{text}",
                "(פתק|הערה) [חדש|חדשה] [ש]{text}",
            ),
            slots = mapOf("text" to spec(SlotType.TEXT)),
        ),
        IntentSpec(
            "lists.add",
            sentences = listOf(
                "~add [את] {item} ל <list_word> {list}",
                "~add [את] {item} ל{list}",
                "~put [את] {item} ב <list_word> {list}",
                "{item} ל <list_word> {list}",
            ),
            slots = mapOf("item" to spec(SlotType.TEXT), "list" to spec(SlotType.LIST, required = false)),
            lexicon = listsPack,
        ),
        IntentSpec(
            "lists.show",
            kind = IntentKind.QUERY,
            sentences = listOf(
                "~show [לי] [את] <list_word> {list}",
                "מה (יש|כתוב) ב <list_word> {list}",
                "מה (יש|כתוב) ב{list}",
            ),
            slots = mapOf("list" to spec(SlotType.LIST, required = false)),
            lexicon = listsPack,
        ),
        IntentSpec(
            "navigate.to",
            sentences = listOf(
                "~navigate [אותי|אותנו] ל{destination}",
                "איך (מגיעים|להגיע|אני מגיע|אני מגיעה) ל{destination}",
            ),
            slots = mapOf("destination" to spec(SlotType.PLACE)),
        ),
        IntentSpec(
            "phone.call",
            sentences = listOf("~call ל{contact}", "~call אל {contact}"),
            slots = mapOf("contact" to spec(SlotType.CONTACT)),
        ),
        IntentSpec(
            "apps.open",
            sentences = listOf("~open [את] [האפליקציה] {app}"),
            slots = mapOf("app" to spec(SlotType.APP)),
        ),
        IntentSpec(
            "calc.evaluate",
            kind = IntentKind.QUERY,
            sentences = listOf("כמה (זה|יוצא) {expression}", "~calculate [לי] [את] {expression}"),
            slots = mapOf("expression" to spec(SlotType.TEXT)),
        ),
        IntentSpec(
            "calc.percent",
            kind = IntentKind.QUERY,
            sentences = listOf("[כמה] [זה|יוצא] {percent} (אחוז|אחוזים|%) (מ|מתוך ){of}"),
            slots = mapOf("percent" to spec(SlotType.NUMBER), "of" to spec(SlotType.NUMBER)),
        ),
        IntentSpec(
            "hebcal.today",
            kind = IntentKind.QUERY,
            sentences = listOf("(מה|איזה) תאריך (עברי|בעברית) [היום]", "(מה|איזה) תאריך [יש] היום [בלוח העברי]"),
        ),
        IntentSpec(
            "battery.status",
            kind = IntentKind.QUERY,
            sentences = listOf("כמה <battery_word> (יש|נשאר|נשארה) [לי]", "(מה|כמה) [מצב] <battery_word>"),
            lexicon = devicePack,
        ),
        IntentSpec(
            "volume.set",
            sentences = listOf("~set [את] <volume_word> (ל|על){level} [אחוז]", "<volume_word> (ל|על){level} [אחוז]"),
            slots = mapOf("level" to spec(SlotType.NUMBER)),
            lexicon = devicePack,
        ),
        IntentSpec(
            "settings.open",
            sentences = listOf(
                "~open [את] הגדרות [של] {setting}",
                "~turn_on [את] {setting}",
                "~turn_off [את] {setting}",
            ),
            slots = mapOf("setting" to spec(SlotType.ENUM, list = "settings")),
            lexicon = devicePack,
        ),
        IntentSpec(
            "web.search",
            sentences = listOf(
                "~search [לי] (בגוגל|ברשת|באינטרנט) [על|את] {query}",
                "~search [לי] [את] {query} (בגוגל|ברשת|באינטרנט)",
            ),
            slots = mapOf("query" to spec(SlotType.TEXT)),
        ),
        IntentSpec(
            "trigger.location.arrive",
            kind = IntentKind.TRIGGER,
            sentences = listOf("(אני|אנחנו) (מגיע|מגיעה|מגיעים) {place}", "(אני|אנחנו) (מגיע|מגיעה|מגיעים) ל{place}"),
            slots = mapOf("place" to spec(SlotType.ENUM, list = "places")),
            lexicon = devicePack,
        ),
        IntentSpec(
            "reminders.repeat",
            sentences = listOf(
                "~remind [<me>] {days} {at} [ש]{text}",
                "~remind [<me>] [ש]{text} {days} {at}",
                "{days} {at} ~remind [<me>] [ש]{text}",
            ),
            slots = mapOf(
                "days" to spec(SlotType.WEEKDAYS),
                "at" to spec(SlotType.TIME, prefer = TimePreference.DAYTIME),
                "text" to spec(SlotType.TEXT),
            ),
        ),
        IntentSpec(
            "trigger.time.at",
            kind = IntentKind.TRIGGER,
            sentences = listOf("[תהיה|יהיה] [השעה] {time}", "{days} {time}", "{time} {days}"),
            slots = mapOf(
                "time" to spec(SlotType.TIME, prefer = TimePreference.DAYTIME),
                "days" to spec(SlotType.WEEKDAYS, required = false),
            ),
        ),
        IntentSpec(
            "trigger.zmanim",
            kind = IntentKind.TRIGGER,
            sentences = listOf(
                "[{days}] {before} לפני {event}",
                "[{days}] {after} (אחרי|לאחר) {event}",
                "[{days}] {lead} {event}",
                "[(כל|בכל)] [(ב|עם)] {event}",
            ),
            slots = mapOf(
                "event" to spec(SlotType.ENUM, list = "zman"),
                "before" to spec(SlotType.DURATION, required = false),
                "after" to spec(SlotType.DURATION, required = false),
                "lead" to spec(SlotType.ENUM, required = false, list = "zman_lead"),
                "days" to spec(SlotType.WEEKDAYS, required = false),
            ),
            lexicon = automationPack,
        ),
        IntentSpec(
            "trigger.headphones",
            kind = IntentKind.TRIGGER,
            sentences = listOf("[(אני|אנחנו)] {state} [את] אוזניות"),
            slots = mapOf("state" to spec(SlotType.ENUM, required = false, list = "link_state")),
            lexicon = automationPack,
        ),
        IntentSpec(
            "trigger.charging",
            kind = IntentKind.TRIGGER,
            sentences = listOf(
                "(הטלפון|טלפון) (בטעינה|נטען)",
                "[(אני|אנחנו)] {state} [את] (הטלפון|טלפון) (ל|ב) טעינה",
            ),
            slots = mapOf("state" to spec(SlotType.ENUM, required = false, list = "link_state")),
            lexicon = automationPack,
        ),
        IntentSpec(
            "condition.charging",
            kind = IntentKind.CONDITION,
            sentences = listOf("(הטלפון|טלפון) (בטעינה|נטען)"),
        ),
        IntentSpec(
            "condition.battery.below",
            kind = IntentKind.CONDITION,
            sentences = listOf(
                "<battery_word> [יורדת|ירדה] (מתחת ל|פחות מ){level} [אחוז|אחוזים]",
                // No level: the builtin's own.
                "<battery_word> (חלשה|נמוכה)",
            ),
            slots = mapOf("level" to spec(SlotType.NUMBER, required = false)),
            lexicon = devicePack,
        ),
        IntentSpec(
            "condition.time.between",
            kind = IntentKind.CONDITION,
            sentences = listOf("[השעה] בין {from} (ל|עד ){to}"),
            slots = mapOf("from" to spec(SlotType.TIME), "to" to spec(SlotType.TIME)),
        ),
        IntentSpec(
            "condition.wifi",
            kind = IntentKind.CONDITION,
            sentences = listOf("[(יש|עם)] (וויפי|ויפי|רשת)"),
        ),
        IntentSpec(
            "condition.is_shabbat",
            kind = IntentKind.CONDITION,
            sentences = listOf("[(זה|עכשיו|היום|כבר)] [יום] (שבת|חג|שבת או חג|יום טוב)"),
        ),
        IntentSpec(
            "condition.weekday",
            kind = IntentKind.CONDITION,
            sentences = listOf("[(היום|זה|עכשיו)] {days}"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS, required = false)),
        ),
    )

    val recognizer: RuleRecognizer by lazy { RuleRecognizer(intents, global) }

    /** Tools asked for with an hour, a number or a device that is no trigger: "מזג האוויר בשבע", "כביש 6", "הרמקולים". */
    private val questions: List<IntentSpec> = listOf(
        IntentSpec(
            "weather.show",
            kind = IntentKind.QUERY,
            sentences = listOf("[מה] [יהיה] מזג האוויר [{date}]", "~tell [לי] [את|מה] מזג האוויר [{date}]"),
            slots = mapOf("date" to spec(SlotType.DATE, required = false)),
        ),
        IntentSpec(
            // It opens the map, and is asked for all the same.
            "traffic.show",
            sentences = listOf("(מה|איך) (המצב|התנועה) בכביש", "[יש] פקקים [בכביש]"),
        ),
        IntentSpec(
            "volume.mute",
            sentences = listOf("~mute [את] (הטלפון|הצליל)", "~mute"),
        ),
        IntentSpec(
            "trigger.bluetooth",
            kind = IntentKind.TRIGGER,
            sentences = listOf("{state} את {kind}", "[(הטלפון|טלפון)] {state} (ל|מ){kind}"),
            slots = mapOf(
                "state" to spec(SlotType.ENUM, required = false, list = "link_state"),
                "kind" to spec(SlotType.ENUM, required = false, list = "bt_kind"),
            ),
            lexicon = automationPack,
        ),
    )

    /** [recognizer], with [questions] too. */
    val asking: RuleRecognizer by lazy { RuleRecognizer(intents + questions, global) }

    /** The trigger of a command, whose words are kept as they are said: "כשאני אומר לילה טוב". */
    private val said = IntentSpec(
        "trigger.said",
        kind = IntentKind.TRIGGER,
        sentences = listOf("[(אני|אנחנו)] (אומר|אומרת|אומרים|אגיד) [(לך|לכם)] {phrase}"),
        slots = mapOf("phrase" to SlotSpec(SlotType.TEXT, asSaid = true)),
    )

    /** [asking], with the trigger of commands. */
    val commands: RuleRecognizer by lazy { RuleRecognizer(intents + questions + said, global) }

    /** The triggers of every few hours and days, and a request that starts with when it is: "בערב יש לי פגישה". */
    private val counted: List<IntentSpec> = listOf(
        IntentSpec(
            "trigger.every",
            kind = IntentKind.TRIGGER,
            sentences = listOf("כל (שעה|חצי שעה|שעתיים) [{days}]"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS, required = false)),
        ),
        IntentSpec(
            "trigger.every.days",
            kind = IntentKind.TRIGGER,
            sentences = listOf("כל (יומיים|שבועיים) [{start}] [{time}]"),
            slots = mapOf(
                "start" to spec(SlotType.DATE, required = false),
                "time" to spec(SlotType.TIME, required = false, prefer = TimePreference.DAYTIME),
            ),
        ),
        IntentSpec("calendar.add", sentences = listOf("(בערב|ביום ראשון) [יש] [לי] פגישה")),
    )

    /** [recognizer], with the triggers of every few hours and days, and a reminder that may say when first. */
    val counting: RuleRecognizer by lazy {
        val whenFirst = intents.map {
            if (it.toolId == "reminders.create") {
                it.copy(sentences = it.sentences + "{when} ~remind [<me>] [ש]{text}")
            } else {
                it
            }
        }
        RuleRecognizer(whenFirst + counted, global)
    }
}
