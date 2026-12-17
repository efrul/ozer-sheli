package io.github.efrul.ozersheli.platform

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class DeviceSignalsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val db = OzerDatabase.inMemory(context)

    private fun at(now: LocalDateTime): Instant = now.atZone(zone).toInstant()

    private fun signals(place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) = DeviceSignals(
        context,
        DeviceInfo(context),
        RemindersRepository(db.reminders(), Clock.systemUTC()),
        place,
    )

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `candle lighting is the next one at the zmanim place`() = runTest {
        val friday = LocalDateTime.of(2026, 12, 18, 15, 57)
        // On Wednesday, Friday's; the ranker decides whether it is near enough to suggest.
        assertEquals(at(friday), signals().read(at(LocalDateTime.of(2026, 12, 16, 8, 30))).candleLighting)
        assertEquals(at(friday), signals().read(at(friday.withHour(12))).candleLighting)
        // Once lit, next week's.
        val lit = signals().read(at(friday.withHour(16))).candleLighting
        assertEquals(friday.toLocalDate().plusWeeks(1), lit?.atZone(zone)?.toLocalDate())
        // Tel Aviv lights 18 minutes before sunset: 16:21.
        val telAviv = signals { ZmanimPlaces.find("תל אביב")!! }.read(at(friday.withHour(12))).candleLighting
        assertEquals(at(friday.withHour(16).withMinute(21)), telAviv)
    }
}
