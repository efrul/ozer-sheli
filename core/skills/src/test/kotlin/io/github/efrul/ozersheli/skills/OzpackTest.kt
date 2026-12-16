package io.github.efrul.ozersheli.skills

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

class OzpackTest {
    @Test
    fun `round trip through an ozpack`(@TempDir dir: Path) {
        val source = TestEnv.notesPack()
        val result = Ozpack.write(source, dir)
        assertEquals("test.notes-1.2.0.ozpack", result.path.fileName.toString())
        val loaded = PackLoader.load(result.path)
        assertEquals(PackFileKind.OZPACK, loaded.origin.kind)
        assertEquals(emptyList<ValidationIssue>(), loaded.issues)
        assertEquals(source.pack, loaded.pack)
        assertEquals(source.canonicalJson, loaded.canonicalJson)
        assertEquals(source.readme, loaded.readme)
        assertEquals(source.tests, loaded.tests)
        assertEquals(listOf("README.md", "pack.json", "pack.yaml", "tests.yaml"), loaded.files)
        assertArrayEquals(source.canonicalJson!!.toByteArray(), loaded.archivedPackJson)
        assertNull(loaded.signature)
        assertEquals(SignatureStatus.UNSIGNED, PackSigning.verify(loaded, emptyList()))
    }

    @Test
    fun `archives are reproducible`(@TempDir dir: Path) {
        val first = Ozpack.write(TestEnv.notesPack(), dir.resolve("a"))
        val second = Ozpack.write(TestEnv.notesPack(), dir.resolve("b"))
        assertEquals(first.sha256, second.sha256)
        assertArrayEquals(Files.readAllBytes(first.path), Files.readAllBytes(second.path))
    }

    @Test
    fun `signed packs verify against trusted keys only`(@TempDir dir: Path) {
        val keys = PackSigning.generateKeyPair()
        val other = PackSigning.generateKeyPair()
        val result = Ozpack.write(TestEnv.notesPack(), dir, keys.private)
        assertTrue(result.signed)
        val loaded = PackLoader.load(result.path)
        assertEquals(64, loaded.signature!!.size)
        assertEquals(SignatureStatus.VALID, PackSigning.verify(loaded, listOf(other.public, keys.public)))
        assertEquals(SignatureStatus.INVALID, PackSigning.verify(loaded, listOf(other.public)))
    }

    @Test
    fun `a tampered pack json fails verification`() {
        val keys = PackSigning.generateKeyPair()
        val json = TestEnv.notesPack().canonicalJson!!.toByteArray()
        val signature = PackSigning.sign(json, keys.private)
        val tampered = String(json).replace("פתקים לבדיקה", "פתקים מזויפים").toByteArray()
        val zip =
            Ozpack.zip(
                mapOf(
                    "pack.json" to tampered,
                    "SIGNATURE" to Base64.getEncoder().encode(signature),
                ),
            )
        val loaded = PackLoader.loadOzpack(zip, "tampered.ozpack")
        assertEquals(SignatureStatus.INVALID, PackSigning.verify(loaded, listOf(keys.public)))
        assertEquals(SignatureStatus.VALID, PackSigning.verify(json, signature, keys.public))
    }

    @Test
    fun `keys round trip through text`() {
        val keys = PackSigning.generateKeyPair()
        val pem = PackSigning.encodePrivateKeyPem(keys.private)
        assertTrue(pem.startsWith("-----BEGIN PRIVATE KEY-----"))
        val private = PackSigning.parsePrivateKey(pem)
        val public = PackSigning.parsePublicKey(PackSigning.encodePublicKey(keys.public))
        val data = "שלום".toByteArray()
        assertEquals(SignatureStatus.VALID, PackSigning.verify(data, PackSigning.sign(data, private), public))
        // Raw 32-byte keys in Base64 are accepted too.
        val rawPrivate = Base64.getEncoder().encodeToString(keys.private.encoded.takeLast(32).toByteArray())
        assertEquals(
            SignatureStatus.VALID,
            PackSigning.verify(data, PackSigning.sign(data, PackSigning.parsePrivateKey(rawPrivate)), keys.public),
        )
    }

    @Test
    fun `archive problems are reported`() {
        val notCanonical = Ozpack.zip(mapOf("pack.json" to "{ \"format\": \"ozer-pack/1\" }".toByteArray()))
        val loaded = PackLoader.loadOzpack(notCanonical, "bad.ozpack")
        assertTrue(loaded.issues.any { it.rule == "pack-json" }, loaded.issues.toString())

        val unsafe = Ozpack.zip(mapOf("../evil.txt" to byteArrayOf(1)))
        assertTrue(PackLoader.loadOzpack(unsafe, "evil.ozpack").issues.any { it.rule == "schema" })

        val garbage = PackLoader.loadOzpack(byteArrayOf(1, 2, 3), "garbage.ozpack")
        assertNull(garbage.pack)
        assertTrue(garbage.issues.isNotEmpty())

        val badSignature =
            Ozpack.zip(
                mapOf(
                    "pack.json" to TestEnv.notesPack().canonicalJson!!.toByteArray(),
                    "SIGNATURE" to "%%%".toByteArray(),
                ),
            )
        assertTrue(PackLoader.loadOzpack(badSignature, "sig.ozpack").issues.any { it.rule == "signature" })
    }

    @Test
    fun `pack json must match pack yaml in an archive`() {
        val yaml = TestEnv.text("packs/test.notes/pack.yaml")
        val other = TestEnv.parse(yaml.replace("version: 1.2.0", "version: 1.3.0")).canonicalJson!!
        val zip = Ozpack.zip(mapOf("pack.yaml" to yaml.toByteArray(), "pack.json" to other.toByteArray()))
        val loaded = PackLoader.loadOzpack(zip, "mismatch.ozpack")
        assertTrue(
            loaded.issues.any {
                it.rule == "pack-json" && it.message.contains("does not match")
            },
            loaded.issues.toString(),
        )
    }
}
