package io.github.efrul.ozersheli.executors

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.ScreenContent
import io.github.efrul.ozersheli.platform.ScreenLook
import io.github.efrul.ozersheli.platform.lookAt
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `screen.capture` (U65): the screenshot Android gave the session, saved; none when there is none. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ScreenCaptureTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val now = LocalDateTime.parse("2026-12-21T09:41:05")

    @Test
    fun `without a screenshot it fails, so the tool says how to turn it on`() = runTest {
        val result = ScreenCapture(app, lookAt(ScreenContent())).invoke(emptyMap(), BuiltinContext(now))
        assertFalse(result.ok)
        assertEquals(ScreenLook.NOT_ASSISTANT, result.error)
    }

    @Test
    fun `a screenshot is named by the time, and the window closing forgets it`() = runTest {
        val screen = ScreenContent()
        screen.update(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        val result = ScreenCapture(app, lookAt(screen)).invoke(emptyMap(), BuiltinContext(now, dryRun = true))
        assertTrue(result.ok)
        assertEquals("Screenshot_20261221-094105_ozer.png", result.data["name"])
        assertEquals("שמרתי צילום מסך בתמונות.", result.data["text"])
        screen.clear()
        assertNull(screen.screenshot)
    }

    @Test
    @Config(sdk = [28])
    fun `before Android 10 it fails without touching the gallery`() = runTest {
        val screen = ScreenContent()
        screen.update(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        val result = ScreenCapture(app, lookAt(screen)).invoke(emptyMap(), BuiltinContext(now))
        assertFalse(result.ok)
        assertEquals("needs android 10", result.error)
    }
}
