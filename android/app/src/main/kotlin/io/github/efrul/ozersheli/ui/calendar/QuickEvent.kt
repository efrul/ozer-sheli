package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * An event written in one line in the calendar's pill: its [title], and its [time] when the line has one ("רופא שיניים
 * ב-17:30", "בחמש וחצי אסיפת הורים"). Without a time it is for the whole day.
 */
internal data class QuickEvent(val title: String, val time: LocalTime?) {
    /** The event to save on [day]. */
    fun on(day: LocalDate, zone: ZoneId): CalendarEvent = eventOf(
        EventDraft(
            title = title,
            date = day,
            allDay = time == null,
            start = time ?: LocalTime.MIDNIGHT,
            repeat = "NONE",
        ),
        stored = null,
        zone = zone,
    )

    companion object {
        /** The longest time looked for, in words: "ב-8 ועשרים וחמש בערב". */
        private const val MOST_WORDS = 6
        private val SPACES = Regex("\\s+")

        fun of(text: String, now: LocalDateTime): QuickEvent {
            val words = text.trim().split(SPACES)
            // Something has to be left for the title, so a line that is only a time is a title.
            for (size in minOf(MOST_WORDS, words.size - 1) downTo 1) {
                for (from in words.size - size downTo 0) {
                    val span = words.subList(from, from + size)
                    if (!startsTime(span.first())) continue
                    val time = HebrewTimes.parse(span.joinToString(" "), now, TimePreference.DAYTIME) ?: continue
                    val rest = words.subList(0, from) + words.subList(from + size, words.size)
                    return QuickEvent(rest.joinToString(" ").trim(' ', ',', '-', ':'), time)
                }
            }
            return QuickEvent(words.joinToString(" "), null)
        }

        /** "17:30", "ב-8", "בשעה", "בחמש": a bare number is part of the title ("לקנות 3 ספרים"). */
        private fun startsTime(word: String) = ':' in word || (word.startsWith("ב") && word != "בעוד")
    }
}
