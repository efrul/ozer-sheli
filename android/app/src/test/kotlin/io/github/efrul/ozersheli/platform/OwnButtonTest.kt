package io.github.efrul.ozersheli.platform

import android.media.session.PlaybackState
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The buttons that players made themselves for the order and the repeating, as they showed them on a phone. */
@RunWith(RobolectricTestRunner::class)
class OwnButtonTest {
    private fun button(action: String, name: String, sets: Pair<String, Int>? = null): PlaybackState.CustomAction {
        val builder = PlaybackState.CustomAction.Builder(action, name, 1)
        sets?.let { (key, value) ->
            builder.setExtras(
                Bundle().apply {
                    putBoolean("wear", true)
                    putInt(key, value)
                },
            )
        }
        return builder.build()
    }

    @Test
    fun `a button that says what it sets is told what to set`() {
        // Samsung Music 16.2: both have one action, and each says what the next press would set.
        val samsung = listOf(
            button("com.samsung.android.bt.AVRCP", "סדר אקראי", "shuffle" to 0),
            button("com.samsung.android.bt.AVRCP", "חזור על", "repeat" to 2),
        )
        val shuffle = OwnButton.of(samsung, OwnButton.SHUFFLE, 1)!!
        assertTrue(shuffle.sets)
        assertEquals(1, shuffle.extras.getInt("shuffle"))
        assertTrue("what else it said goes back with it", shuffle.extras.getBoolean("wear"))
        val repeat = OwnButton.of(samsung, OwnButton.REPEAT, 1)!!
        assertEquals("com.samsung.android.bt.AVRCP", repeat.action)
        assertTrue(repeat.sets)
        assertEquals(1, repeat.extras.getInt("repeat"))
    }

    @Test
    fun `another is only pressed, and one of another kind is not`() {
        val buttons = listOf(button("ACT_FAV", "הוסף למועדפים"), button("ACT_SFL", "מצב ערבוב מופעל / כבוי"))
        val shuffle = OwnButton.of(buttons, OwnButton.SHUFFLE, 1)!!
        assertEquals("ACT_SFL", shuffle.action)
        assertFalse(shuffle.sets)
        assertNull(OwnButton.of(buttons, OwnButton.REPEAT, 1))
    }
}
