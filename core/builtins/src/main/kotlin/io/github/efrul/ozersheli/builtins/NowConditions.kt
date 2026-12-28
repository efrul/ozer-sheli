package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/*
 * Conditions of what is there right now beside the triggers of the same things (`CalendarTriggers.kt`,
 * `PhoneTriggers.kt`; docs/platform/automation.md §4): an event of the calendar, a notification, an app on the screen.
 * They answer as the device conditions do (`DeviceConditions.kt`), and in a dry run read nothing.
 */

/** A notification that is on the phone, for [ConditionAlert]: its app's package, who or what it is of, and its text. */
data class AlertNow(val packageName: String, val title: String?, val text: String?)

/** What the phone shows now. The app reads it from Android; tests give it. */
interface PhoneScreen {
    /** The notifications that wait on the phone, without those of the assistant and those that only say an app runs. */
    suspend fun alerts(): Read<List<AlertNow>>

    /** The package of the app on the screen, the one under the assistant when it is over one; null when it is off. */
    suspend fun app(): Read<String?>

    companion object {
        /** A phone that shows nothing: for `ozer`, where the conditions only run dry. */
        val NONE: PhoneScreen = object : PhoneScreen {
            override suspend fun alerts() = Read.Unknown("no phone")

            override suspend fun app() = Read.Unknown("no phone")
        }
    }
}

/**
 * `condition.event { words }`: whether an event of the calendar is going on now, one whose title has `words` when they
 * are given. An event without an end is taken as an hour long, and an all-day event is not among these, as in
 * [TriggerCalendarEvent]. Answers `value`, `text` ("כשיש עכשיו אירוע ביומן"), `permissions` when the phone's calendar
 * still needs one, and `title` of the event.
 */
class ConditionEvent(private val calendar: CalendarTimes = CalendarTimes.EMPTY) : Builtin {
    override val id: String = "condition.event"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val words = Args.text(args, "words")
        val text = "כשיש עכשיו אירוע ביומן" + NowArgs.withWords(words)
        val needed = calendar.permissions()
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = needed)
        val today = context.now.toLocalDate()
        // One that began last night may still go on.
        val now = listOf(today.minusDays(1), today).flatMap { calendar.on(it) }.firstOrNull {
            !it.start.isAfter(context.now) &&
                (it.end ?: it.start.plusHours(1)).isAfter(context.now) &&
                (words == null || People.fold(words) in People.fold(it.title))
        }
        // Without the phone's calendar, that there is none is not known.
        if (now == null && needed.isNotEmpty()) return@guarded BuiltinResult.fail("permission ${needed.first()}")
        DeviceConditions.answer(now != null, text, mapOf("title" to now?.title), needed)
    }
}

/**
 * `condition.alert { app, from, words }`: whether a notification waits on the phone now: of `app` (its name or its
 * package; `app not found` without one in [apps]), of a person or a group `from`, with `words` in it, or any at all.
 * Answers `value`, `text` ("כשיש התראה מוואטסאפ") and `permissions` (notification access).
 */
class ConditionAlert(private val apps: PhoneApps, private val screen: PhoneScreen) : Builtin {
    override val id: String = "condition.alert"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val app = Args.text(args, "app")?.let { apps.find(it) ?: throw ArgumentException("app not found") }
        val from = Args.text(args, "from")
        val words = Args.text(args, "words")
        val text = buildString {
            append(if (from == null) "כשיש התראה" else "כשיש הודעה ${PhoneArgs.prefixed("מ", from)}")
            if (app != null) append(" ${PhoneArgs.prefixed(if (from == null) "מ" else "ב", app.label)}")
            append(NowArgs.withWords(words))
        }
        val permissions = listOf(PhoneEvents.NOTIFICATION_ACCESS)
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = permissions)
        DeviceConditions.checked(screen.alerts()) { alerts ->
            val value = alerts.any { alert ->
                (app == null || alert.packageName == app.packageName) &&
                    (from == null || People.isCalled(alert.title.orEmpty(), from)) &&
                    (
                        words == null ||
                            People.fold(words) in People.fold("${alert.title.orEmpty()} ${alert.text.orEmpty()}")
                        )
            }
            DeviceConditions.answer(value, text, permissions = permissions)
        }
    }
}

/**
 * `condition.app { app }`: whether `app` (its name or its package) is on the screen now. While the assistant is over
 * another app, that one is. Answers `value`, `text` ("כשוייז על המסך") and `permissions` (usage access).
 */
class ConditionApp(private val apps: PhoneApps, private val screen: PhoneScreen) : Builtin {
    override val id: String = "condition.app"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val app = apps.find(Args.requireText(args, "app")) ?: throw ArgumentException("app not found")
        val text = "${PhoneArgs.prefixed("כש", app.label)} על המסך"
        val permissions = listOf(PhoneEvents.USAGE_ACCESS)
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = permissions)
        DeviceConditions.checked(screen.app()) {
            DeviceConditions.answer(it == app.packageName, text, permissions = permissions)
        }
    }
}

private object NowArgs {
    fun withWords(words: String?): String = if (words == null) "" else " עם המילים \"$words\""
}
