package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/**
 * `app.maps` keeps the parking spot and named places as notes, and opens the text of a note as a point on the map. This
 * runs the pack itself with notes in memory: what was saved is what is opened, and a note that is not a point is not.
 */
class MapsPackTest {
    private var here = "31.77421" to "35.21763"

    /** The latest first, as the app returns them. */
    private val notes = mutableListOf<String>()

    private val builtins = listOf(
        FakeBuiltin("location.here") {
            BuiltinResult(data = mapOf("lat" to here.first, "lon" to here.second, "text" to "המיקום: ירושלים."))
        },
        FakeBuiltin("notes.create") { args ->
            notes.add(0, args["text"] as String)
            BuiltinResult()
        },
        // Like the app: the query as it is, then all of its words in any order.
        FakeBuiltin("notes.search") { args ->
            val query = args["query"] as String
            val words = query.split(Regex("[^\\p{L}\\d]+")).filter { it.isNotEmpty() }
            val found = notes.filter { query in it }.ifEmpty { notes.filter { note -> words.all { it in note } } }
            val items = found.map { mapOf("title" to "", "text" to it) }
            BuiltinResult(data = mapOf("count" to found.size, "items" to items))
        },
    ).associateBy { it.id }

    private val launcher = RecordingLauncher()

    private fun invoker(vararg apps: String) = ToolInvoker(
        registry = SkillRegistry.build(
            listOf("app.maps", "core.notes").map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
        ),
        builtins = builtins,
        launcher = launcher,
        capabilities = Apps(apps.toSet()),
    )

    private suspend fun ToolInvoker.run(tool: String, vararg args: Pair<String, Any?>) =
        invoke(tool, args.toMap(), BuiltinContext(EngineFixtures.NOW))

    @Test
    fun `the parking spot that was saved last is the one that is opened`() = runTest {
        val maps = invoker(ORGANIC, GOOGLE)
        assertTrue(maps.run("parking.save").ok)
        here = "32.08530" to "34.78180"
        assertTrue(maps.run("parking.save").ok)
        assertTrue(maps.run("place.save", "name" to "המעיין").ok)
        assertTrue(maps.run("parking.find").ok)
        val opened = launcher.launched.single()
        assertEquals("geo:0,0?q=32.08530,34.78180(מיקום החניה)", opened.data)
        assertEquals(ORGANIC, opened.packageName)
    }

    @Test
    fun `a place is found by its name`() = runTest {
        val maps = invoker(ORGANIC)
        maps.run("place.save", "name" to "המעיין")
        here = "29.55805" to "34.94821"
        maps.run("place.save", "name" to "החוף")
        assertTrue(maps.run("place.find", "name" to "המעיין").ok)
        assertEquals("geo:0,0?q=31.77421,35.21763(מקום: המעיין)", launcher.launched.single().data)
        assertFalse(maps.run("place.find", "name" to "הבריכה").ok)
    }

    @Test
    fun `without Organic Maps the point goes to Google Maps, encoded`() = runTest {
        val maps = invoker(GOOGLE)
        maps.run("place.save", "name" to "A")
        assertTrue(maps.run("place.find", "name" to "A").ok)
        val opened = launcher.launched.single()
        assertEquals("geo:0,0?q=31.77421%2C35.21763%28%D7%9E%D7%A7%D7%95%D7%9D%3A%20A%29", opened.data)
        assertEquals(GOOGLE, opened.packageName)
    }

    @Test
    fun `another note about parking is not opened as a point`() = runTest {
        notes += "מיקום החניה: קומה מינוס שתיים"
        assertFalse(invoker(ORGANIC, GOOGLE).run("parking.find").ok)
        assertTrue(launcher.launched.isEmpty())
    }

    private companion object {
        const val ORGANIC = "app.organicmaps"
        const val GOOGLE = "com.google.android.apps.maps"
    }
}
