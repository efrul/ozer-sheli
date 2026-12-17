package io.github.efrul.ozersheli

import android.app.Application
import android.graphics.Color
import android.os.Build
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * The navigation bar of [MainActivity.navigationBarStyle]. With the system's contrast enforcement, the Android 16
 * emulator drew white 3-button icons on a white scrim, so from Android 15 the app draws the scrim itself and states
 * the icon color for its own theme, which may differ from the system's.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class NavigationBarStyleTest {
    private fun windowWith(style: SystemBarStyle): Window {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = style,
        )
        return activity.window
    }

    private fun Window.lightIcons() = WindowCompat.getInsetsController(this, decorView).isAppearanceLightNavigationBars

    @Test
    fun `from Android 15 the app draws the scrim and asks for dark icons in its light theme`() {
        val window = windowWith(MainActivity.navigationBarStyle(dark = false, sdk = 36))

        assertFalse("system contrast", window.isNavigationBarContrastEnforced)
        assertEquals(Color.TRANSPARENT, window.navigationBarColor)
        assertTrue("dark icons on the light scrim", window.lightIcons())
    }

    @Test
    fun `the app's dark theme gets light icons even when the system is light`() {
        val window = windowWith(MainActivity.navigationBarStyle(dark = true, sdk = 36))

        assertFalse("system contrast", window.isNavigationBarContrastEnforced)
        assertFalse("light icons on the dark scrim", window.lightIcons())
    }

    @Test
    fun `before Android 15 the system keeps the bar readable`() {
        val android14 = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val window = windowWith(MainActivity.navigationBarStyle(dark = false, sdk = android14))

        assertTrue("system contrast", window.isNavigationBarContrastEnforced)
        assertTrue(window.lightIcons())
    }
}
