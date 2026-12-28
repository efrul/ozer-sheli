package io.github.efrul.ozersheli.platform

import android.app.KeyguardManager
import android.content.Context
import io.github.efrul.ozersheli.engine.PrivacyGate

/**
 * What the assistant does not do over the lock screen (docs/platform/assistant.md §3.1, the use review, U6). Opened there
 * by a headset or the assist gesture, it answers whoever holds the phone. So while the phone waits for its PIN, pattern,
 * password or owner, a request that shows something the user wrote or received, or sends something in their name, asks to
 * unlock it first. The rest works as it is: writing down a note or a reminder, calling, the time and the day's times, and
 * the phone's own switches.
 *
 * @param privateToo the user's switch, "בקשות פרטיות בטלפון נעול": on, nothing waits for the phone to be unlocked. Read
 *   for each request.
 */
class LockedPhone(private val context: Context, private val privateToo: suspend () -> Boolean) : PrivacyGate {
    override fun isPrivate(id: String): Boolean = id in PRIVATE

    /**
     * Whether the phone is locked, whatever the switch says. Never on a phone without a lock, nor where Android trusts
     * that it is with its owner (Smart Lock).
     */
    fun isLocked(): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceLocked

    override suspend fun isClosed(): Boolean = isLocked() && !privateToo()

    companion object {
        /**
         * The private builtins, and three tools. `contacts.number` and `contacts.show` say a number, while
         * `contacts.find` alone is also how "תתקשרו לאמא" finds her, which has to work with the phone in a pocket.
         * `macro.run` is an intent to another app, with no builtin to hold it back by.
         */
        val PRIVATE: Set<String> = setOf(
            "notes.search",
            "notes.read",
            "notes.append",
            "notes.delete",
            "reminders.list",
            "reminders.complete",
            "reminders.move",
            "reminders.snooze",
            "lists.all",
            "lists.has",
            // Deleting, as of a note.
            "lists.change",
            "lists.show",
            // Deleting, as of a note, and it tells what is written there.
            "events.change",
            "calendar.events",
            // Changing and deleting, as of a note; the times themselves are on the synagogue's door.
            "minyanim.change",
            "minyanim.remove",
            "calllog.last",
            "calllog.find",
            "contacts.number",
            "contacts.numbers",
            "contacts.address",
            "contacts.who",
            "contacts.mail",
            "contacts.whatsapp",
            // It says a number, like contacts.number, and not only through the call log it reads.
            "contacts.show",
            "notifications.read",
            "notifications.reply",
            "notifications.latest",
            "notifications.clear",
            // Asked by hand, "אם מחכה הודעה מאמא תרטיט" says who wrote, and "אם אני בפגישה" what is in the calendar.
            "condition.alert",
            "condition.event",
            // Asked for by hand it says what came; an automation that reads aloud runs also with the phone locked.
            "notifications.aloud",
            "sms.send",
            "screen.read",
            "clipboard.read",
            "media.latest",
            "screen.capture",
            "history.last",
            // Which apps are used, and for how long.
            "usage.time",
            "automations.list",
            // They do whatever they were built to, reading and sending too. Resuming asks on the tile as well.
            "automations.run",
            "automations.resume",
            "automations.delete",
            "macro.run",
            "intent.send",
            // The names of people, and what was asked last.
            "hearing.list",
            "hearing.forget",
        )
    }
}
