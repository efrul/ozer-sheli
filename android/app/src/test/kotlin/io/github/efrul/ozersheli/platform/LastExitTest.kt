package io.github.efrul.ozersheli.platform

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import org.robolectric.shadows.ShadowActivityManager.ApplicationStartInfoBuilder
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Telling a force stop from the other ways Android ends a process, by its own words (ActivityManagerService). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LastExitTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val shadow = shadowOf(context.getSystemService(ActivityManager::class.java))
    private val exit = LastExit(context)
    private var time = 1_000L

    @Test
    fun `a force stop by the phone, the settings or adb`() {
        exited(ApplicationExitInfo.REASON_USER_REQUESTED, "stop $PACKAGE due to from pid 4321")
        assertTrue(exit.wasForceStop())
        // From Android 15 with the name of whoever stopped it.
        exited(ApplicationExitInfo.REASON_USER_REQUESTED, "stop $PACKAGE due to from pid 4321 (com.example.cleaner)")
        assertTrue(exit.wasForceStop())
    }

    @Test
    fun `only the last exit counts`() {
        exited(ApplicationExitInfo.REASON_USER_REQUESTED, "stop $PACKAGE due to from pid 4321")
        exited(ApplicationExitInfo.REASON_LOW_MEMORY, null)
        assertFalse(exit.wasForceStop())
    }

    /** In Android 11 to 13 an update is told in the words of a force stop, and would warn after each one. */
    @Test
    fun `an update of the app is not a force stop, nor is clearing its data`() {
        for (why in listOf("installPackageLI", "pkg removed", "clear data")) {
            exited(ApplicationExitInfo.REASON_USER_REQUESTED, "stop $PACKAGE due to $why")
            assertFalse(why, exit.wasForceStop())
        }
    }

    @Test
    fun `other ends that the user asked for keep the alarms`() {
        for (what in listOf("remove task", "fully stop $PACKAGE/0 by user request", "change $PACKAGE", null)) {
            exited(ApplicationExitInfo.REASON_USER_REQUESTED, what)
            assertFalse("$what", exit.wasForceStop())
        }
        exited(ApplicationExitInfo.REASON_CRASH, "stop it")
        assertFalse(exit.wasForceStop())
    }

    /** Android 15 says it of the first start after a stop, also when there was no process to end. */
    @Test
    fun `a stop of an app that was not running is known from the start after it`() {
        val start = ApplicationStartInfoBuilder.newBuilder().build()
        ReflectionHelpers.callInstanceMethod<Any>(
            start,
            "setForceStopped",
            ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        shadow.addHistoricalProcessStartReason(start)
        assertFalse("the first start after the install is one too", exit.wasForceStop())

        exited(ApplicationExitInfo.REASON_LOW_MEMORY, null)
        assertTrue(exit.wasForceStop())
    }

    private fun exited(reason: Int, description: String?) {
        val info = ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(context.packageName)
            .setReason(reason)
            .setDescription(description)
            .setTimestamp(time++)
            .build()
        shadow.addApplicationExitInfo(info)
    }

    private companion object {
        const val PACKAGE = "io.github.efrul.ozersheli"
    }
}
