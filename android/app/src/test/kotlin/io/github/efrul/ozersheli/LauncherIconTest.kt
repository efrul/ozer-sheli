package io.github.efrul.ozersheli

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.DrawableRes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The pictures of the launcher icon and of the shortcuts fill the part of an adaptive icon that is seen. That of the
 * app was drawn at a fortieth of its size until 0.5, so the icon was an empty blue circle.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class LauncherIconTest {
    @Test
    fun `each picture is seen, and inside the safe zone`() {
        val pictures = mapOf(
            "app" to R.drawable.ic_launcher_foreground,
            "automation" to R.drawable.ic_shortcut_automation_foreground,
            "create" to R.drawable.ic_shortcut_create_foreground,
            "listen" to R.drawable.ic_shortcut_listen_foreground,
            "note" to R.drawable.ic_shortcut_note_foreground,
            "reminder" to R.drawable.ic_shortcut_reminder_foreground,
            "type" to R.drawable.ic_shortcut_type_foreground,
        )
        for ((name, picture) in pictures) {
            val (across, down) = drawnIn(picture)
            assertTrue("$name: drawn in $across, $down of 108", maxOf(across.count(), down.count()) >= 30)
            // The middle 66 of the 108 are seen in every shape of icon.
            assertTrue("$name: drawn in $across, $down of 108", across.first >= 21 && across.last < 87)
            assertTrue("$name: drawn in $across, $down of 108", down.first >= 21 && down.last < 87)
        }
    }

    /** The columns and the rows of the 108 by 108 that something is drawn in. */
    private fun drawnIn(@DrawableRes picture: Int): Pair<IntRange, IntRange> {
        val drawable = checkNotNull(ApplicationProvider.getApplicationContext<Application>().getDrawable(picture))
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, SIZE, SIZE)
        drawable.draw(Canvas(bitmap))
        val columns = (0 until SIZE).filter { x -> (0 until SIZE).any { y -> Color.alpha(bitmap.getPixel(x, y)) > 0 } }
        val rows = (0 until SIZE).filter { y -> (0 until SIZE).any { x -> Color.alpha(bitmap.getPixel(x, y)) > 0 } }
        assertTrue("nothing is drawn", columns.isNotEmpty() && rows.isNotEmpty())
        return columns.first()..columns.last() to rows.first()..rows.last()
    }

    private companion object {
        const val SIZE = 108
    }
}
