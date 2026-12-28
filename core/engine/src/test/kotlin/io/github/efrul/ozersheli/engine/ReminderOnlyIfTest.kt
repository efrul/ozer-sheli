package io.github.efrul.ozersheli.engine

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A reminder that repeats and has a condition: it is asked at the reminder's hour, and not once when it is set. */
class ReminderOnlyIfTest {
    private val packs = PacksFixture("core.reminders", "core.automation", "core.notes")

    private suspend fun parts(text: String) = packs.engine.meaning(text).readings.map { it.toolId }

    @Test
    fun `the condition is of each time`() = runTest {
        for (
        text in listOf(
            "כל יום בשמונה תזכיר לי להוציא זבל אם היום שישי",
            "תזכיר לי כל יום בשמונה להוציא זבל אם היום שישי",
            "אם היום שישי תזכיר לי כל יום בשמונה להוציא זבל",
            "כל בוקר בשבע תזכיר לי לשתות מים אלא אם זה שבת",
        )
        ) {
            assertEquals(listOf("trigger.time.at", "reminders.create"), parts(text), text)
        }
    }

    @Test
    fun `an if that is what to find out stays in the text`() = runTest {
        for (text in listOf("תזכיר לי כל יום בשמונה לבדוק אם היום שישי", "כל יום בשמונה תזכיר לי לקנות חלב אם נגמר")) {
            assertEquals(listOf("reminders.repeat"), parts(text), text)
        }
    }
}
