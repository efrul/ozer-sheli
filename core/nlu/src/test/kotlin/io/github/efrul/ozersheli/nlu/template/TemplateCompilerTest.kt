package io.github.efrul.ozersheli.nlu.template

import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.VerbForms
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class TemplateCompilerTest {
    private val lexicon = Lexicon(
        verbs = mapOf(
            "remind" to VerbForms(fut = listOf("תזכיר", "תזכירי"), imp = listOf("הזכר"), inf = listOf("להזכיר")),
        ),
        rules = mapOf(
            "me" to "(לי|לנו)",
            "loop" to "<loop2>",
            "loop2" to "(א|<loop>)",
            "broken" to "(א|ב",
            "torch_word" to "(פנס|הפנס)",
            "meeting" to "(פגישה|(ישיבה|ישיבת))",
            "phrase" to "(פגישה|יום הולדת שמח)",
        ),
    )
    private val intent = IntentSpec(
        "test.tool",
        sentences = emptyList(),
        slots = mapOf(
            "text" to SlotSpec(SlotType.TEXT),
            "time" to SlotSpec(SlotType.TIME),
            "contact" to SlotSpec(SlotType.CONTACT),
            "state" to SlotSpec(SlotType.BOOLEAN),
        ),
    )
    private val compiler = TemplateCompiler(lexicon) { spec ->
        if (spec.type == SlotType.BOOLEAN) setOf("תדליק", "תכבה") else emptySet()
    }

    private fun compile(t: String) = compiler.compile(t, intent)

    private fun kinds(t: String) = compile(t).nodes.map { it.toString() }

    @Test
    fun `compiles words, groups, optionals, slots, verbs and rules`() {
        val t = compile("~remind [<me>] {time} [ש]{text}")
        assertEquals(NodeKind.START, t.start.kind)
        assertEquals(NodeKind.END, t.nodes[t.endId].kind)
        assertTrue(t.literalKeys.containsAll(listOf("תזכיר", "תזכירי", "הזכר", "להזכיר", "לי", "לנו")))
        assertTrue(t.nodes.any { it.kind == NodeKind.SLOT && it.slotName == "time" })
        val proclitic = t.nodes.single { it.kind == NodeKind.PROCLITIC }
        assertEquals("ש", proclitic.stack)
        assertTrue(proclitic.beforeSlot)
        assertEquals(setOf("תזכיר", "תזכירי", "הזכר", "להזכיר"), t.anchors - setOf("לי", "לנו"))
        assertFalse(t.alwaysCandidate)
    }

    @Test
    fun `a proclitic glued to a slot or written alone becomes a proclitic node`() {
        assertTrue("ל+" in kinds("~remind ל{contact}"))
        assertTrue("ל+" in kinds("~remind ל {contact}"))
        assertTrue("ב+" in kinds("~remind ב-{time}"))
    }

    @Test
    fun `marks the slot and the words of a rule that must be said`() {
        val marked = compile("~remind [<me>] <torch_word!> {text} {contact!}").nodes.filter { it.said }
        assertEquals(listOf(setOf("פנס", "הפנס")), marked.filter { it.kind == NodeKind.WORDS }.map { it.keys })
        assertEquals(listOf("contact"), marked.filter { it.kind == NodeKind.SLOT }.map { it.slotName })
        assertEquals(2, marked.size)
    }

    @Test
    fun `alternatives of single words become one node`() {
        val words = compile("(תדליק|תפעיל|הדלק) <torch_word>").nodes.filter { it.kind == NodeKind.WORDS }
        assertEquals(2, words.size)
        assertEquals(setOf("תדליק", "תפעיל", "הדלק"), words[0].keys)
    }

    @Test
    fun `templates hold the words they have in common once`() {
        val words = TemplateCompiler.Words()
        val (first, second) = listOf("~remind (תדליק|הדלק) {text}", "[תדליק|הדלק] {time} ~remind").map { template ->
            // Each lexicon has its own compiler, and they share the words.
            TemplateCompiler(lexicon, words).compile(template, intent).nodes.filter { it.kind == NodeKind.WORDS }
        }
        for (keys in listOf(setOf("תדליק", "הדלק"), setOf("תזכיר", "תזכירי", "הזכר", "להזכיר"))) {
            assertSame(first.single { it.keys == keys }.keys, second.single { it.keys == keys }.keys)
            assertSame(first.single { it.keys == keys }.skeletons, second.single { it.keys == keys }.skeletons)
        }
    }

    @Test
    fun `a word glued to a group is concatenated as in hassil`() {
        val keys = compile("תזכור(ת|ות) {text}").literalKeys
        assertTrue("תזכורת" in keys && "תזכורות" in keys, "$keys")
        assertEquals(setOf("שעונ", "שעונימ"), compile("שעון[ים] {text}").literalKeys)
    }

    @Test
    fun `templates of typed slots only are anchored by slot words or always tried`() {
        val state = compile("{state} [את] [<torch_word>]")
        assertTrue("תדליק" in state.anchors, "${state.anchors}")
        assertFalse(state.alwaysCandidate)
        assertEquals(setOf("פנס", "הפנס"), compile("{state} [את] <torch_word>").anchors)
        assertTrue(compile("{time}").alwaysCandidate)
    }

    @Test
    fun `a text that starts with given words is one node, and its words anchor the template`() {
        val t = compile("~remind [לי] {text:meeting} {time}")
        val node = t.nodes.single { it.slotName == "text" }
        assertEquals(NodeKind.SLOT, node.kind)
        assertEquals(setOf("פגישה", "ישיבה", "ישיבת"), node.keys)
        assertTrue(t.anchors.containsAll(node.keys))
        // Alone it is anchored too: it needs its word.
        assertFalse(compile("{text:meeting} {time}").alwaysCandidate)
        assertEquals(emptySet<String>(), compile("~remind {text}").nodes.single { it.kind == NodeKind.SLOT }.keys)
    }

    @Test
    fun `function words do not anchor when other words exist`() {
        val t = compile("~remind [לי] את {text}")
        assertFalse("את" in t.anchors)
        assertTrue("את" in compile("את {text}").anchors)
    }

    @Test
    fun `a function word anchors a template whose other words are all optional`() {
        // Without "את" the template was a candidate only for requests that said the optional "פנס".
        val t = compile("{state} את {time} [<torch_word>]")
        assertTrue("את" in t.anchors, "${t.anchors}")
        assertTrue("פנס" in t.anchors, "${t.anchors}")
        // A required word that is not a function word is enough.
        assertFalse("את" in compile("{state} את <torch_word> [{time}]").anchors)
        assertFalse("את" in compile("{state} (את|עם) <torch_word>").anchors)
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(
        delimiterString = " => ",
        quoteCharacter = '"',
        value = [
            "תפתח (את|הזה => '(' is never closed",
            "תפתח [את => '[' is never closed",
            "תפתח את) => unexpected ')'",
            "תפתח () => empty group",
            "תפתח {app => '{' is never closed",
            "תפתח {} => empty slot name",
            "תפתח {!} => empty slot name",
            "תפתח <!> => empty rule name",
            "תפתח {a b} => invalid slot name",
            "תפתח {:meeting} => empty slot name",
            "תפתח {text:} => invalid rule",
            "תפתח {text:a:b} => invalid rule",
            "~ פנס => '~' must be followed by a verb name",
            "תפתח (את] => expected ')' but found ']'",
        ],
    )
    fun `reports syntax errors with their position`(template: String, reason: String) {
        val e = assertThrows<TemplateSyntaxException> { compile(template) }
        assertTrue(e.reason.contains(reason), "\"${e.reason}\" should contain \"$reason\"")
        assertEquals(template, e.template)
        assertTrue(e.position >= 0, "position ${e.position}")
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = [
            "תפתח {app}|unknown slot {app}",
            "~unknown {text}|unknown verb ~unknown",
            "<nope> {text}|unknown rule <nope>",
            "<loop> {text}|refers to itself",
            "<broken> {text}|rule <broken> is invalid",
            "תפתח {text:nope}|unknown rule <nope>",
            "תפתח {text:phrase}|has more than one or two words",
            "תפתח {contact:meeting}|only a text or a place starts with given words",
        ],
    )
    fun `reports semantic errors with the tool id`(template: String, reason: String) {
        val e = assertThrows<TemplateSyntaxException> { compile(template) }
        assertTrue(e.reason.contains(reason), "\"${e.reason}\" should contain \"$reason\"")
        assertEquals("test.tool", e.toolId)
        assertTrue(e.message!!.contains(template))
    }

    @Test
    fun `an empty template is an error`() {
        assertEquals("template has no words or slots", assertThrows<TemplateSyntaxException> { compile("  ") }.reason)
    }

    @Test
    fun `knows what is outside every optional part`() {
        val nodes = compiler.compile("[~remind [<me>]] (שעון|פעמון <torch_word>) [ל]{time} [{text}]", intent).nodes

        fun needed(kind: NodeKind) = nodes.filter { it.kind == kind }.map { it.toString() to it.needed }

        fun words(vararg words: String) = words.joinToString("|", "(", ")") { HebrewNormalizer.key(it) }
        assertEquals(
            listOf(
                words("תזכיר", "תזכירי", "הזכר", "להזכיר") to false,
                words("לי", "לנו") to false,
                words("שעון") to true,
                words("פעמון") to true,
                words("פנס", "הפנס") to true,
            ),
            needed(NodeKind.WORDS),
        )
        assertEquals(listOf("ל+" to false), needed(NodeKind.PROCLITIC))
        assertEquals(listOf("{time}" to true, "{text}" to false), needed(NodeKind.SLOT))
    }

    /** What the places of [template] are in it, by the names of their slots, and which מ is read only when it is said. */
    private fun roles(template: String): Pair<List<Pair<String?, PlaceRole?>>, List<Boolean>> {
        val place = SlotSpec(SlotType.PLACE, required = true)
        val trip = intent.copy(
            slots = mapOf(
                "from" to place,
                "to" to place,
                "start" to place.copy(required = false),
                "home" to SlotSpec(SlotType.ENUM, list = "saved"),
                "mode" to SlotSpec(SlotType.ENUM, list = "modes"),
            ),
        )
        val words = mapOf("saved" to setOf("הביתה", "לעבודה"), "modes" to setOf("ברגל", "ברכב"))
        val nodes = TemplateCompiler(lexicon) { words[it.list].orEmpty() }.compile(template, trip).nodes
        return nodes.filter { it.kind == NodeKind.SLOT }.map { it.slotName to it.role } to
            nodes.filter { it.stack == "מ" }.map { it.said }
    }

    @Test
    fun `knows where a trip starts and where it goes by the letters before the places`() {
        assertEquals(listOf("to" to PlaceRole.PLACE), roles("אוטובוס ל{to}").first)
        assertEquals(listOf("from" to PlaceRole.START), roles("אוטובוס מ{from}").first)
        assertEquals(
            listOf("from" to PlaceRole.START, "to" to PlaceRole.PLACE),
            roles("אוטובוס מ{from} (ל|אל ){to}").first,
        )
        assertEquals(
            listOf("to" to PlaceRole.PLACE, "from" to PlaceRole.START_AFTER_DESTINATION),
            roles("אוטובוס ל{to} מ{from}").first,
        )
        // Each order has its own two slots.
        assertEquals(
            setOf(
                "from" to PlaceRole.START,
                "to" to PlaceRole.PLACE,
                "from" to PlaceRole.START_AFTER_DESTINATION,
            ),
            roles("אוטובוס (מ{from} ל{to}|ל{to} מ{from})").first.toSet(),
        )
    }

    @Test
    fun `a list with home in it is a place too, and any other list is not`() {
        assertEquals(
            listOf("home" to PlaceRole.PLACE, "from" to PlaceRole.START_AFTER_DESTINATION),
            roles("אוטובוס {home} מ{from}").first,
        )
        assertEquals(listOf("mode" to null, "from" to PlaceRole.START), roles("איך {mode} מ{from}").first)
        // Its values are known, so after a מ they need no more telling.
        assertEquals(listOf("home" to null, "to" to PlaceRole.PLACE), roles("אוטובוס מ{home} ל{to}").first)
    }

    @Test
    fun `the letter before a start is read as said when the tool can do without the start`() {
        assertEquals(listOf(true), roles("אוטובוס [מ{start}] {home}").second)
        assertEquals(listOf(false), roles("אוטובוס מ{from} ל{to}").second)
    }
}
