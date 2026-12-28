package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.Pack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.SkillRegistry
import java.time.LocalDateTime

/** Shared test data: a pack with every kind of tool, fake builtins, a recording launcher and a table recognizer. */
object EngineFixtures {
    val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 16, 14, 0)

    val PACK_YAML =
        """
        format: ozer-pack/1
        id: test.assist
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "בדיקה" }
        category: tools
        permissions: [android.permission.READ_CONTACTS]
        lists:
          power:
            - { id: "on", he: [תדליק, הדלק] }
            - { id: "off", he: [תכבה, כבה] }
          moment:
            - { id: "connected", he: [כשמתחילים לטעון, בהתחלה] }
            - { id: "full", he: [כשהסוללה מלאה, לנתק] }
        tools:
          - id: notes.create
            name: { he: "פתק חדש" }
            params:
              text: { type: text, required: true, ask: { he: "מה לרשום?" } }
            run: { builtin: notes.create, args: { text: "{text}" } }
            confirm: never
            say:
              he: "רשמתי: {text}"
              he.variants: ["שמרתי פתק: {text}"]
              he.fail: "לא הצלחתי לשמור את הפתק."
          - id: reminders.create
            name: { he: "תזכורת חדשה" }
            params:
              text: { type: text, required: true, ask: { he: "על מה להזכיר?" } }
              when: { type: datetime, required: true, ask: { he: "מתי להזכיר?" }, suggest: ["בעוד שעה", "מחר בבוקר"] }
            run: { builtin: reminders.create, args: { text: "{text}", when: "{when}" } }
            confirm: never
            say: { he: "כיוונתי תזכורת ל{when|date} ב-{when|hm}: {text}" }
            followups:
              - label: { he: "להזכיר גם בערב" }
                request: { he: "תזכיר לי {when|day} בערב {text}" }
                if: "when.hour < 17"
              - label: { he: "בלי שעה" }
                request: { he: "תזכיר לי {text}" }
              - label: { he: "עוד תזכורת" }
                request: { he: "תזכיר לי" }
                prefill: true
          - id: torch.set
            name: { he: "פנס" }
            params:
              state: { type: enum, list: power, default: "on" }
            run: { builtin: torch.set }
            confirm: never
            say: { he: "הפנס {state}." }
          - id: alarm.set
            name: { he: "שעון מעורר" }
            params:
              time: { type: time, required: true }
              label: { type: text, default: "" }
            run:
              intent:
                action: android.intent.action.SET_ALARM
                extras:
                  android.intent.extra.alarm.HOUR: { int: "{time.hour}" }
                  android.intent.extra.alarm.MINUTES: { int: "{time.minute}" }
                  android.intent.extra.alarm.MESSAGE: "{label}"
                  android.intent.extra.alarm.SKIP_UI: { bool: "true" }
                flags: [NEW_TASK]
            confirm: never
            say: { he: "כיוונתי שעון מעורר ל-{time}" }
          - id: navigate.to
            name: { he: "ניווט" }
            params:
              destination: { type: place, required: true }
            requires: { anyApp: [com.waze, com.google.android.apps.maps] }
            run:
              intent:
                action: android.intent.action.VIEW
                data: "https://waze.com/ul?q={destination.query|url}&navigate=yes"
                package: com.waze
            fallback: [navigate.maps, navigate.geo]
            confirm: never
            say: { he: "מתחילים ניווט ל{destination}.", he.fail: "לא מצאתי אפליקציית ניווט." }
          - id: navigate.maps
            name: { he: "ניווט במפות" }
            params:
              destination: { type: place, required: true }
            requires: { apps: [com.google.android.apps.maps] }
            run:
              intent:
                action: android.intent.action.VIEW
                data: "google.navigation:q={destination.query|url}"
                package: com.google.android.apps.maps
            fallback: [navigate.geo]
            confirm: never
            say: { he: "מתחילים ניווט ל{destination} ב-Google Maps." }
          - id: navigate.geo
            name: { he: "פתיחה במפות" }
            params:
              destination: { type: place, required: true }
            run:
              intent:
                action: android.intent.action.VIEW
                data: "geo:0,0?q={destination|url}"
            confirm: never
            say: { he: "פתחתי את {destination} במפות." }
          - id: transit.route
            name: { he: "מסלול בתחבורה ציבורית" }
            params:
              destination: { type: place, required: true }
            run:
              steps:
                - call: transit.coordinates
                  args: { lat: "{destination.lat}", lon: "{destination.lon}", name: "{destination}" }
                  if: "destination.saved"
                - call: navigate.geo
                  args: { destination: "{destination}" }
                  if: "!destination.saved"
            confirm: never
            say: { he: "פתחתי מסלול ל{destination}.", he.fail: "לא מצאתי מסלול." }
          - id: transit.coordinates
            name: { he: "מסלול לפי קואורדינטות" }
            params:
              lat: { type: number, required: true }
              lon: { type: number, required: true }
              name: { type: text, default: "" }
            run:
              intent:
                action: android.intent.action.VIEW
                data: "moovit://directions?dest_lat={lat}&dest_lon={lon}&dest_name={name|url}&auto_run=true"
                package: com.tranzmate
          - id: phone.call
            name: { he: "התקשרות" }
            params:
              contact: { type: contact, required: true, ask: { he: "למי להתקשר?" } }
            run:
              steps:
                - call: contacts.find
                  args: { query: "{contact.query}" }
                  as: c
                - call: phone.dial
                  args: { number: "{c.phone}" }
                  if: "c.found"
            confirm: never
            say: { he: "פתחתי חיוג ל{contact} ({c.name}).", he.fail: "לא מצאתי את {contact} באנשי הקשר." }
          - id: whatsapp.send
            name: { he: "וואטסאפ" }
            params:
              contact: { type: contact, required: true }
              text: { type: text, required: true }
            run:
              steps:
                - call: contacts.find
                  args: { query: "{contact.query}" }
                  as: c
                - call: whatsapp.open_chat
                  args: { phone: "{c.intl}", text: "{text}" }
                  if: "c.found"
            confirm: never
            say: { he: "פתחתי וואטסאפ ל{contact}: {text}" }
          - id: whatsapp.open_chat
            name: { he: "צ'אט" }
            params:
              phone: { type: phone, required: true }
              text: { type: text, default: "" }
            run:
              intent:
                action: android.intent.action.VIEW
                data: "https://wa.me/{phone|digits}?text={text|url}"
                package: com.whatsapp
          - id: sms.send
            name: { he: "שליחת SMS" }
            params:
              number: { type: phone, required: true }
              text: { type: text, required: true }
            run: { builtin: sms.send }
            confirm: always
            say: { he: "שלחתי." }
          - id: lists.add
            name: { he: "הוספה לרשימה" }
            params:
              item: { type: text, required: true }
              list: { type: list, default: "קניות" }
            run: { builtin: lists.add, args: { list: "{list}", items: "{item}" } }
            confirm: never
            say: { he: "הוספתי לרשימת {list}: {item}" }
          - id: assistant.undo
            name: { he: "ביטול" }
            run: { builtin: assistant.undo }
            confirm: never
            say: { he: "ביטלתי.", he.fail: "אין פעולה שאפשר לבטל." }
          - id: assistant.morning
            kind: query
            name: { he: "בוקר טוב" }
            run:
              steps:
                - call: battery.status
                  as: b
            say: { he: "בוקר טוב! הסוללה ב-{b.percent}%." }
          - id: assistant.repeat
            kind: query
            name: { he: "חזרה על התשובה" }
            run: { builtin: assistant.repeat }
            say: { he: "{result.text}", he.fail: "עוד לא אמרתי כלום שאפשר לחזור עליו." }
          - id: trigger.location.arrive
            kind: trigger
            name: { he: "הגעה למקום" }
            params:
              place: { type: place, required: true }
            run: { builtin: trigger.location.arrive }
            say: { he: "{result.text}", he.fail: "צריך לשמור קודם איפה המקום." }
          - id: trigger.charged
            kind: trigger
            name: { he: "כשהטלפון נטען" }
            params:
              state: { type: enum, list: moment, required: true, ask: { he: "כשמתחילים לטעון, או כשהסוללה מלאה?" } }
            run: { builtin: trigger.charged, args: { state: "{state}" } }
            say: { he: "{result.text}" }
          - id: trigger.bluetooth
            kind: trigger
            name: { he: "חיבור בלוטות'" }
            params:
              kind: { type: text }
            run: { builtin: trigger.bluetooth }
          - id: condition.battery.below
            kind: condition
            name: { he: "סוללה נמוכה" }
            params:
              percent: { type: percent, required: true }
            run: { builtin: condition.battery.below }
          - id: trigger.time.at
            kind: trigger
            name: { he: "שעה ביום" }
            params:
              time: { type: time, required: true }
              days: { type: weekdays }
            run: { builtin: trigger.time.at }
          - id: condition.weekday
            kind: condition
            name: { he: "יום בשבוע" }
            params:
              days: { type: weekdays, required: true }
            run: { builtin: condition.weekday }
          - id: trigger.said
            kind: trigger
            name: { he: "כשאומרים" }
            params:
              phrase: { type: text, required: true }
            run: { builtin: trigger.said }
          - id: action.create
            name: { he: "פקודה חדשה" }
            params:
              phrase: { type: text, required: true, ask: { he: "מה תאמרו, ומה אעשה אז?" } }
            run: { builtin: test.new_command, args: { text: "{phrase}" } }
            confirm: never
            say: { he: "פתחתי פקודה חדשה: {phrase}" }
          - id: reminders.cancel
            name: { he: "ביטול תזכורת" }
            params:
              text: { type: text }
            run: { builtin: reminders.complete, args: { text: "{text}", note: "ביטול {text}" } }
            confirm: never
        """.trimIndent()

    val pack: Pack by lazy {
        val parsed = PackLoader.parsePack(PACK_YAML)
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        parsed.pack!!
    }

    /** Builtin specs for builtins that no pack tool wraps (they are called from steps). */
    val specs: Map<String, BuiltinSpec> = listOf(
        BuiltinSpec("contacts.find", params = mapOf("query" to ParamSpec(ParamType.TEXT, required = true))),
        BuiltinSpec("phone.dial", params = mapOf("number" to ParamSpec(ParamType.PHONE, required = true))),
        BuiltinSpec("battery.status", params = emptyMap()),
        BuiltinSpec("test.new_command", params = mapOf("text" to ParamSpec(ParamType.TEXT, required = true))),
    ).associateBy { it.id }

    fun registry(lexicon: Lexicon = Lexicon()): SkillRegistry =
        SkillRegistry.build(listOf(InstalledPack(pack)), globalLexicon = lexicon, builtins = specs)

    fun interpretation(toolId: String, vararg params: Pair<String, SlotValue>, score: Double = 0.95) =
        Interpretation(toolId, params.toMap(), score)
}

/** A builtin that records its calls and answers with [answer]. */
class FakeBuiltin(
    override val id: String,
    private val answer: (Map<String, Any?>) -> BuiltinResult = { BuiltinResult() },
) : Builtin {
    val calls = mutableListOf<Map<String, Any?>>()

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        calls += args
        return answer(args)
    }
}

/** Contacts: "אמא" is found, anyone else is not. */
fun contactsFinder(): FakeBuiltin = FakeBuiltin("contacts.find") { args ->
    if (args["query"] == "אמא") {
        BuiltinResult(data = mapOf("found" to true, "name" to "אמא", "phone" to "050-123-4567"))
    } else {
        BuiltinResult(data = mapOf("found" to false))
    }
}

/** Records launched intents; packages in [missing] have no handler. */
class RecordingLauncher(private val missing: Set<String> = emptySet()) : IntentLauncher {
    val launched = mutableListOf<ResolvedIntent>()

    override suspend fun launch(intent: ResolvedIntent): LaunchResult {
        if (intent.packageName in missing) return LaunchResult.NoHandler
        launched += intent
        return LaunchResult.Launched
    }
}

/** Installed apps for `requires`. */
class Apps(private val installed: Set<String>) : CapabilityChecker {
    override fun isInstalled(packageName: String): Boolean = packageName in installed

    override fun hasPermission(permission: String): Boolean = true

    override val sdkInt: Int = 36
}

/**
 * A recognizer that answers from tables: exact text → interpretations, and compound readings. Like the real one, it
 * leaves out interpretations whose kind ([kinds], `action` when absent) the context does not ask for. [guessed] are the
 * readings of a text as tools that no sentence reads it as.
 */
class TableRecognizer(
    private val single: Map<String, List<Interpretation>> = emptyMap(),
    private val compound: Map<String, CompoundInterpretation> = emptyMap(),
    private val kinds: Map<String, IntentKind> = emptyMap(),
    private val guessed: Map<String, List<Interpretation>> = emptyMap(),
) : Recognizer {
    val contexts = mutableListOf<RecognitionContext>()

    override fun recognize(text: String, context: RecognitionContext): List<Interpretation> {
        contexts += context
        val wanted = context.kinds ?: return single[text].orEmpty()
        return single[text].orEmpty().filter { (kinds[it.toolId] ?: IntentKind.ACTION) in wanted }
    }

    override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? = compound[text]

    override fun readAs(
        toolId: String,
        text: String,
        context: RecognitionContext,
        guesser: ToolGuesser?,
    ): Interpretation? = guessed[text]?.firstOrNull { it.toolId == toolId }
}
