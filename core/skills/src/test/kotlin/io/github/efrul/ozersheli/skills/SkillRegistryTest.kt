package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.VerbForms
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SkillRegistryTest {
    private val notes = TestEnv.notesPack().pack!!

    private fun pack(
        id: String,
        toolId: String,
        overrides: List<String> = emptyList(),
        category: String = "tools",
    ): Pack = Pack(
        id = id,
        version = "1.0.0",
        engine = ">=0.1.0",
        name = LocalizedText("א"),
        category = category,
        overrides = overrides,
        tools = listOf(
            Tool(
                id = toolId,
                name = LocalizedText(id),
                run = RunSpec(builtin = "test.echo"),
                sentences = Sentences(listOf("תגיד $id")),
            ),
        ),
    )

    @Test
    fun `intent specs carry the pack lexicon`() {
        val registry = SkillRegistry.build(
            listOf(InstalledPack(notes)),
            TestEnv.categories,
            builtins = TestEnv.builtins,
        )
        val specs = registry.intentSpecs().associateBy { it.toolId }
        assertEquals(setOf("test.notes.create", "test.notes.count"), specs.keys)
        val create = specs.getValue("test.notes.create")
        assertEquals(IntentKind.ACTION, create.kind)
        assertEquals(2, create.priority)
        assertEquals(SlotType.ENUM, create.slots.getValue("color").type)
        assertEquals("color", create.slots.getValue("color").list)
        assertTrue(create.slots.getValue("text").required)
        assertEquals(IntentKind.QUERY, specs.getValue("test.notes.count").kind)
        // One instance per pack, so the recognizer can scope fillers to the pack's tools.
        assertSame(create.lexicon, specs.getValue("test.notes.count").lexicon)
        assertSame(registry.packLexicon("test.notes"), create.lexicon)
    }

    @Test
    fun `a value without a question or a default is one the request has to say`() {
        val tool = pack("test.trips", "test.trips.home").tools.single().copy(
            params = mapOf(
                "to" to ParamSpec(ParamType.PLACE, required = true, ask = LocalizedText("לאן?")),
                "when" to ParamSpec(ParamType.DATETIME, required = true, default = JsonPrimitive("now")),
                "home" to ParamSpec(ParamType.PLACE, required = true),
            ),
        )
        val registry = SkillRegistry.build(
            listOf(InstalledPack(pack("test.trips", "test.trips.home").copy(tools = listOf(tool)))),
            TestEnv.categories,
            builtins = TestEnv.builtins,
        )
        val slots = registry.intentSpecs().single().slots
        assertEquals(mapOf("to" to true, "when" to true, "home" to false), slots.mapValues { it.value.asked })
    }

    @Test
    fun `pack lexicons apply only to their own pack`() {
        val global =
            Lexicon(verbs = mapOf("write" to VerbForms(fut = listOf("תכתוב"))), rules = mapOf("please" to "[בבקשה]"))
        val registry = SkillRegistry.build(listOf(InstalledPack(notes)), globalLexicon = global)
        assertEquals(global, registry.globalLexicon)

        val own = registry.packLexicon("test.notes")
        assertEquals(listOf("תרשום", "תרשמי", "תרשמו"), own.verbs.getValue("write").fut)
        assertEquals("(פתק|הערה)", own.rules["note_word"])
        assertTrue("בבקשה" in own.fillers)
        val colors = listOf(ListEntry("red", listOf("אדום", "אדומה")), ListEntry("blue", listOf("כחול", "כחולה")))
        assertEquals(colors, own.lists["color"])

        val seen = registry.lexiconFor("test.notes")
        assertEquals(listOf("תכתוב", "תרשום", "תרשמי", "תרשמו"), seen.verbs.getValue("write").fut)
        assertEquals("[בבקשה]", seen.rules["please"])
        assertEquals(seen, registry.lexiconForTool("test.notes.count"))
        assertEquals(colors, registry.listEntries("test.notes.create", "color"))
        assertEquals(global, registry.lexiconForTool("test.echo"))
    }

    @Test
    fun `the names the device knows are items of the lists that ask for them`() {
        val places = pack("test.places", "test.places.go").copy(
            lists = mapOf(
                "place" to listOf(
                    ListItem("home", listOf("הביתה", "לדירה")),
                    ListItem(he = listOf("ל{name}", "אל {name}"), known = KnownKind.PLACES),
                    ListItem("work", listOf("לעבודה")),
                ),
                "other" to listOf(ListItem("a", listOf("לדירה"))),
            ),
        )
        fun entries(vararg names: Pair<String, String>, list: String = "place"): List<ListEntry> = SkillRegistry.build(
            listOf(InstalledPack(places)),
            names = mapOf(KnownKind.PLACES to names.map { (id, name) -> KnownName(id, name) }),
        ).packLexicon("test.places").lists.getValue(list)

        val home = ListEntry("home", listOf("הביתה", "לדירה"))
        val work = ListEntry("work", listOf("לעבודה"))
        assertEquals(listOf(home, work), entries())
        assertEquals(
            listOf(home, ListEntry("1", listOf("לסבתא", "אל סבתא")), work),
            entries("1" to "סבתא"),
        )
        // ל takes the article with it, but not every ה is one; a name in other letters may come after a hyphen.
        assertEquals(listOf("לסופר", "להסופר", "אל הסופר"), entries("1" to "הסופר")[1].synonyms)
        assertEquals(listOf("ל-IKEA", "לIKEA", "אל IKEA"), entries("1" to "IKEA")[1].synonyms)
        // What the user calls a place is that place, and no longer another name of home; only in that list.
        assertEquals(
            listOf(home.copy(synonyms = listOf("הביתה")), ListEntry("1", listOf("לדירה", "אל דירה")), work),
            entries("1" to "דירה"),
        )
        assertEquals(listOf(ListEntry("a", listOf("לדירה"))), entries("1" to "דירה", list = "other"))
    }

    @Test
    fun `the words of the names are known beside the global ones`() {
        val global = Lexicon(lists = mapOf("days" to listOf(ListEntry("sun", listOf("ראשון")))))
        fun lists(names: List<KnownName>) =
            SkillRegistry.build(emptyList(), globalLexicon = global, names = mapOf(KnownKind.PLACES to names))
                .globalLexicon.lists

        assertEquals(global.lists, lists(emptyList()))
        // "סטודיו" is a word by itself in "לסטודיו גבעון".
        val studio = ListEntry("1", listOf("הסטודיו", "סטודיו"))
        assertEquals(global.lists + ("known/places" to listOf(studio)), lists(listOf(KnownName("1", "הסטודיו"))))
    }

    @Test
    fun `two packs may define the same rule, and a pack rule extends a global one`() {
        fun withRule(id: String, body: String): Pack {
            val lexicon = buildJsonObject {
                putJsonObject("he") { putJsonObject("rules") { put("thing", body) } }
            }
            return pack(id, "$id.say").copy(lexicon = lexicon)
        }
        val global = Lexicon(rules = mapOf("thing" to "(חפץ|דבר)"))
        val registry = SkillRegistry.build(
            listOf(InstalledPack(withRule("test.a", "כוס")), InstalledPack(withRule("test.b", "(צלחת|קערה)"))),
            globalLexicon = global,
        )
        assertTrue(registry.issues.isEmpty())
        assertEquals("כוס", registry.packLexicon("test.a").rules["thing"])
        assertEquals("(צלחת|קערה)", registry.packLexicon("test.b").rules["thing"])
        assertEquals("((חפץ|דבר)|כוס)", registry.lexiconFor("test.a").rules["thing"])
        assertEquals("((חפץ|דבר)|(צלחת|קערה))", registry.lexiconForTool("test.b.say").rules["thing"])
        assertEquals("(חפץ|דבר)", registry.globalLexicon.rules["thing"])
    }

    @Test
    fun `imported packs cannot use reserved ids`() {
        val core = pack("core.fake", "core.fake.say")
        val registry = SkillRegistry.build(
            listOf(InstalledPack(core, PackSource.IMPORTED), InstalledPack(pack("test.a", "test.a.say"))),
        )
        assertNull(registry.tool("core.fake.say"))
        assertNull(registry.pack("core.fake"))
        assertEquals(listOf("pack-id"), registry.issues.map { it.rule })
        assertNotNull(SkillRegistry.build(listOf(InstalledPack(core))).tool("core.fake.say"))
    }

    @Test
    fun `builtins are callable as tools unless a pack defines the id`() {
        val registry = SkillRegistry.build(listOf(InstalledPack(notes)), builtins = TestEnv.builtins)
        val echo = registry.tool("test.echo")!!
        assertTrue(echo.isImplicitBuiltin)
        assertEquals("test.echo", echo.tool.run.builtin)
        assertEquals(TestEnv.builtins["test.echo"], echo.builtin)
        assertEquals(TestEnv.builtins["notes.create"], registry.tool("test.notes.create")!!.builtin)
        // Implicit builtins have no sentences, so the recognizer never sees them.
        assertTrue(registry.intentSpecs().none { it.toolId == "test.echo" })

        val sms = pack("test.sms", "sms.send").let {
            it.copy(tools = listOf(it.tools[0].copy(run = RunSpec(builtin = "sms.send"))))
        }
        val withPack = SkillRegistry.build(listOf(InstalledPack(sms)), builtins = TestEnv.builtins)
        assertFalse(withPack.tool("sms.send")!!.isImplicitBuiltin)
        assertEquals("test.sms", withPack.tool("sms.send")!!.pack!!.id)
    }

    @Test
    fun `conflicts are resolved by overrides, then by source`() {
        val bundled = pack("test.a", "test.shared.say")
        val imported = pack("test.b", "test.shared.say")
        val bySource = SkillRegistry.build(
            listOf(InstalledPack(imported, PackSource.IMPORTED), InstalledPack(bundled, PackSource.BUNDLED)),
        )
        assertEquals("test.a", bySource.tool("test.shared.say")!!.pack!!.id)
        assertEquals(listOf("duplicate-tool"), bySource.issues.map { it.rule })

        val overriding = pack("test.b", "test.shared.say", overrides = listOf("test.shared.say"))
        val byOverride = SkillRegistry.build(
            listOf(InstalledPack(bundled), InstalledPack(overriding, PackSource.IMPORTED)),
        )
        assertEquals("test.b", byOverride.tool("test.shared.say")!!.pack!!.id)
        assertTrue(byOverride.issues.isEmpty())
        assertEquals(0, byOverride.intentSpecs().single().priority)
    }

    @Test
    fun `tools by category and tag`() {
        val alarms = pack("test.alarm", "test.alarm.set", category = "time/alarms")
        val time = pack("test.time", "test.time.now", category = "time")
        val registry = SkillRegistry.build(
            listOf(InstalledPack(notes), InstalledPack(alarms), InstalledPack(time)),
            TestEnv.categories,
        )
        assertEquals(listOf("test.time.now", "test.alarm.set"), registry.toolsInCategory("time").map { it.id })
        assertEquals(
            listOf("test.time.now"),
            registry.toolsInCategory("time", includeSubcategories = false).map {
                it.id
            },
        )
        assertEquals(
            listOf("test.notes.create", "test.notes.count"),
            registry.toolsInCategory("productivity").map {
                it.id
            },
        )
        assertEquals("productivity/notes", registry.tool("test.notes.count")!!.category)
        assertTrue(registry.toolsWithTag("notes").isEmpty())
    }

    @Test
    fun `loads a skills directory`() {
        val load =
            SkillRegistry.fromDirectory(
                TestEnv.resource("packs"),
                builtins = TestEnv.builtins,
                categoriesFile = TestEnv.resource("categories.yaml"),
            )
        assertEquals(listOf("test.notes"), load.packs.map { it.id })
        assertTrue(load.issues.isEmpty(), load.issues.toString())
        assertNotNull(load.registry.tool("test.notes.create"))
        assertTrue("productivity/notes" in load.registry.categories)
        assertNull(load.registry.tool("missing.tool"))
    }
}
