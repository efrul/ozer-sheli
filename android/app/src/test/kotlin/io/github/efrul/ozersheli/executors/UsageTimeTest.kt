package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ScreenTime
import io.github.efrul.ozersheli.platform.ScreenTime.Mark
import io.github.efrul.ozersheli.platform.ScreenTime.Mark.What
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** "כמה זמן מסך היה לי היום" (`usage.time`), and the sums under it, which the tile of the home screen has too. */
class UsageTimeTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-28T15:00"), zone = zone)
    private val chat = AppEntry("com.chat", "Main", "וואטסאפ", emptyList())
    private val maps = AppEntry("com.maps", "Main", "מפות", emptyList())

    private inner class Phone(private val times: Map<String, Int>?) : UsageSource {
        var asked: Pair<Instant, Instant>? = null

        override fun byApp(from: Instant, to: Instant): Map<String, Long>? {
            asked = from to to
            return times?.mapValues { it.value * 60_000L }
        }

        override suspend fun apps() = listOf(chat, maps, AppEntry("com.home", "Main", "מסך הבית", emptyList()))

        override suspend fun find(query: String) = listOf(chat, maps).firstOrNull { it.label == query }

        override fun homes() = setOf("com.home")
    }

    private suspend fun ask(phone: Phone, vararg args: Pair<String, Any?>) = UsageTime(phone).invoke(mapOf(*args), now)

    @Test
    fun `the whole phone, and the apps that took the most, without the home screen`() = runTest {
        val phone = Phone(mapOf("com.chat" to 50, "com.maps" to 70, "com.home" to 10, "com.hidden" to 5))
        val answer = ask(phone).data
        assertEquals(
            "היום הטלפון היה בשימוש שעתיים ו-15 דקות.\nהכי הרבה: מפות, שעה ו-10 דקות; וואטסאפ, 50 דקות.",
            answer["text"],
        )
        assertEquals(135L, answer["minutes"])
        assertEquals(
            listOf(
                mapOf("name" to "מפות", "detail" to "שעה ו-10 דקות"),
                mapOf(
                    "name" to "וואטסאפ",
                    "detail" to "50 דקות",
                ),
            ),
            answer["items"],
        )
        val midnight = LocalDateTime.parse("2026-12-28T00:00").atZone(zone).toInstant()
        assertEquals(midnight to now.now.atZone(zone).toInstant(), phone.asked)
    }

    @Test
    fun `one app, yesterday, and an app that was not opened`() = runTest {
        val phone = Phone(mapOf("com.chat" to 50))
        assertEquals(
            "אתמול וואטסאפ הייתה פתוחה 50 דקות.",
            ask(phone, "app" to "וואטסאפ", "day" to "yesterday").data["text"],
        )
        assertEquals(LocalDateTime.parse("2026-12-28T00:00").atZone(zone).toInstant(), phone.asked!!.second)
        assertEquals("היום מפות לא הייתה פתוחה.", ask(phone, "app" to "מפות").data["text"])
        assertEquals("usage.time: not_found", ask(phone, "app" to "אין כזאת").error)
        assertEquals("היום כמעט לא היה שימוש בטלפון.", ask(Phone(emptyMap())).data["text"])
    }

    @Test
    fun `without usage access the card opens its screen`() = runTest {
        val denied = ask(Phone(null))
        assertEquals(ResultAction.USAGE_ACCESS, ResultAction.granting(MissingAccess.permission(denied.error)))
    }

    @Test
    fun `the time of each app is from when it came until it went, or the screen went off`() {
        val marks = listOf(
            // It was open since before the day began.
            Mark("chat", 100, What.BACK),
            Mark("maps", 100, What.FRONT),
            Mark("chat", 300, What.FRONT),
            // The one before goes after the next came.
            Mark("maps", 310, What.BACK),
            Mark("", 500, What.OFF),
            Mark("chat", 505, What.BACK),
            Mark("maps", 900, What.FRONT),
        )
        assertEquals(mapOf("chat" to 100L + 200L, "maps" to 200L + 100L), ScreenTime.sums(marks, 0, 1000))
        assertEquals(emptyMap<String, Long>(), ScreenTime.sums(emptyList(), 0, 1000))
    }
}
