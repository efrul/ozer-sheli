package io.github.efrul.ozersheli.ui.settings

import android.app.KeyguardManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The switches of the assistant (docs/design/screens.md §12): each is shown as it is saved, and saved as it is turned. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class SettingsViewModelTest {
    private val graph = ApplicationProvider.getApplicationContext<OzerApp>().graph
    private val vm = SettingsViewModel(graph)
    private val scope = CoroutineScope(Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    /** The state once it is [expected]: the settings are read and written on threads of their own. */
    private fun await(what: String, expected: (SettingsUiState) -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000
        while (!expected(vm.state.value)) {
            assertTrue("$what: ${vm.state.value}", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test
    fun `the sound, the vibration and listening after a question are turned on and off by themselves`() {
        vm.state.launchIn(scope)
        await("the defaults") {
            it.version.isNotEmpty() && it.listeningSound && !it.listeningVibration &&
                it.listenAfterQuestion
        }

        vm.setListeningVibration(true)
        await("the vibration") { it.listeningVibration && it.listeningSound && it.listenAfterQuestion }
        vm.setListeningSound(false)
        await("the sound") { !it.listeningSound && it.listeningVibration && it.listenAfterQuestion }
        vm.setListenAfterQuestion(false)
        await("after a question") { !it.listenAfterQuestion && !it.listeningSound && it.listeningVibration }

        // What the assistant reads is what the screen shows.
        val saved = runBlocking { graph.settings.assistant.first() }
        assertEquals(
            listOf(false, true, false),
            listOf(saved.listeningSound, saved.listeningVibration, saved.listenAfterQuestion),
        )
    }

    @Test
    fun `the warning that the phone stops the app stays hidden once it was`() {
        vm.state.launchIn(scope)
        await("shown by default") { it.version.isNotEmpty() && !it.stopWarningHidden }
        vm.hideStopWarning()
        await("hidden") { it.stopWarningHidden }
        assertTrue(runBlocking { graph.settings.stopWarningHidden.first() })
    }

    @Test
    fun `private requests wait on a locked phone until their switch is turned on`() {
        val locked = shadowOf(graph.context.getSystemService(KeyguardManager::class.java))
        locked.setIsDeviceLocked(true)
        vm.state.launchIn(scope)
        await("off by default") { it.version.isNotEmpty() && !it.privateWhileLocked }
        assertTrue(runBlocking { graph.lockedPhone.isClosed() })

        vm.setPrivateWhileLocked(true)
        await("on") { it.privateWhileLocked }
        assertFalse(runBlocking { graph.lockedPhone.isClosed() })
    }
}
