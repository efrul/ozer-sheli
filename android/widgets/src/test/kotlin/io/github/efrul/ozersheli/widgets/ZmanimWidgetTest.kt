package io.github.efrul.ozersheli.widgets

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.widgets.zmanim.TimesWidgetReceiver
import io.github.efrul.ozersheli.widgets.zmanim.WidgetZman
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimDay
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidget
import io.github.efrul.ozersheli.widgets.zmanim.ZmanimWidgetReceiver
import io.github.efrul.ozersheli.widgets.zmanim.shortName
import io.github.efrul.ozersheli.widgets.zmanim.zmanimDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/** Which day "זמני היום" shows, and how it names the zmanim. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZmanimWidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val wednesday = LocalDate.of(2026, 12, 16)

    private fun day(date: LocalDate) = ZmanimDay(
        date = date,
        place = "ירושלים",
        hebrewDate = "",
        zmanim = listOf(
            WidgetZman("sunrise", "זריחה", date.atTime(6, 33)),
            WidgetZman("tzeit", "צאת הכוכבים", date.atTime(17, 17)),
        ),
    )

    @Test
    fun todayWhileOneIsStillToComeAndTomorrowAfterTheLast() {
        assertEquals(wednesday, zmanimDay(wednesday.atTime(17, 16), ::day).date)
        assertEquals(wednesday.plusDays(1), zmanimDay(wednesday.atTime(17, 17), ::day).date)
        assertEquals(wednesday.plusDays(1), zmanimDay(wednesday.atTime(23, 0), ::day).date)
    }

    /** Only candle lighting was chosen: on Wednesday the widget shows Friday's. */
    @Test
    fun aZmanThatIsNotEveryDayIsShownFromItsNextDay() {
        val friday = wednesday.plusDays(2)
        val shown = zmanimDay(wednesday.atTime(9, 0)) { date ->
            val candles = WidgetZman("candle_lighting", "הדלקת נרות", date.atTime(15, 58))
            day(date).copy(zmanim = listOfNotNull(candles.takeIf { date == friday }))
        }
        assertEquals(friday, shown.date)
    }

    /** One has all the zmanim, and another only candle lighting: each waits for its own next one. */
    @Test
    fun eachWidgetHasAnAlarmOfItsOwn() {
        val soon = Instant.parse("2026-12-16T09:00:00Z")
        val friday = Instant.parse("2026-12-18T13:58:00Z")
        fun redraw(widget: Int, at: Instant) =
            TimesWidgetReceiver.redrawAt(context, ZmanimWidgetReceiver::class.java, at, widget)
        redraw(1, soon.minusSeconds(3_600))
        redraw(1, soon)
        redraw(2, friday)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        val wanted = listOf(soon, friday).map { it.plusSeconds(5).toEpochMilli() }
        assertEquals(wanted, alarms.map { it.triggerAtMs }.sorted())
    }

    @Test
    fun midnightIsAmongTheDefaults() = assertTrue("chatzot_layla" in ZmanimWidget.SHOWN)

    @Test
    fun theLongNamesAreShortened() {
        val at = wednesday.atTime(9, 3)
        assertEquals("סוף שמע", WidgetZman("sof_shma", "סוף זמן קריאת שמע", at).shortName(context))
        assertEquals("סוף תפילה", WidgetZman("sof_tefila", "סוף זמן תפילה", at).shortName(context))
        assertEquals("צאת לרבנו תם", WidgetZman("tzeit_rt", "צאת הכוכבים לרבנו תם", at).shortName(context))
        assertEquals("פלג המנחה", WidgetZman("plag", "פלג המנחה", at).shortName(context))
    }
}
