package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A phone with root needs no computer for `WRITE_SECURE_SETTINGS` (docs/adr/0017-root-and-secure-settings.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SecureSettingsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val secure = SecureSettings(app)

    /** Root that does what `pm grant` does, unless the user said no. */
    private inner class Root(private val allowed: Boolean = true) : RootShell {
        val ran = mutableListOf<String>()

        override fun available() = true

        override suspend fun run(command: String): ShellResult {
            ran += command
            if (allowed) shadowOf(app).grantPermissions(command.substringAfterLast(' '))
            return ShellResult(allowed)
        }
    }

    @Test
    fun `root gives the permission once`() = runTest {
        val root = Root()
        assertFalse("nothing to turn on yet", secure.allowNotificationListener())
        assertTrue(secure.takeWith(root))
        assertEquals(listOf("pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"), root.ran)
        assertTrue(secure.allowNotificationListener())
        assertTrue(secure.takeWith(root))
        assertEquals("it is asked only when it is missing", 1, root.ran.size)
    }

    @Test
    fun `without a yes nothing is given`() = runTest {
        assertFalse(secure.takeWith(Root(allowed = false)))
        assertFalse(secure.granted())
    }
}
