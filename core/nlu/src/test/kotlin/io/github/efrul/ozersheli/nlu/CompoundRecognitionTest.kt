package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.context
import io.github.efrul.ozersheli.nlu.Fixtures.recognizer
import io.github.efrul.ozersheli.nlu.RuleRecognizerTest.Companion.render
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Multi-part requests: sequences, immediate conditions and triggers (docs/nlu/stage1-rules.md §5). */
class CompoundRecognitionTest {
    private fun compound(text: String): CompoundInterpretation {
        val c = recognizer.recognizeCompound(text, context)
        assertNotNull(c, "no compound reading for \"$text\"")
        return c!!
    }

    @Test
    fun `sequence with a connector`() {
        val c = compound("תכוון טיימר לעשר דקות ואז תדליק את הפנס")
        assertEquals(CompoundKind.IMMEDIATE, c.kind)
        assertEquals(listOf("timer.set", "torch.set"), c.steps.map { it.toolId })
        assertEquals("600", render(c.steps[0].params.getValue("duration")))
        assertEquals("true", render(c.steps[1].params.getValue("state")))
        assertNull(c.trigger)
        assertTrue(c.conditions.isEmpty())
        assertEquals(Repeat.ONCE, c.repeat)
        assertTrue(c.score >= NluConfig().executeThreshold - NluConfig().splitPenalty, "score ${c.score}")
    }

    @Test
    fun `trigger without an end marker`() {
        val c = compound("כשאני מגיע הביתה תזכיר לי לקחת כביסה")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.location.arrive", c.trigger?.toolId)
        assertEquals("home", render(c.trigger!!.params.getValue("place")))
        assertEquals(listOf("reminders.create"), c.steps.map { it.toolId })
        assertEquals("לקחת כביסה", render(c.steps[0].params.getValue("text")))
        assertEquals(Repeat.ONCE, c.repeat)
    }

    @Test
    fun `immediate condition`() {
        val c = compound("אם הסוללה מתחת ל-20 אחוז תדליק חיסכון")
        assertEquals(CompoundKind.IMMEDIATE, c.kind)
        assertNull(c.trigger)
        assertEquals(listOf("condition.battery.below"), c.conditions.map { it.toolId })
        assertEquals("20", render(c.conditions[0].params.getValue("level")))
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
        assertEquals("battery_saver", render(c.steps[0].params.getValue("setting")))
    }

    @Test
    fun `condition with then`() {
        val c = compound("אם הסוללה פחות מ-15 אחוז אז תכבה את הוויפי")
        assertEquals(listOf("condition.battery.below"), c.conditions.map { it.toolId })
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
        assertEquals("15", render(c.conditions[0].params.getValue("level")))
    }

    @Test
    fun `sequence cut at vav plus a command verb and at a comma`() {
        val c = compound("תכבה את הפנס, תכוון שעון מעורר לשש ותתקשר לאמא")
        assertEquals(listOf("torch.set", "alarm.set", "phone.call"), c.steps.map { it.toolId })
        assertEquals("06:00", render(c.steps[1].params.getValue("time")))
        assertEquals("אמא", render(c.steps[2].params.getValue("contact")))
    }

    @Test
    fun `repeating trigger becomes an automation that always runs`() {
        val c = compound("בכל פעם שאני מגיע הביתה תדליק את הוויפי")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals(Repeat.ALWAYS, c.repeat)
        assertEquals("trigger.location.arrive", c.trigger?.toolId)
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
    }

    @Test
    fun `time trigger`() {
        val c = compound("כשתהיה השעה שמונה בערב תכבה את הפנס")
        assertEquals("trigger.time.at", c.trigger?.toolId)
        assertEquals("20:00", render(c.trigger!!.params.getValue("time")))
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
    }

    @Test
    fun `single requests have no compound reading`() {
        assertNull(recognizer.recognizeCompound("תדליק את הפנס", context))
        assertNull(recognizer.recognizeCompound("תזכיר לי מחר בשמונה לקנות חלב וביצים", context))
        // "וגם ביצים" is part of the reminder, not a new command.
        assertNull(recognizer.recognizeCompound("תזכיר לי לקנות חלב וגם ביצים", context))
        assertNull(recognizer.recognizeCompound("תוסיף חלב ולחם לרשימת הקניות", context))
        // "ולהתקשר" is a soft cut: two strong parts do not beat the one reminder that holds both.
        assertNull(recognizer.recognizeCompound("תזכיר לי לקנות חלב ולהתקשר לאמא", context))
    }

    @Test
    fun `kinds of the context restrict the parts`() {
        val c = recognizer.recognizeCompound(
            "תכוון טיימר לעשר דקות ואז תדליק את הפנס",
            context.copy(kinds = setOf(IntentKind.QUERY)),
        )
        assertNull(c)
    }
}
