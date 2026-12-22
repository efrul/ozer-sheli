package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.template.Element
import io.github.efrul.ozersheli.nlu.template.GroupElement
import io.github.efrul.ozersheli.nlu.template.RuleElement
import io.github.efrul.ozersheli.nlu.template.SequenceElement
import io.github.efrul.ozersheli.nlu.template.SlotElement
import io.github.efrul.ozersheli.nlu.template.TemplateParser
import io.github.efrul.ozersheli.nlu.template.TemplateSyntaxException
import io.github.efrul.ozersheli.nlu.template.TextElement
import io.github.efrul.ozersheli.nlu.template.VerbElement
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import java.util.Random

/**
 * Requests made from the sentences of a tool (docs/nlu/learned-layer.md §3). A sentence is many requests in one line, and
 * the layer learns from requests: for a new skill, with a few examples of its own, these are most of what it learns from.
 *
 * What is written in more than one way is drawn: one of the alternatives, a form of the verb, an item of the list; a part
 * that can be left out mostly is. The same tool always gives the same requests.
 *
 * @param lexicon the global one; the pack's own is taken from [intent].
 * @param said values of the slots by name, from the examples of the tool. A text without any is drawn from a few of ours.
 */
class SampleRequests(private val intent: IntentSpec, lexicon: Lexicon, private val said: Map<String, List<String>>) {
    private val lexicon = lexicon.overlay(intent.lexicon)
    private val random = Random(intent.toolId.hashCode().toLong())

    /** The rules that are being written now, one inside the other. */
    private var depth = 0

    /**
     * At most [count] requests, no two of them alike. A tool that can be asked for in few ways has fewer. A sentence that
     * cannot be read is left out, as in the rules engine of the app.
     */
    fun take(count: Int): List<String> {
        val sentences = intent.sentences.mapNotNull(::parsed).shuffled(random)
        if (sentences.isEmpty()) return emptyList()
        val requests = LinkedHashSet<String>()
        var tries = 0
        while (requests.size < count && tries < count * TRIES) {
            val request = sequence(sentences[tries++ % sentences.size])
            // "ל {contact}" is written with a space in a sentence, and without one in a request.
            requests += HebrewNormalizer.normalize(request).text.replace(LONE_LETTER, "$1")
        }
        return requests.filter { it.isNotEmpty() }
    }

    private fun parsed(sentence: String): SequenceElement? = try {
        TemplateParser.parse(sentence)
    } catch (_: TemplateSyntaxException) {
        null
    }

    private fun sequence(sequence: SequenceElement): String {
        val request = StringBuilder()
        var glued = true
        sequence.elements.forEachIndexed { i, element ->
            val part = part(element)
            if (part.isNotEmpty()) {
                if (!glued && request.isNotEmpty() && !request.endsWith(' ')) request.append(' ')
                request.append(part)
                glued = true
            }
            if (!sequence.glued[i]) glued = false
        }
        if (sequence.trailingSpace) request.append(' ')
        return request.toString()
    }

    private fun part(element: Element): String = when (element) {
        is TextElement -> element.text

        is SlotElement -> intent.slots[element.name]?.let { value(element, it) }.orEmpty()

        is VerbElement -> draw(lexicon.verbs[element.name]?.all.orEmpty())

        is RuleElement -> rule(element.name)

        is GroupElement ->
            if (element.optional && random.nextInt(SKIPPED_OF) > 0) "" else sequence(element.alternatives.drawn())
    }

    private fun rule(name: String): String {
        val body = lexicon.rules[name]?.let { parsed("($it)") }
        if (body == null || depth == MOST_RULES) return ""
        depth++
        return sequence(body).also { depth-- }
    }

    private fun value(slot: SlotElement, spec: SlotSpec): String {
        lexicon.lists[spec.list]?.let { entries -> return draw(entries.flatMap { it.synonyms }) }
        val own = said[slot.name].orEmpty()
        // "{title:event_noun}": what the examples say that starts so, or the word alone.
        slot.head?.let { head ->
            val word = rule(head)
            return draw(own.filter { it.startsWith("$word ") }.ifEmpty { listOf(word) })
        }
        return draw(if (own.isNotEmpty() && random.nextInt(SKIPPED_OF) > 0) own else samples(spec.type))
    }

    private fun samples(type: SlotType): List<String> = when (type) {
        SlotType.BOOLEAN -> ON_OFF.flatMap { lexicon.verbs[it]?.all.orEmpty() }
        SlotType.INTEGER -> SAMPLES.getValue(SlotType.NUMBER)
        else -> SAMPLES[type].orEmpty()
    }

    private fun draw(from: List<String>): String = if (from.isEmpty()) "" else from.drawn()

    private fun <T> List<T>.drawn(): T = this[random.nextInt(size)]

    private companion object {
        /** Tries for each request that is asked for: most of a tool that is said in few ways are requests we have. */
        const val TRIES = 20

        /** A part that can be left out is there one time of this many, and so is a value that is not of the examples. */
        const val SKIPPED_OF = 3

        /** A rule that refers to itself ends here. */
        const val MOST_RULES = 10

        val LONE_LETTER = Regex("(?<= |^)([בהוכלמש]) (?=[א-ת])")

        val ON_OFF = listOf("turn_on", "turn_off")

        /** Some of the ways to say a value of each type: enough to show what stands there. */
        val SAMPLES: Map<SlotType, List<String>> = mapOf(
            SlotType.TIME to "בשמונה|ב-7:30|בעשר בבוקר|בשש וחצי|בערב|ברבע לתשע|ב-18:00|בחמש",
            SlotType.DATETIME to
                "מחר בשמונה|בעוד שעה|היום בערב|ביום ראשון|מחר בבוקר|בעוד חצי שעה|ב-17:00|ביום חמישי בעשר",
            SlotType.DATE to "מחר|היום|יום ראשון|שבת|יום חמישי|15 בינואר|מחרתיים|כ״ה בכסלו",
            SlotType.DURATION to "5 דקות|חצי שעה|שעה|עשר דקות|20 דקות|שעתיים|רבע שעה|דקה וחצי",
            SlotType.NUMBER to "5|עשר|3|עשרים|12|שבע|50",
            SlotType.PERCENT to "50|שמונים|30|70 אחוז|עשרים אחוז",
            SlotType.PHONE to "050-1234567|03-1234567|0521234567",
            SlotType.WEEKDAYS to "ראשון|כל יום|ימי חול|שני ורביעי|שלישי",
            SlotType.CONTACT to "אמא|דוד|נועה כהן|אבא|יוסי|מיכל|סבתא|דני",
            SlotType.APP to "וויז|ווטסאפ|יוטיוב|כרום|מצלמה|ספוטיפיי",
            SlotType.PLACE to "תל אביב|בית|ירושלים|תחנת הרכבת|עבודה|חיפה",
            SlotType.EXPRESSION to "5 כפול 7|12 ועוד 8|שלוש חלקי ארבע|100 פחות 35",
            SlotType.TEXT to
                "חלב|לקנות לחם|לשלם חשבון חשמל|פגישה עם דני|עגבניות|להתקשר לבנק|ביצים|שיעור נהיגה|אני מאחר",
            SlotType.LIST to "קניות|משימות|סידורים|מתנות",
            SlotType.URL to "example.com|www.example.co.il",
        ).mapValues { (_, values) -> values.split('|') }
    }
}
