package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A long dictation, and the assistant that a headset opens over it: that window only pauses the screen under it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LongDictationTest {
    @get:Rule
    val compose = createComposeRule()

    private val phone = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private class Speech : SpeechPort {
        var event: (SpeechEvent) -> Unit = {}
        var cancelled = 0

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            event = onEvent
        }

        override fun stop() = Unit

        override fun cancel() {
            cancelled++
        }

        override fun release() = Unit
    }

    @Test
    fun `under another window it ends, and what was heard is kept`() {
        val speech = Speech()
        val said = mutableListOf<Dictated>()
        var host: DictationHost? = null
        compose.runOnUiThread { phone.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides phone, LocalSpeechInput provides { speech }) {
                host = rememberLongDictation(rows = false) { said += it }
            }
        }
        compose.runOnIdle {
            checkNotNull(host).state.listen()
            speech.event(SpeechEvent.Partial("לקנות חלב"))
            assertTrue(checkNotNull(host).state.listening)
            phone.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.runOnIdle {
            assertFalse(checkNotNull(host).state.listening)
            assertEquals(1, speech.cancelled)
            assertEquals(listOf(Dictated.Words("לקנות חלב", first = true)), said)
        }
    }
}
