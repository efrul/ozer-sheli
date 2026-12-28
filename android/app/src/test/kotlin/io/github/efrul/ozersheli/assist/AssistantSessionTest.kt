package io.github.efrul.ozersheli.assist

import android.Manifest
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.ui.settings.slowSettings
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The assistant's own window, opened by a process that has just started: its settings are still being read. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class AssistantSessionTest {
    @get:Rule
    val files = TemporaryFolder()

    private val app: OzerApp = ApplicationProvider.getApplicationContext()
    private val graph = object : AppGraph(app, databaseFactory = OzerDatabase::inMemory) {
        override val settings by lazy { slowSettings(files) }
    }

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ReflectionHelpers.setField(app, "graph", graph)
    }

    @After
    fun close() = graph.appScope.cancel()

    private fun open(mode: String? = null): AssistantSession = AssistantSession(app).also { session ->
        shadowOf(session).create()
        session.onShow(Bundle().apply { mode?.let { putString(AssistantService.EXTRA_MODE, it) } }, 0)
    }

    /** What [session] does half a second later, when all that it waited for was read. A busy machine reads for longer. */
    private fun phase(session: AssistantSession, expected: AssistantPhase = AssistantPhase.IDLE): AssistantPhase {
        val phase = { session.controller.state.value.phase }
        var waits = 0
        while (waits < 50 || (phase() != expected && waits < 1_000)) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
            waits++
        }
        return phase()
    }

    @Test
    fun `it listens by itself unless that was turned off`() {
        assertEquals("on by default", AssistantPhase.LISTENING, phase(open(), AssistantPhase.LISTENING))

        runBlocking { graph.settings.setAutoListen(false) }
        assertEquals("turned off", AssistantPhase.IDLE, phase(open()))
        val asked = open(WidgetIntents.MODE_LISTEN)
        assertEquals("asked to listen", AssistantPhase.LISTENING, phase(asked, AssistantPhase.LISTENING))
    }

    /** From the trial of 2026-12-25: a key of the phone opened it while the screen was off, and nothing was seen. */
    @Test
    fun `with the screen off the activity opens in its place, which turns it on`() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        power.turnScreenOn(false)
        val session = open(WidgetIntents.MODE_LISTEN)
        assertEquals(AssistantPhase.IDLE, phase(session))
        val opened = checkNotNull(shadowOf(session).lastAssistantActivityIntent)
        assertEquals(AssistActivity::class.java.name, opened.component?.className)
        assertEquals(WidgetIntents.MODE_LISTEN, opened.getStringExtra(WidgetIntents.EXTRA_MODE))
    }

    @Test
    fun `what is typed goes on about the screen the window was opened over, and what closes forgets it`() {
        val typed = open(WidgetIntents.MODE_OPEN)
        graph.screen.update("שלום")
        typed.onEvent(AssistantEvent.FieldClick)
        typed.onHide()
        assertEquals("שלום", graph.screen.text)

        val closed = open(WidgetIntents.MODE_OPEN)
        graph.screen.update("שלום")
        closed.onHide()
        assertEquals(null, graph.screen.text)
    }

    @Test
    fun `one that is closed before its settings were read does not listen`() {
        assertEquals(AssistantPhase.IDLE, phase(open().also { it.onHide() }))
    }
}
