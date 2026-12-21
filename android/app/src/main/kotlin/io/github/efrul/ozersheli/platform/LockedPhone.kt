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
 */
class LockedPhone(private val context: Context) : PrivacyGate {
    override fun isPrivate(id: String): Boolean = id in PRIVATE

    /** Never on a phone without a lock, nor where Android trusts that it is with its owner (Smart Lock). */
    override fun isClosed(): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceLocked

    companion object {
        /**
         * The private builtins, and two tools. `contacts.number` says a number, while `contacts.find` alone is also how
         * "תתקשרו לאמא" finds her, which has to work with the phone in a pocket. `macro.run` is an intent to another
         * app, with no builtin to hold it back by.
         */
        val PRIVATE: Set<String> = setOf(
            "notes.search",
            "notes.append",
            "notes.delete",
            "reminders.list",
            "reminders.complete",
            "reminders.snooze",
            "lists.show",
            "calendar.events",
            "calllog.last",
            "contacts.number",
            "notifications.read",
            "notifications.reply",
            "sms.send",
            "screen.read",
            "history.last",
            "automations.list",
            // They do whatever they were built to, reading and sending too. Resuming asks on the tile as well.
            "automations.run",
            "automations.resume",
            "macro.run",
        )
    }
}
