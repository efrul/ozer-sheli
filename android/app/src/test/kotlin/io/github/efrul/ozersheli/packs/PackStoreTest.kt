package io.github.efrul.ozersheli.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PackStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val keys = TestKeys.generate()

    private fun manifest(version: String) =
        """{"format":"ozer-pack/1","id":"test.pack","version":"$version","name":{"he":"בדיקה"},"tools":[{"id":"t.one"}]}"""
            .toByteArray()

    private fun candidate(
        version: String,
        signed: Boolean,
        verifier: PackVerifier = PackVerifier(TestKeys.raw(keys)),
    ): PackCandidate {
        val json = manifest(version)
        val summary = PackReader.summarize(
            kotlinx.serialization.json.Json.parseToJsonElement(
                json.decodeToString(),
            ) as kotlinx.serialization.json.JsonObject,
        )
        val signature = if (signed) TestKeys.sign(keys, json) else null
        return PackCandidate(summary, PackFormat.OZPACK, json, signature, verifier.check(json, signature))
    }

    @Test
    fun `installs, replaces and removes imported packs`() {
        val store = PackStore(File(folder.root, "packs/imported"))
        val first = store.install(candidate("1.0.0", signed = true), now = 1L)
        assertEquals(PackTrust.OFFICIAL, first.trust)
        assertEquals(listOf("test.pack"), store.installed().map { it.id })
        assertEquals("pack.json", store.manifests().single().name)
        assertTrue(File(store.manifests().single().parentFile, "SIGNATURE").isFile)

        val second = store.install(candidate("1.1.0", signed = false), now = 2L)
        assertEquals(PackTrust.IMPORTED, second.trust)
        assertEquals(SignatureStatus.UNSIGNED, second.signature)
        assertEquals("1.1.0", store.find("test.pack")?.version)
        assertEquals(1, store.installed().size)
        assertFalse(File(store.manifests().single().parentFile, "SIGNATURE").exists())
        // No staging or backup folders are left behind; the replaced version is kept for a rollback.
        assertEquals(setOf("test.pack", ".previous"), File(folder.root, "packs/imported").list()!!.toSet())
        assertEquals("1.0.0", store.previous("test.pack")?.version)

        assertTrue(store.remove("test.pack"))
        assertTrue(store.installed().isEmpty())
        assertNull("removing a pack also drops the version kept for it", store.previous("test.pack"))
        assertFalse(store.remove("../outside"))
    }

    @Test
    fun `keeps one previous version and rolls back to it`() {
        val store = PackStore(File(folder.root, "packs/imported"))
        assertNull(store.rollback("test.pack", now = 1L))
        store.install(candidate("1.0.0", signed = true), now = 1L)
        assertNull("a first install replaces nothing", store.previous("test.pack"))

        store.install(candidate("1.1.0", signed = true), now = 2L)
        store.install(candidate("1.1.0", signed = false), now = 3L)
        assertEquals("reinstalling the same version keeps the older one", "1.0.0", store.previous("test.pack")?.version)
        store.install(candidate("1.2.0", signed = true), now = 4L)
        assertEquals("1.1.0", store.previous("test.pack")?.version)
        assertEquals("1.2.0", store.find("test.pack")?.version)
        assertEquals("pack.json", store.manifest("test.pack")?.name)

        assertEquals("1.1.0", store.rollback("test.pack", now = 5L)?.version)
        assertEquals("1.1.0", store.find("test.pack")?.version)
        assertNull("one level only", store.previous("test.pack"))
        assertNull(store.rollback("test.pack", now = 6L))
        assertEquals(setOf("test.pack", ".previous"), File(folder.root, "packs/imported").list()!!.toSet())
        assertTrue(File(folder.root, "packs/imported/.previous").list()!!.isEmpty())
        assertNull(store.previous("../outside"))
    }

    @Test
    fun `never installs a pack with an invalid signature, or an unsigned core pack`() {
        val store = PackStore(folder.root)
        val json = manifest("1.0.0")
        val invalid = candidate("1.0.0", signed = false).let {
            PackCandidate(
                it.summary,
                it.format,
                json,
                TestKeys.sign(TestKeys.generate(), json),
                SignatureStatus.INVALID,
            )
        }
        assertThrows(IllegalStateException::class.java) { store.install(invalid, now = 1L) }
        val core = candidate("1.0.0", signed = false).let {
            PackCandidate(it.summary.copy(id = "core.pack"), it.format, json, null, SignatureStatus.UNSIGNED)
        }
        assertThrows("a core id without the project's signature", IllegalStateException::class.java) {
            store.install(core, now = 1L)
        }
        assertTrue(store.installed().isEmpty())
    }
}
