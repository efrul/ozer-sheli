package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.skills.PackSigning
import io.github.efrul.ozersheli.skills.SignatureStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.zip.ZipFile
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeText

class ValidateAndPackTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `help, version and usage errors`() {
        val repo = Fixtures.repo(dir)
        assertEquals(ExitCode.OK, runCli(repo, "--help").code)
        assertTrue(runCli(repo, "--help").out.contains("validate [paths...] [--strict]"))
        assertTrue(runCli(repo, "help", "bench").out.contains("--baseline FILE"))
        assertTrue(runCli(repo, "pack", "--help").out.contains("--sign-key FILE"))
        assertTrue(runCli(repo, "--version").out.startsWith("ozer "))
        assertEquals(ExitCode.USAGE, runCli(repo).code)
        val unknown = runCli(repo, "frobnicate")
        assertEquals(ExitCode.USAGE, unknown.code)
        assertTrue(unknown.err.contains("unknown command 'frobnicate'"))
        assertEquals(ExitCode.USAGE, runCli(repo, "validate", "--bogus").code)
        assertEquals(ExitCode.USAGE, runCli(repo, "validate", "--strict=yes").code)
        assertEquals(ExitCode.USAGE, runCli(repo, "run", "--now").code)
        assertEquals(ExitCode.USAGE, runCli(repo, "pack").code)
    }

    @Test
    fun `validate passes the repository's packs, in strict mode too`() {
        val repo = Fixtures.repo(dir)
        val run = runCli(repo, "validate", "--strict")
        assertEquals(ExitCode.OK, run.code, run.toString())
        assertTrue(run.out.contains("Validated 1 pack: 0 errors, 0 warnings (strict)"), run.out)
        // The same from a subdirectory: defaults are relative to the repository root.
        assertEquals(ExitCode.OK, runCli(repo.resolve("skills/core.sample"), "validate", "--strict").code)
    }

    @Test
    fun `validate reports errors with file and line, and strict turns warnings into errors`() {
        val repo = Fixtures.repo(dir)
        val broken = runCli(repo, "validate", "other/broken")
        assertEquals(ExitCode.FAILURE, broken.code)
        assertTrue(
            broken.out.contains(
                "other/broken/test.broken/pack.yaml:11: error [builtin-unknown] \$.tools[0].run.builtin " +
                    "(tool broken.tool)",
            ),
            broken.out,
        )
        assertTrue(broken.out.contains("error [template] \$.tools[0].say.he"), broken.out)

        val warnings = runCli(repo, "validate", "other/warn")
        assertEquals(ExitCode.OK, warnings.code, warnings.toString())
        assertTrue(warnings.out.contains("warning [examples-recommended]"), warnings.out)
        val strict = runCli(repo, "validate", "--strict", "other/warn")
        assertEquals(ExitCode.FAILURE, strict.code)
        assertTrue(strict.out.contains("error [examples-recommended]"), strict.out)

        assertEquals(ExitCode.FAILURE, runCli(repo, "validate", "no/such/dir").code)
    }

    @Test
    fun `core ids are reserved outside the repository's skills folder`() {
        val repo = Fixtures.repo(dir)
        val copy = repo.resolve("elsewhere/core.sample")
        Files.createDirectories(copy)
        Files.copy(repo.resolve("skills/core.sample/pack.yaml"), copy.resolve("pack.yaml"))
        Files.copy(repo.resolve("skills/core.sample/README.md"), copy.resolve("README.md"))
        val run = runCli(repo, "validate", "elsewhere")
        assertEquals(ExitCode.FAILURE, run.code)
        assertTrue(run.out.contains("error [pack-id]"), run.out)
    }

    @Test
    fun `validate checks lexicon references when the global lexicon is there`() {
        val repo = Fixtures.repo(dir)
        val pack = repo.resolve("skills/core.sample/pack.yaml")
        Files.writeString(pack, Files.readString(pack).replace("~compute", "~calculate"))
        val run = runCli(repo, "validate")
        assertEquals(ExitCode.FAILURE, run.code)
        assertTrue(run.out.contains("~calculate"), run.out)

        // Without nlu-data/he, references to the global lexicon cannot be checked.
        repo.resolve("nlu-data/he").toFile().deleteRecursively()
        val lenient = runCli(repo, "validate")
        assertEquals(ExitCode.OK, lenient.code, lenient.toString())
        assertTrue(lenient.err.contains("note: no global lexicon"), lenient.err)
    }

    @Test
    fun `pack writes a reproducible ozpack with pack json and an Ed25519 signature`() {
        val repo = Fixtures.repo(dir)
        val keys = PackSigning.generateKeyPair()
        val keyFile = dir.resolve("packs.pem").also { it.writeText(PackSigning.encodePrivateKeyPem(keys.private)) }

        val run = runCli(repo, "pack", "skills/core.sample", "-o", "dist/packs", "--sign-key", keyFile.toString())
        assertEquals(ExitCode.OK, run.code, run.toString())
        val archive = repo.resolve("dist/packs/core.sample-1.0.0.ozpack")
        assertTrue(run.out.contains("dist/packs/core.sample-1.0.0.ozpack"), run.out)
        assertTrue(run.out.contains("signed"), run.out)
        assertFalse(run.out.contains("PRIVATE KEY") || run.err.contains("PRIVATE KEY"))

        ZipFile(archive.toFile()).use { zip ->
            val names = zip.entries().toList().map { it.name }.toSet()
            assertEquals(setOf("pack.json", "pack.yaml", "README.md", "SIGNATURE"), names)
            val json = zip.getInputStream(zip.getEntry("pack.json")).readBytes()
            val pack = Json.parseToJsonElement(String(json, Charsets.UTF_8)) as JsonObject
            assertEquals("core.sample", pack["id"]!!.jsonPrimitive.content)
            assertEquals("1.0.0", pack["version"]!!.jsonPrimitive.content)
            assertEquals(">=0.1.0", pack["engine"]!!.jsonPrimitive.content)
            assertEquals("חבילת דוגמה", pack["name"]!!.jsonObject["he"]!!.jsonPrimitive.content)
            assertEquals("tools/calc", pack["category"]!!.jsonPrimitive.content)
            val signature = Base64.getDecoder().decode(zip.getInputStream(zip.getEntry("SIGNATURE")).readBytes())
            assertEquals(SignatureStatus.VALID, PackSigning.verify(json, signature, keys.public))
        }

        // Without a key: no SIGNATURE. Twice the same input: the same bytes.
        val unsigned = runCli(repo, "pack", "skills/core.sample", "-o", "unsigned")
        assertEquals(ExitCode.OK, unsigned.code, unsigned.toString())
        val first = repo.resolve("unsigned/core.sample-1.0.0.ozpack").readBytes()
        ZipFile(repo.resolve("unsigned/core.sample-1.0.0.ozpack").toFile()).use {
            assertEquals(null, it.getEntry("SIGNATURE"))
        }
        runCli(repo, "pack", "skills/core.sample", "-o", "unsigned")
        assertTrue(first.contentEquals(repo.resolve("unsigned/core.sample-1.0.0.ozpack").readBytes()))
    }

    @Test
    fun `pack refuses packs with errors and unreadable keys`() {
        val repo = Fixtures.repo(dir)
        val broken = runCli(repo, "pack", "other/broken/test.broken", "-o", "dist")
        assertEquals(ExitCode.FAILURE, broken.code)
        assertTrue(broken.err.contains("not packed"), broken.err)
        assertFalse(repo.resolve("dist/test.broken-1.0.0.ozpack").exists())

        val badKey = dir.resolve("bad.pem").also {
            it.writeText("-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n")
        }
        val run = runCli(repo, "pack", "skills/core.sample", "--sign-key", badKey.toString())
        assertEquals(ExitCode.FAILURE, run.code)
        assertTrue(run.err.contains("not an Ed25519 private key"), run.err)
        assertEquals(ExitCode.FAILURE, runCli(repo, "pack", "skills/core.sample", "--sign-key", "missing.pem").code)
    }
}
