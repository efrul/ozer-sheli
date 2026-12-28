package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.ConditionAlert
import io.github.efrul.ozersheli.builtins.ConditionApp
import io.github.efrul.ozersheli.builtins.ConditionEvent
import io.github.efrul.ozersheli.builtins.ConditionPlace
import io.github.efrul.ozersheli.builtins.DeviceConditions
import io.github.efrul.ozersheli.builtins.DeviceState
import io.github.efrul.ozersheli.builtins.MinyanNext
import io.github.efrul.ozersheli.builtins.Minyanim
import io.github.efrul.ozersheli.builtins.MinyanimTimes
import io.github.efrul.ozersheli.builtins.MonthDays
import io.github.efrul.ozersheli.builtins.PhoneApps
import io.github.efrul.ozersheli.builtins.PhonePlace
import io.github.efrul.ozersheli.builtins.PhoneScreen
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.builtins.SavedPlaces
import io.github.efrul.ozersheli.builtins.TriggerAlarm
import io.github.efrul.ozersheli.builtins.TriggerApp
import io.github.efrul.ozersheli.builtins.TriggerCalendarChange
import io.github.efrul.ozersheli.builtins.TriggerCalendarEvent
import io.github.efrul.ozersheli.builtins.TriggerMinyan
import io.github.efrul.ozersheli.builtins.TriggerNfc
import io.github.efrul.ozersheli.builtins.TriggerNotification
import io.github.efrul.ozersheli.builtins.TriggerPlace
import io.github.efrul.ozersheli.engine.AutomationSink
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.EntityResolver
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.InvocationListener
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.ValueType

/**
 * Stand-ins for the platform in `ozer run`: nothing leaves the process. Platform builtins (notes, contacts, torch…)
 * return sample values, intents are recorded instead of launched, entities resolve to sample fields, and
 * automations are recorded instead of saved.
 */
object DryRun {
    const val SAMPLE_PHONE = "050-123-4567"
    private const val SAMPLE_TEXT = "(הרצה יבשה)"

    /** The engine adds these two itself. */
    private val ENGINE_BUILTINS = setOf("assistant.help", "assistant.undo")

    /**
     * Stubs for every builtin of the catalog that is not pure, but the device conditions, those of a place and those of
     * an app: they run, on a phone that says nothing and with every place saved and every app installed, because a dry
     * run only asks them how they say themselves (`DeviceConditions.kt`, `PlaceTriggers.kt`). The prayers of the
     * synagogues run with [Minyanim.SAMPLE].
     */
    fun platformBuiltins(catalog: Map<String, BuiltinSpec> = PureBuiltins.catalog): List<Builtin> {
        val pure = PureBuiltins.specs.map { it.id }.toSet()
        val real = DeviceConditions.all(DeviceState.NONE) + TriggerPlace(SavedPlaces.ANY) +
            TriggerApp(PhoneApps.ANY) + TriggerNotification(PhoneApps.ANY) +
            TriggerAlarm() + TriggerCalendarEvent() + TriggerCalendarChange() + TriggerNfc() +
            ConditionPlace(SavedPlaces.ANY, PhonePlace.NONE) + ConditionEvent() +
            ConditionAlert(PhoneApps.ANY, PhoneScreen.NONE) + ConditionApp(PhoneApps.ANY, PhoneScreen.NONE) +
            MinyanNext(Minyanim.SAMPLE) + MinyanimTimes(Minyanim.SAMPLE) + TriggerMinyan(Minyanim.SAMPLE)
        val skip = pure + ENGINE_BUILTINS + real.map { it.id }
        return catalog.values.filter { it.id !in skip }.map(::Stub) + real
    }

    /** Ids of the builtins that really run in a dry run. */
    val pureIds: Set<String> = PureBuiltins.specs.map { it.id }.toSet()

    /** Every intent launches. */
    val launcher: IntentLauncher = object : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Launched
    }

    /** Contacts, apps, places and lists resolve to sample fields; places are never saved ones. */
    val entities: EntityResolver = EntityResolver { type, query, _ ->
        when (type) {
            SlotType.CONTACT -> contact(query)
            SlotType.APP -> mapOf("package" to "dry.run.app", "label" to query)
            SlotType.PLACE -> mapOf("saved" to false)
            SlotType.LIST -> mapOf("id" to query, "name" to query)
            else -> null
        }
    }

    /** What a dry run did, in order. */
    class Recorder :
        InvocationListener,
        AutomationSink {
        data class Call(val id: String, val args: Map<String, Any?>, val pure: Boolean)

        data class Launch(val toolId: String, val intent: ResolvedIntent)

        val calls = mutableListOf<Call>()
        val intents = mutableListOf<Launch>()
        val plans = mutableListOf<Plan>()
        val automations = mutableListOf<Plan>()

        override fun onBuiltin(id: String, args: Map<String, Any?>) {
            calls += Call(id, args, id in pureIds)
        }

        override fun onIntent(toolId: String, intent: ResolvedIntent) {
            intents += Launch(toolId, intent)
        }

        override fun onPlan(plan: Plan) {
            plans += plan
        }

        override suspend fun save(plan: Plan): Boolean {
            automations += plan
            return true
        }
    }

    private class Stub(private val spec: BuiltinSpec) : Builtin {
        override val id: String = spec.id
        override val permissions: Set<String> = spec.permissions

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
            BuiltinResult(data = sample(spec, args), undo = if (spec.undoable) ({}) else null)
    }

    private fun sample(spec: BuiltinSpec, args: Map<String, Any?>): Map<String, Any?> = when (spec.id) {
        "contacts.find" -> mapOf("found" to true) + contact(Values.text(args["query"]))

        "contacts.numbers" -> contact(Values.text(args["query"])).let { c ->
            mapOf(
                "count" to 1L,
                "name" to c["name"],
                "text" to "המספר של ${c["name"]}: ${c["phone"]}.",
                "items" to emptyList<Any>(),
            )
        }

        "contacts.address" -> contact(Values.text(args["query"])).let { c ->
            mapOf(
                "count" to 1L,
                "name" to c["name"],
                "address" to "הדקל 5, חולון",
                "text" to "הכתובת של ${c["name"]}: הדקל 5, חולון.",
                "items" to emptyList<Any>(),
            )
        }

        "contacts.mail" -> contact(Values.text(args["query"])).let { c ->
            mapOf(
                "count" to 1L,
                "name" to c["name"],
                "mail" to "name@example.com",
                "ambiguous" to false,
                "text" to "המייל של ${c["name"]}: name@example.com.",
                "items" to emptyList<Any>(),
            )
        }

        "contacts.whatsapp" -> mapOf(
            "uri" to "content://com.android.contacts/data/1",
            "type" to "vnd.android.cursor.item/vnd.com.whatsapp.voip.call",
        )

        "contacts.who" -> Values.text(args["number"]).let {
            mapOf("found" to true, "name" to "רונית לב", "number" to it, "text" to "$it הוא המספר של רונית לב (נייד).")
        }

        "lists.add" -> mapOf("list" to Values.text(args["to"]).ifEmpty { Values.text(args["list"]) })

        "lists.create" -> Values.text(args["name"]).let {
            mapOf("list" to it, "created" to true, "text" to "פתחתי רשימה: $it.", "ask" to "מה להוסיף?")
        }

        "reminders.create" -> mapOf(
            "every" to
                MonthDays.text(
                    Values.text(args["repeat"]).uppercase(),
                    Values.text(args["day"]).toDoubleOrNull()?.toInt() ?: 1,
                ),
        )

        "notes.append" -> mapOf("title" to Values.text(args["note"]))

        "notes.read" -> Values.text(args["note"]).ifEmpty { "רעיונות" }.let {
            mapOf("title" to it, "text" to "טיול לכנרת", "summary" to "$it: טיול לכנרת", "more" to false)
        }

        "alarm.next" -> mapOf(
            "found" to true,
            "time" to "06:30",
            "day" to "מחר",
            "in" to "11 שעות",
            "text" to "השעון המעורר הבא: מחר ב-06:30, בעוד 11 שעות.",
        )

        "battery.status" -> mapOf("percent" to 80L, "charging" to false, "text" to "הסוללה ב-80%.")

        else -> spec.returns.mapValues { (_, value) -> sample(value.type) }
    }

    private fun sample(type: ValueType): Any? = when (type) {
        ValueType.TEXT -> SAMPLE_TEXT
        ValueType.NUMBER, ValueType.INTEGER, ValueType.PERCENT -> 0L
        ValueType.BOOLEAN -> true
        ValueType.ARRAY -> emptyList<Any?>()
        else -> null
    }

    private fun contact(name: String): Map<String, Any?> = mapOf(
        "name" to name,
        "phone" to SAMPLE_PHONE,
        "phoneDigits" to SAMPLE_PHONE.filter(Char::isDigit),
        "intl" to "+972" + SAMPLE_PHONE.filter(Char::isDigit).drop(1),
        "uri" to "content://com.android.contacts/contacts/1",
    )
}
