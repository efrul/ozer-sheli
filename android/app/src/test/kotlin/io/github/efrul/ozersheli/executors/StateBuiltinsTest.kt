package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.SwitchStates
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** "האם הוויפי דלוק" and "כמה חזק הצלצול": answers, which change nothing (`setting.state`, `sound.status`). */
class StateBuiltinsTest {
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-28T10:00"))

    private class Sound(var ringer: String = "normal", var quiet: Boolean = false) : PhoneSound {
        override fun ringer() = ringer

        override fun quiet() = quiet

        override fun volume(sound: String) = mapOf("media" to 40, "ring" to 70, "alarm" to 100).getValue(sound)
    }

    private val sound = Sound()
    private val states = SwitchStates { mapOf("wifi" to true, "internet" to false)[it] }

    private suspend fun ask(setting: String) =
        SettingState(states, torchOn = { true }, sound).invoke(mapOf("setting" to setting), now).data

    @Test
    fun `a setting is told, with a request that turns it over`() = runTest {
        assertEquals("וויפי דלוק.", ask("wifi")["text"])
        assertEquals("לכבות וויפי", ask("wifi")["change"])
        assertEquals("נתונים סלולריים כבויים.", ask("internet")["text"])
        assertEquals("להדליק", ask("internet")["label"])
        assertEquals("הפנס דלוק.", ask("torch")["text"])
        assertEquals("נא לא להפריע כבוי.", ask("dnd")["text"])
    }

    @Test
    fun `what Android does not tell is not guessed`() = runTest {
        val hotspot = ask("hotspot")
        assertEquals(false, hotspot["known"])
        assertEquals("נקודה חמה: אנדרואיד לא אומר לי אם זה דלוק. אפשר לראות בהגדרות.", hotspot["text"])
        assertNull(hotspot["change"])
    }

    @Test
    fun `how the phone rings, and how loud`() = runTest {
        suspend fun say(asked: String? = null) = SoundStatus(sound).invoke(mapOf("sound" to asked), now).data["text"]
        assertEquals("הטלפון על צלצול. העוצמות: המוזיקה 40%, הצלצול 70%, השעון המעורר 100%.", say())
        assertEquals("עוצמת הצלצול 70%.", say("ring"))
        sound.ringer = "vibrate"
        sound.quiet = true
        assertEquals("עוצמת הצלצול 70%. הטלפון על רטט.", say("ring"))
        assertEquals("עוצמת המוזיקה 40%.", say("media"))
        assertEquals("הטלפון על רטט, ונא לא להפריע פועל.", ask("ringer")["text"])
    }
}
