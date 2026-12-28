package io.github.efrul.ozersheli.widgets

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.efrul.ozersheli.widgets.nextup.NextUpWidgetReceiver
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** When "הבא בתור" is drawn again by itself (docs/design/widgets.md). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NextUpRedrawTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aRedrawIsSetForTheNextChangeAndALaterOneTakesItsPlace() {
        val midnight = Instant.parse("2026-12-16T22:00:00Z")
        val call = Instant.parse("2026-12-16T18:30:00Z")
        NextUpWidgetReceiver.redrawAt(context, midnight)
        NextUpWidgetReceiver.redrawAt(context, call)

        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertEquals(call.plusSeconds(5).toEpochMilli(), alarm.triggerAtMs)
        assertEquals("without waking the phone", AlarmManager.RTC, alarm.type)
    }
}
