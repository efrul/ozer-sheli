package io.github.efrul.ozersheli.skills

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Paths

/** schemas/ozer-pack.schema.json must describe the same keys as the loader's closed schema (PackSchema). */
class SchemaFileTest {
    private val schema: JsonObject by lazy {
        val dir =
            System.getProperty("ozer.schemas")?.let { Paths.get(it) }
                ?: generateSequence(Paths.get("").toAbsolutePath()) { it.parent }
                    .first { Files.exists(it.resolve("settings.gradle.kts")) }
                    .resolve("schemas")
        Json.parseToJsonElement(Files.readString(dir.resolve("ozer-pack.schema.json"))).jsonObject
    }

    private fun def(name: String): JsonObject =
        schema["\$defs"]!!.jsonObject[name]?.jsonObject ?: error("no \$defs.$name in the schema")

    @Test
    fun `header`() {
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema["\$schema"]!!.jsonPrimitive.content)
        assertEquals(
            "https://github.com/efrul/ozer-sheli/schemas/ozer-pack.schema.json",
            schema["\$id"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `objects have the same keys and required keys`() {
        for ((name, shape) in PackSchema.definitions) {
            val def = def(name)
            val properties = def["properties"]!!.jsonObject.keys
            assertEquals(shape.fields.keys, properties, "keys of \$defs.$name")
            val required = (def["required"] as? JsonArray)?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
            assertEquals(shape.fields.filterValues { it.required }.keys, required, "required keys of \$defs.$name")
            assertEquals("false", def["additionalProperties"]?.toString(), "\$defs.$name must be closed")
        }
    }

    @Test
    fun `identifier patterns match`() {
        fun pattern(name: String) = def(name)["pattern"]!!.jsonPrimitive.content
        assertEquals(PackPatterns.TOOL_ID.pattern, pattern("toolId"))
        assertEquals(PackPatterns.CATEGORY.pattern, pattern("category"))
        assertEquals(PackPatterns.NAME.pattern, pattern("name"))
        assertEquals(PackPatterns.TAG.pattern, pattern("tag"))
        assertEquals(PackPatterns.PERMISSION.pattern, pattern("permission"))
        assertEquals(PackPatterns.PACKAGE_NAME.pattern, pattern("packageName"))
        assertEquals(
            PackPatterns.PACK_ID.pattern,
            def("pack")["properties"]!!.jsonObject["id"]!!.jsonObject["pattern"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `enums match the model`() {
        fun values(def: String, property: String) =
            def(def)["properties"]!!.jsonObject[property]!!.jsonObject["enum"]!!.let {
                it as JsonArray
            }.map { it.jsonPrimitive.content }
        assertEquals(ParamType.entries.map { it.key }, values("param", "type"))
        assertEquals(ValueType.entries.map { it.key }, values("returnField", "type"))
        assertEquals(ToolKind.entries.map { it.key }, values("tool", "kind"))
        assertEquals(ConfirmPolicy.entries.map { it.key }, values("tool", "confirm"))
        assertEquals(ExtraType.entries.map { it.key }, def("extraObject")["properties"]!!.jsonObject.keys.toList())
    }

    @Test
    fun `fixture packs validate against the schema keys`() {
        // The JSON form of a real pack only uses keys the schema knows (a cheap structural check without a validator).
        val pack = Json.parseToJsonElement(TestEnv.notesPack().canonicalJson!!).jsonObject
        val unknown = pack.keys - def("pack")["properties"]!!.jsonObject.keys
        assertTrue(unknown.all { it.startsWith("x-") }, unknown.toString())
    }
}
