package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** `places.remember`: where the phone is now becomes the position of home or work, and undo puts back the one before. */
class PlacesRememberTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-20T18:00"))
    private val positions = mutableMapOf("work" to SavedPosition(32.08, 34.78))
    private var result: PositionSource.Result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 12f, 5_000))

    private val remember = PlacesRemember(
        position = object : PositionSource {
            override suspend fun current() = result
        },
        saved = { positions.toMap() },
        save = { place, position -> if (position == null) positions.remove(place) else positions[place] = position },
    )

    @Test
    fun `the position now is saved for the place, with the words to say it`() = runTest {
        val home = remember.invoke(mapOf("place" to "home"), context)
        assertEquals(SavedPosition(31.7780, 35.2354), positions["home"])
        assertEquals("home", home.data["place"])
        assertEquals("הבית", home.data["label"])
        assertEquals(12L, home.data["accuracy"])
        assertEquals("שמרתי את המיקום הנוכחי בתור הבית.", home.data["text"])
        // Undo: there was no position for home before.
        checkNotNull(home.undo).invoke()
        assertNull(positions["home"])

        val work = remember.invoke(mapOf("place" to "work"), context)
        assertEquals("שמרתי את המיקום הנוכחי בתור העבודה.", work.data["text"])
        assertEquals(SavedPosition(31.7780, 35.2354), positions["work"])
        checkNotNull(work.undo).invoke()
        assertEquals("undo puts back the position before", SavedPosition(32.08, 34.78), positions["work"])
    }

    @Test
    fun `an old or rough position is not saved, since it may be somewhere else`() = runTest {
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 12f, ageMillis = 30 * 60 * 1000L))
        assertEquals("no fresh position", remember.invoke(mapOf("place" to "home"), context).error)
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 1_800f, ageMillis = 1_000))
        assertEquals("position not precise: 1800", remember.invoke(mapOf("place" to "home"), context).error)
        assertNull(positions["home"])
        // Without an accuracy it is saved: GPS that does not say is still GPS.
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, null, ageMillis = 1_000))
        assertNotNull(remember.invoke(mapOf("place" to "home"), context).undo)
    }

    @Test
    fun `no position, no access, or no such place fails`() = runTest {
        result = PositionSource.Result.Missing(NoFix.PERMISSION)
        assertEquals(
            "permission android.permission.ACCESS_FINE_LOCATION",
            remember.invoke(mapOf("place" to "home"), context).error,
        )
        result = PositionSource.Result.Missing(NoFix.OFF)
        assertEquals("location off", remember.invoke(mapOf("place" to "home"), context).error)
        result = PositionSource.Result.Missing(NoFix.TIMEOUT)
        assertEquals("no position", remember.invoke(mapOf("place" to "home"), context).error)
        assertEquals("places.remember: unknown place 'gym'", remember.invoke(mapOf("place" to "gym"), context).error)
        assertEquals("missing place", remember.invoke(emptyMap(), context).error)
        assertEquals(setOf("work"), positions.keys)
    }
}
