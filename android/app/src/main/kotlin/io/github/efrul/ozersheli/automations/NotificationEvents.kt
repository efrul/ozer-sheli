package io.github.efrul.ozersheli.automations

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import io.github.efrul.ozersheli.builtins.PhoneEvents

/**
 * Makes the events of `trigger.notification` out of what apps post. An app posts one notification again and again (a
 * message marked as read, a picture that arrived), so the last words of each are remembered, in memory only, and the
 * same words are no event. Nothing of a notification is kept beyond that (docs/adr/0016-notification-listener.md).
 */
internal class NotificationEvents(private val own: String, private val label: (String) -> String) {
    /** The words of the last [SEEN] notifications that came, by their keys; the one longest unheard goes first. */
    private val seen = object : LinkedHashMap<String, Int>(SEEN, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > SEEN
    }

    /** What was on the phone before listening began, which is no event. */
    fun before(all: List<StatusBarNotification>) = all.forEach { event(it) }

    /** The event [sbn] is, or null: the assistant's own, one that stays, a group's summary, or words already seen. */
    fun event(sbn: StatusBarNotification): Map<String, Any?>? {
        val notification = sbn.notification ?: return null
        val summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (sbn.packageName == own || sbn.isOngoing || summary) return null
        val chat = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        val last = chat?.messages?.lastOrNull()
        val title = notification.extras?.getCharSequence(Notification.EXTRA_TITLE).text()
        val text = (
            notification.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: notification.extras?.getCharSequence(Notification.EXTRA_TEXT)
            ).text()
        // In a conversation the last message without a person is the user's own answer.
        if (last != null && last.person == null) return null
        val from = last?.person?.name.text() ?: title
        val message = last?.text.text() ?: text
        if (from == null && message == null) return null
        val words = listOf(from, message, last?.timestamp).hashCode()
        if (seen.put(sbn.key, words) == words) return null
        val written = chat != null || notification.category == Notification.CATEGORY_MESSAGE
        return mapOf(
            "watch" to PhoneEvents.NOTIFICATION,
            "kind" to PhoneEvents.MESSAGE.takeIf { written },
            "app" to sbn.packageName,
            "label" to label(sbn.packageName),
            "from" to from,
            "chat" to (chat?.conversationTitle.text() ?: title),
            "message" to message,
        )
    }

    /**
     * [sbn] left the phone: the same words again are another event. A message has its time, which tells a new one, and
     * an app may take a conversation away only to show it again.
     */
    fun gone(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val chat = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        if (chat == null) seen.remove(sbn.key)
    }

    private fun CharSequence?.text(): String? = this?.toString()?.trim()?.take(LONGEST)?.ifEmpty { null }

    private companion object {
        const val SEEN = 200
        const val LOAD = 0.75f

        /** WorkManager, which carries the event to the run, takes little. */
        const val LONGEST = 1_000
    }
}
