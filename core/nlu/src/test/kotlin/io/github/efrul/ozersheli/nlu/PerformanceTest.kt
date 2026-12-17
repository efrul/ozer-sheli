package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.context
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * 300 synthetic tools next to the fixture tools, sharing the common verbs (the worst case for the anchor prefilter).
 * The spec target is p95 < 30 ms for a 10-word request on a mid-range phone (docs/nlu/stage1-rules.md §7); the bound
 * here is generous so that slow CI machines do not fail, and the timings are printed.
 */
class PerformanceTest {
    private val random = Random(20261216)
    private val letters = "אבגדהזחטיכלמנסעפצקרשת"

    private fun word(): String = buildString {
        repeat(random.nextInt(3, 7)) { append(letters[random.nextInt(letters.length)]) }
    }

    private val verbs = listOf("open", "set", "start", "show", "add", "remove", "turn_on", "turn_off", "send", "search")

    private fun synthetic(i: Int): IntentSpec {
        val noun = word()
        val other = word()
        val verb = verbs[i % verbs.size]
        val slot = if (i % 3 == 0) "{when}" else "{text}"
        return IntentSpec(
            toolId = "synthetic.t$i",
            sentences = listOf(
                "~$verb [את] ($noun|$other) [ל]$slot",
                "($noun|$other) [של] $slot",
                "~$verb [לי] $noun ${word()} [${word()}]",
            ),
            slots = mapOf(
                "text" to SlotSpec(SlotType.TEXT),
                "when" to SlotSpec(SlotType.DATETIME),
            ).filterKeys { "{$it}" == slot },
        )
    }

    @Test
    fun `recognizes quickly with 300 extra tools`() {
        val intents = Fixtures.intents + (0 until 300).map { synthetic(it) }
        val t0 = System.nanoTime()
        val recognizer = RuleRecognizer(intents, Fixtures.global)
        val compileMs = (System.nanoTime() - t0) / 1e6

        val inputs = listOf(
            "תזכיר לי מחר בשמונה בבוקר לקנות חלב וביצים ולהתקשר לאמא",
            "תדליקי את הפנס בבקשה",
            "תוסיף חלב ולחם ועגבניות לרשימת הקניות של הבית",
            "תכוון טיימר לעשר דקות ואז תדליק את הפנס",
            "אני רוצה שתפתח לי את ההגדרות של הוויפי עכשיו",
            "תחפש בגוגל מתכון לעוגת גבינה בלי אפייה לשישה אנשים",
            "כמה זה חמישה עשר אחוז משלוש מאות ועשרים שקל",
            "תשלח לאמא שאני מגיע בעוד חצי שעה בערך",
            "מה מזג האוויר מחר בתל אביב ובירושלים",
            "תנווט לדיזנגוף סנטר דרך איילון",
        )
        repeat(3) { for (text in inputs) recognizer.recognize(text, context) } // warm-up
        val single = ArrayList<Double>()
        val compound = ArrayList<Double>()
        repeat(5) {
            for (text in inputs) {
                val s = System.nanoTime()
                recognizer.recognize(text, context)
                val m = System.nanoTime()
                recognizer.recognizeCompound(text, context)
                single += (m - s) / 1e6
                compound += (System.nanoTime() - m) / 1e6
            }
        }
        fun stats(times: MutableList<Double>): String {
            times.sort()
            return "p50=%.2fms p95=%.2fms max=%.2fms".format(
                times[times.size / 2],
                times[(times.size * 95) / 100],
                times.last(),
            )
        }
        val p95 = single.sorted()[(single.size * 95) / 100]
        val p95Compound = compound.sorted()[(compound.size * 95) / 100]
        println(
            "PerformanceTest: tools=${intents.size} templates=${recognizer.templateCount} compile=%.1fms; ".format(
                compileMs,
            ) +
                "recognize ${stats(single)}; recognizeCompound ${stats(compound)}",
        )
        assertEquals(
            intents.size * 3 - Fixtures.intents.size * 3 + Fixtures.intents.sumOf {
                it.sentences.size
            },
            recognizer.templateCount,
        )
        assertTrue(compileMs < 10_000, "compile took $compileMs ms")
        assertTrue(p95 < 100, "recognize p95 $p95 ms")
        assertTrue(p95Compound < 300, "recognizeCompound p95 $p95Compound ms")
        // The fixture tools still win over the synthetic ones.
        assertEquals("torch.set", recognizer.recognize("תדליקי את הפנס בבקשה", context).first().toolId)
    }
}
