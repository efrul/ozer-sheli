package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The chosen look is read when the process starts, before a window asks for it ([AppGraph.appearance]). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class AppearanceAtStartTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, databaseFactory = OzerDatabase::inMemory)

    @After
    fun close() = graph.appScope.cancel()

    @Test
    fun `the first frame of a window has the chosen look, and the default one is not drawn before it`() {
        runBlocking {
            graph.settings.setPreset("NIGHT")
            withTimeout(5_000) { graph.appearance.first { it.presetId == "NIGHT" } }
        }
        val drawn = mutableListOf<String>()
        compose.setContent {
            val appearance by graph.appearance.collectAsStateWithLifecycle()
            SideEffect { drawn += appearance.presetId }
        }
        compose.waitForIdle()
        assertEquals(listOf("NIGHT"), drawn)
    }
}
