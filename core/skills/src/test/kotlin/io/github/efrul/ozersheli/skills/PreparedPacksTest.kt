package io.github.efrul.ozersheli.skills

import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PreparedPacksTest {
    @Test
    fun `a prepared pack is the pack its source loads, in the same order`() {
        val source = TestEnv.notesPack().pack
        val prepared = PreparedPacks.read(PreparedPacks.prepare(TestEnv.text("packs/test.notes/pack.yaml")))
        assertEquals(source, prepared)
        // Two equal maps may still have their keys in another order.
        assertEquals(source.toString(), prepared.toString())
    }

    @Test
    fun `params keep their order, which the canonical JSON of an archive does not`() {
        val yaml = pack(params = "{ text: { type: text }, color: { type: text } }")
        val prepared = PreparedPacks.read(PreparedPacks.prepare(yaml))
        assertEquals(listOf("text", "color"), prepared.tools.single().params.keys.toList())
        val canonical = PackLoader.parsePack(PackLoader.parsePack(yaml).canonicalJson!!, json = true).pack!!
        assertEquals(listOf("color", "text"), canonical.tools.single().params.keys.toList())
    }

    @Test
    fun `a pack that does not load says where the problem is`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            PreparedPacks.prepare(pack(params = "{ text: { type: 7 } }"))
        }
        assertTrue(error.message!!.contains("$.tools[0].params.text.type"), error.message)
    }

    @Test
    fun `YAML is no prepared pack`() {
        val yaml = TestEnv.text("packs/test.notes/pack.yaml")
        assertThrows(SerializationException::class.java) { PreparedPacks.read(yaml) }
    }

    private fun pack(params: String) = """
        format: ozer-pack/1
        id: test.order
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "סדר" }
        tools:
          - id: test.order.tool
            name: { he: "סדר" }
            params: $params
            run: { builtin: test.echo }
    """.trimIndent()
}
