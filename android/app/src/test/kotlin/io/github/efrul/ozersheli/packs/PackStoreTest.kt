package io.github.efrul.ozersheli.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // No staging or backup folders are left behind.
        assertEquals(listOf("test.pack"), File(folder.root, "packs/imported").list()!!.toList())

        assertTrue(store.remove("test.pack"))
        assertTrue(store.installed().isEmpty())
        assertFalse(store.remove("../outside"))
    }

    @Test
    fun `never installs a pack with an invalid signature`() {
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
        assertTrue(store.installed().isEmpty())
    }
}
