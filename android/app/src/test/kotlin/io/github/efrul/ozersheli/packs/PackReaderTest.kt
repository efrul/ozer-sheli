package io.github.efrul.ozersheli.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackReaderTest {
    private val keys = TestKeys.generate()
    private val withKey = PackReader(PackVerifier(TestKeys.raw(keys)))
    private val withoutKey = PackReader(PackVerifier(null))

    private val manifest = """
        {"format":"ozer-pack/1","id":"test.weather","version":"1.2.0","engine":">=0.1.0",
         "name":{"he":"מזג אוויר","en":"Weather"},"description":{"he":"תחזית בלי רשת."},"author":"someone",
         "permissions":["android.permission.ACCESS_COARSE_LOCATION"],"overrides":["core.web.search"],
         "tools":[
           {"id":"weather.today","name":{"he":"מזג האוויר היום"},"run":{"intent":{"action":"android.intent.action.VIEW"}}},
           {"id":"weather.note","name":{"he":"פתק מזג אוויר"},"run":{"builtin":"notes.create"}}
         ]}
    """.trimIndent().toByteArray()

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `an official ozpack is verified with the app's key`() {
        val pack = zip(
            "pack.yaml" to "ignored".toByteArray(),
            "pack.json" to manifest,
            "SIGNATURE" to TestKeys.sign(keys, manifest),
        )
        val candidate = withKey.read(pack)
        assertEquals(SignatureStatus.VERIFIED, candidate.status)
        assertEquals(PackFormat.OZPACK, candidate.format)
        assertTrue(candidate.installable)
        val summary = candidate.summary
        assertEquals("test.weather", summary.id)
        assertEquals("1.2.0", summary.version)
        assertEquals("מזג אוויר", summary.name)
        assertEquals(listOf("weather.today", "weather.note"), summary.tools.map { it.id })
        assertEquals(listOf("notes.create"), summary.builtins)
        assertEquals(1, summary.intentTools)
        assertEquals(listOf("android.permission.ACCESS_COARSE_LOCATION"), summary.permissions)
        assertEquals(listOf("core.web.search"), summary.overrides)
    }

    @Test
    fun `without the app's key a signed ozpack cannot be verified but can still be installed`() {
        val pack = zip("pack.json" to manifest, "SIGNATURE" to TestKeys.sign(keys, manifest))
        val candidate = withoutKey.read(pack)
        assertEquals(SignatureStatus.NO_KEY, candidate.status)
        assertTrue(candidate.installable)
    }

    @Test
    fun `a changed manifest or a foreign signature is invalid and not installable`() {
        val changed = manifest.toString(Charsets.UTF_8).replace("1.2.0", "1.2.1").toByteArray()
        val tampered = withKey.read(zip("pack.json" to changed, "SIGNATURE" to TestKeys.sign(keys, manifest)))
        assertEquals(SignatureStatus.INVALID, tampered.status)
        assertFalse(tampered.installable)

        val foreign = withKey.read(
            zip(
                "pack.json" to manifest,
                "SIGNATURE" to TestKeys.sign(TestKeys.generate(), manifest),
            ),
        )
        assertEquals(SignatureStatus.INVALID, foreign.status)
    }

    @Test
    fun `a core pack id needs a verified signature`() {
        val core = manifest.toString(Charsets.UTF_8).replace("test.weather", "core.weather").toByteArray()
        val signed = zip("pack.json" to core, "SIGNATURE" to TestKeys.sign(keys, core))
        assertTrue(withKey.read(signed).installable)
        for (candidate in listOf(withKey.read(core), withKey.read(zip("pack.json" to core)), withoutKey.read(signed))) {
            assertTrue(candidate.status.name, candidate.claimsReservedId)
            assertFalse(candidate.status.name, candidate.installable)
        }
        assertFalse("other ids need none", withKey.read(manifest).claimsReservedId)
    }

    @Test
    fun `an ozpack made from a folder and one without a signature are read too`() {
        val nested = withKey.read(
            zip(
                "test.weather/README.md" to "# readme".toByteArray(),
                "test.weather/pack.json" to manifest,
                "test.weather/SIGNATURE" to TestKeys.sign(keys, manifest),
            ),
        )
        assertEquals(SignatureStatus.VERIFIED, nested.status)

        val unsigned = withKey.read(zip("pack.json" to manifest))
        assertEquals(SignatureStatus.UNSIGNED, unsigned.status)
        assertNull(unsigned.signature)
    }

    @Test
    fun `bare pack json and pack yaml are imported unsigned`() {
        val json = withKey.read(manifest)
        assertEquals(PackFormat.JSON, json.format)
        assertEquals(SignatureStatus.UNSIGNED, json.status)

        val yaml = """
            format: ozer-pack/1
            id: test.hello
            version: 0.1.0
            engine: ">=0.1.0"
            name: { he: "שלום" }
            permissions: [android.permission.VIBRATE]
            tools:
              - id: hello.say
                name: { he: "להגיד שלום" }
                run: { builtin: notes.create }
        """.trimIndent().toByteArray()
        val candidate = withKey.read(yaml)
        assertEquals(PackFormat.YAML, candidate.format)
        assertEquals(SignatureStatus.UNSIGNED, candidate.status)
        assertEquals("test.hello", candidate.summary.id)
        assertEquals("שלום", candidate.summary.name)
        assertEquals(listOf("notes.create"), candidate.summary.builtins)
        assertEquals(listOf("android.permission.VIBRATE"), candidate.summary.permissions)
        assertEquals(emptyList<String>(), candidate.summary.queriedApps)
    }

    @Test
    fun `the review says which apps a pack reads data from`() {
        val yaml = """
            format: ozer-pack/1
            id: test.data
            version: 0.1.0
            engine: ">=0.3.0"
            name: { he: "נתונים" }
            tools:
              - id: data.info
                name: { he: "מידע" }
                requires: { apps: [com.example.data] }
                run: { builtin: app.query, args: { app: com.example.data, type: info } }
              - id: data.both
                name: { he: "שניהם" }
                requires: { apps: [com.example.data, com.example.more] }
                run:
                  steps:
                    - { call: app.query, as: a, args: { app: com.example.more, type: info } }
                    - { call: app.query, as: b, args: { app: com.example.data, type: info } }
              - id: data.steps
                name: { he: "צעדים" }
                run: { builtin: content.query, args: { uri: "content://com.example.steps/step" } }
              - id: data.screen
                name: { he: "מסך" }
                run: { intent: { action: com.example.data.SHOW, component: com.example.data/.ShowActivity } }
        """.trimIndent().toByteArray()
        val summary = withKey.read(yaml).summary
        assertEquals(listOf("com.example.data", "com.example.more"), summary.queriedApps)
        assertEquals(listOf("com.example.data"), summary.tools.first().queries)
        assertEquals(listOf("com.example.steps"), summary.providers)
        assertEquals(listOf("com.example.data/.ShowActivity"), summary.components)
        assertEquals(listOf("app.query", "content.query"), summary.builtins)
    }

    @Test
    fun `refuses files that are not packs, with a reason`() {
        fun reason(bytes: ByteArray) = assertThrows(PackImportException::class.java) { withKey.read(bytes) }.reason

        assertEquals(PackImportException.Reason.NOT_A_PACK, reason("just: [unclosed".toByteArray()))
        assertEquals(PackImportException.Reason.NOT_A_PACK, reason("[1, 2]".toByteArray()))
        assertEquals(PackImportException.Reason.NOT_A_PACK, reason(zip("README.md" to "no manifest".toByteArray())))
        assertEquals(
            PackImportException.Reason.BAD_MANIFEST,
            reason("""{"format":"ozer-model/1","id":"a.b"}""".toByteArray()),
        )
        // The id names a folder in the store, so anything path-like is refused.
        val traversal = manifest.toString(Charsets.UTF_8).replace("test.weather\"", "../../evil\"").toByteArray()
        assertEquals(PackImportException.Reason.BAD_MANIFEST, reason(traversal))
        val noTools = """{"format":"ozer-pack/1","id":"test.empty","version":"1.0.0","tools":[]}""".toByteArray()
        assertEquals(PackImportException.Reason.BAD_MANIFEST, reason(noTools))
        assertEquals(PackImportException.Reason.TOO_LARGE, reason(ByteArray(PackReader.MAX_FILE_BYTES + 1)))
    }

    @Test
    fun `tells what an opened or shared file is from its content, not its name`() {
        fun reason(bytes: ByteArray) = assertThrows(PackImportException::class.java) { withKey.read(bytes) }.reason

        // "Open with" and "share" hand over a content:// stream, often named "file" or "download" without extension.
        assertEquals(PackFormat.OZPACK, withKey.read(zip("weather/pack.json" to manifest)).format)
        assertEquals(PackFormat.JSON, withKey.read(manifest).format)
        val model = zip("manifest.json" to """{"format":"ozer-model/1"}""".toByteArray(), "model.onnx" to ByteArray(8))
        assertEquals(PackImportException.Reason.MODEL, reason(model))
        assertEquals(PackImportException.Reason.MODEL, reason(zip("he-small/manifest.json" to "{}".toByteArray())))
        assertEquals(PackImportException.Reason.NOT_A_PACK, reason(zip("photos/1.jpg" to ByteArray(16))))
        assertEquals(PackImportException.Reason.NOT_A_PACK, reason("%PDF-1.7\n%âãÏÓ".toByteArray()))
        // A pack and a model in one zip: the pack wins.
        val both = zip("manifest.json" to "{}".toByteArray(), "pack.json" to manifest)
        assertEquals(PackFormat.OZPACK, withKey.read(both).format)
    }
}
