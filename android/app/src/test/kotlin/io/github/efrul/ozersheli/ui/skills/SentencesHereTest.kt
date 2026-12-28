package io.github.efrul.ozersheli.ui.skills

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.PhoneThings
import io.github.efrul.ozersheli.assist.RequestThings
import io.github.efrul.ozersheli.assist.Thing
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.engine.CapabilityChecker
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.skills.Example
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.ui.skills.SentencesHere.Companion.renamed
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "מה אפשר לבקש" says only what this phone has (docs/design/screens.md §8), over the packs that the app carries. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class SentencesHereTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, databaseFactory = OzerDatabase::inMemory)
    private val packs = EngineFactory(app.assets, graph.packStore, NluConfig()) {
        KnownInExamples.things(mapOf(KnownKind.SHULS to listOf("היכל שלמה")))
    }.loadRegistry()
    private val registry = packs.registry
    private val plural = PluralSentences(registry)
    private val asked = SkillsCatalog.build(registry.packs, registry.categories, tester = null, plural)
        .skills.flatMap { it.allSentences }.map { it.toolId }

    /** A phone where every app is installed, or none. */
    private class Phone(private val everything: Boolean) :
        CapabilityChecker,
        IntentLauncher {
        override val sdkInt: Int = 36

        override fun isInstalled(packageName: String): Boolean = everything

        override fun hasPermission(permission: String): Boolean = true

        override fun handles(intent: ResolvedIntent): Boolean = everything

        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.NoHandler
    }

    private fun availability(everything: Boolean) =
        Phone(everything).let { Availability(registry, registry.builtins.keys, it, it) }

    /** Has only what [names] says, by those names. */
    private class Only(private val names: Map<Thing, String>) : PhoneThings {
        override suspend fun has(thing: Thing, said: String, within: String?): Boolean =
            names[thing]?.let { said.isBlank() || it == said } == true

        override suspend fun one(thing: Thing, within: String?): String? = names[thing]
    }

    private fun examples(toolId: String): List<Example> = registry.tool(toolId)!!.tool.examples
        .take(SkillsCatalog.EXAMPLES_PER_TOOL).map { it.copy(text = plural.of(it.text)) }

    private fun read(text: String, toolId: String, automations: List<String> = emptyList()) =
        packs.recognizer.recognize(
            text,
            RecognitionContext(
                PackTester.DEFAULT_NOW,
                kinds = setOf(IntentKind.ACTION, IntentKind.QUERY),
                apps = KnownInExamples.apps,
                known = KnownInExamples.known(
                    mapOf(
                        Known.AUTOMATIONS to automations,
                        Known.LISTS to listOf("מכולת"),
                        Known.CONTACTS to listOf("דני כהן"),
                    ),
                ),
            ),
        ).firstOrNull()?.takeIf { it.toolId == toolId && it.score >= NluConfig().suggestThreshold }

    /** Whether [param] says which app does it, and not only what the same app does. */
    private fun choosesApp(availability: Availability, tool: String, param: String): Boolean =
        registry.listEntries(tool, param).orEmpty().map { availability.packages(tool, param, it.id) }.distinct().size >
            1

    /**
     * A name that a sentence may be shown with is written in the example's `params`: that is how the app knows, without
     * reading the sentence again, what has to be here.
     */
    @Test
    fun `the examples that may be shown say in their params what they name`() {
        val everything = availability(everything = true)
        val all = RequestThings(registry, everything)
        val problems = asked.flatMap { tool ->
            examples(tool).mapNotNull { example ->
                val read = read(example.text, tool) ?: return@mapNotNull "$tool: \"${example.text}\" is not understood"
                val params = ParamValues.toJson(read.params)
                val named = all.of(tool, example.params).map { it.thing to it.said }
                val missing = all.of(tool, params).filter { it.param != null && it.thing to it.said !in named }
                val apps = params.filter { (name, _) -> name !in example.params && choosesApp(everything, tool, name) }
                (missing.map { it.param to it.said } + apps.toList()).takeIf { it.isNotEmpty() }
                    ?.let { "$tool: \"${example.text}\" $it" }
            }
        }
        assertEquals(problems.joinToString("\n"), emptyList<String>(), problems)
    }

    @Test
    fun `a phone that has nothing is offered nothing about what it does not have`() = runTest {
        val empty = SentencesHere(registry, availability(everything = true), Only(emptyMap()), emptyMap())
        val named = RequestThings(registry, availability(everything = true))
        val shown = asked.mapNotNull { tool -> empty.of(tool, examples(tool))?.let { tool to it } }.toMap()
        assertTrue("${shown.size} of ${asked.size}", shown.size > asked.size / 2)
        for ((tool, text) in shown) {
            val params = examples(tool).first { it.text == text }.params
            assertEquals("$tool: $text", emptyList<Any>(), named.of(tool, params))
        }
        for (tool in listOf(
            "phone.call",
            "lists.show",
            "lists.remove",
            "notes.search",
            "automations.run",
            "music.artist",
            "minyan.next",
        )) {
            assertNull(tool, shown[tool])
        }
        assertEquals("תריצו מאקרו", shown["macro.run"])
        // What makes the thing is offered: that is how there will be one.
        assertTrue(shown.keys.containsAll(listOf("lists.add", "notes.create", "reminders.create", "minyan.add")))
    }

    @Test
    fun `a name of this phone takes the place of one that is not here, and is still understood`() = runTest {
        val here = mapOf(
            Thing.CONTACT to "דני כהן",
            Thing.APP to "מחשבון",
            Thing.LIST to "מכולת",
            Thing.ITEM to "עגבניות",
            Thing.NOTE to "קוד לבניין",
            Thing.TITLE to "קוד לבניין",
            Thing.AUTOMATION to "לילה טוב",
            Thing.REMINDER to "לקחת תרופה",
            Thing.SHUL to "היכל שלמה",
            Thing.ARTIST to "שרית חדד",
        )
        val sentences = SentencesHere(registry, availability(everything = true), Only(here), emptyMap())
        val shown = asked.mapNotNull { tool -> sentences.of(tool, examples(tool))?.let { tool to it } }.toMap()
        assertEquals("תתקשרו לדני כהן", shown["phone.call"])
        assertEquals("מה ברשימת המכולת", shown["lists.show"])
        assertEquals("תפעילו את האוטומציה לילה טוב", shown["automations.run"])
        assertEquals("אילו פעולות יש למחשבון", shown["apps.actions"])
        assertEquals("שרית חדד", shown["music.artist"])
        assertTrue(shown["minyan.change"], "בהיכל שלמה" in shown["minyan.change"].orEmpty())
        val lost = shown.filter { (tool, text) -> read(text, tool, listOf("לילה טוב")) == null }
        assertEquals(lost.toString(), emptySet<String>(), lost.keys)
    }

    @Test
    fun `a tool that nothing here can run has no sentence`() = runTest {
        val all = mapOf(Thing.CONTACT to "דני", Thing.LIST to "קניות", Thing.APP to "וויז")
        val bare = SentencesHere(registry, availability(everything = false), Only(all), emptyMap())
        for (tool in listOf("macro.run", "whatsapp.send", "navigate.maps", "player.control")) {
            assertNull(tool, bare.of(tool, examples(tool)))
        }
        assertEquals("תתקשרו לדני", bare.of("phone.call", examples("phone.call")))
    }

    /** Waze keeps where home and work are; any other place has to be one of the saved ones. */
    @Test
    fun `a place is offered when it was saved, and home also when Waze knows where it is`() = runTest {
        val home = Example("תנווטו הביתה", mapOf("place" to JsonPrimitive("home")))
        val grandparents = Example("נווטו לסבא וסבתא", mapOf("place" to JsonPrimitive("סבא וסבתא")))
        fun here(names: Map<Thing, String>, app: String) = SentencesHere(
            registry,
            availability(everything = true),
            Only(names),
            mapOf("core.navigation/nav_app" to app),
        )
        assertEquals(home.text, here(emptyMap(), "waze").of("navigate.home", listOf(home)))
        assertNull("nobody said where", here(emptyMap(), "gmaps").of("navigate.home", listOf(home)))
        assertEquals(home.text, here(mapOf(Thing.PLACE to "home"), "gmaps").of("navigate.home", listOf(home)))
        assertNull("not one of theirs", here(emptyMap(), "waze").of("navigate.home", listOf(grandparents)))
        val gym = here(mapOf(Thing.PLACE to "חדר כושר"), "waze").of("navigate.home", listOf(grandparents))
        assertEquals("נווטו לחדר כושר", gym)
    }

    @Test
    fun `a new name keeps the letters before it`() {
        assertEquals("תתקשרו לדני", renamed("תתקשרו לאמא", "אמא", "דני"))
        assertEquals("תתקשרו ל-David", renamed("תתקשרו לאמא", "אמא", "David"))
        assertEquals("מה ברשימת המכולת", renamed("מה ברשימת הקניות", "קניות", "מכולת"))
        assertEquals("מה ברשימת דברים לטיול", renamed("מה ברשימת הקניות", "קניות", "דברים לטיול"))
        assertEquals("מה ברשימת הבית", renamed("מה ברשימת הקניות", "קניות", "הבית"))
        assertNull("a word inside another one", renamed("תפתחו את האוטומציה", "אוטו", "רכב"))
    }
}
