package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `update.json` and `catalog.json` as the release writes them. The fixtures in src/test/resources/updates/ are real
 * output of tools/release/make_update_json.py (a beta release with five packs, among them one that is not installed,
 * one at the installed version, one whose engine range excludes 0.1.0, and an unsigned one):
 *
 *     python3 tools/release/make_update_json.py --version 0.2.0-beta.1 --version-code 20031 \
 *         --repo efrul/ozer-sheli --apk <32-byte file> --signer AB:CD:0F:0F:… --min-sdk 26 \
 *         --packs-dir <ozpacks> --out-dir <dir> --published 2026-12-20T12:00:00Z
 */
class UpdateFeedTest {
    @Test
    fun `reads update json as make_update_json writes it`() {
        val feed = FeedParser.parseUpdate(Fixtures.updateJson)
        assertEquals("beta", feed.channel)
        assertEquals("0.2.0-beta.1", feed.app.version)
        assertEquals(20031L, feed.app.versionCode)
        assertEquals(26, feed.app.minSdk)
        assertEquals(32L, feed.app.size)
        assertEquals(Fixtures.APK_SHA256, feed.app.sha256)
        assertEquals(Fixtures.SIGNER, feed.app.signer)
        assertEquals("https://github.com/efrul/ozer-sheli/releases/tag/v0.2.0-beta.1", feed.app.notes)
        assertEquals(Fixtures.CATALOG_URL, feed.packs?.url)
        assertEquals(Digests.hex(Fixtures.sha256(Fixtures.catalogJson)), feed.packs?.sha256)
        assertEquals("a valid feed has nothing to fix", emptyList<String>(), feed.problems())
    }

    @Test
    fun `reads the beta feed that release yml published for 0_1_0-alpha_2`() {
        // channel-beta/update.json as GitHub served it on 2026-12-17: what a phone with the alpha reads.
        val feed = FeedParser.parseUpdate(Fixtures.publishedAlphaFeed)
        assertEquals("beta", feed.channel)
        assertEquals("0.1.0-alpha.2", feed.app.version)
        assertEquals(10002L, feed.app.versionCode)
        assertEquals(26, feed.app.minSdk)
        assertEquals(Fixtures.RELEASE_SIGNER, feed.app.signer)
        assertEquals(
            "https://github.com/efrul/ozer-sheli/releases/download/v0.1.0-alpha.2/ozer-sheli-0.1.0-alpha.2.apk",
            feed.app.url,
        )
        assertEquals(emptyList<String>(), feed.problems())
    }

    @Test
    fun `reads catalog json as make_update_json writes it`() {
        val catalog = FeedParser.parseCatalog(Fixtures.catalogJson)
        assertEquals(
            listOf("community.weather", "core.calc", "core.notes", "core.time.alarms", "core.web"),
            catalog.packs.map { it.id },
        )
        assertTrue(catalog.packs.all { it.isUsable() })
        val alarms = catalog.packs.single { it.id == "core.time.alarms" }
        assertEquals(">=0.1.0 <1.0.0", alarms.engine)
        assertFalse(alarms.signed)
        assertNull(catalog.packs.single { it.id == "community.weather" }.category)
    }

    @Test
    fun `reads the example of the spec, but its placeholders make it unusable`() {
        val feed = FeedParser.parseUpdate(Fixtures.specExample())
        assertEquals("0.2.0", feed.app.version)
        assertEquals(20099L, feed.app.versionCode)
        assertEquals(26, feed.app.minSdk)
        // "…" and "sha256 של תעודת החתימה" stand for real values; `models` is read past (no model installer yet).
        assertEquals(listOf("app.sha256", "app.signer", "packs.url", "packs.sha256"), feed.problems())
    }

    @Test
    fun `refuses other formats and malformed files`() {
        fun reason(json: String) =
            assertThrows(FeedException::class.java) { FeedParser.parseUpdate(json.toByteArray()) }.reason

        val valid = Fixtures.updateJson.decodeToString()
        assertEquals(FeedException.Reason.UNSUPPORTED_FORMAT, reason(valid.replace("ozer-update/1", "ozer-update/2")))
        assertEquals(FeedException.Reason.UNSUPPORTED_FORMAT, reason("""{"app":{}}"""))
        assertEquals(FeedException.Reason.MALFORMED, reason("<html>Not Found</html>"))
        assertEquals(FeedException.Reason.MALFORMED, reason("[]"))
        assertEquals(FeedException.Reason.MALFORMED, reason("""{"format":"ozer-update/1"}"""))
        assertEquals(
            FeedException.Reason.MALFORMED,
            reason(valid.replace("\"versionCode\": 20031", "\"versionCode\": \"many\"")),
        )
        assertThrows(FeedException::class.java) { FeedParser.parseCatalog(Fixtures.updateJson) }
        // Unknown keys from a newer minor revision are read past.
        val extended = valid.replace("\"models\": []", "\"models\": [], \"mirrors\": [\"https://example.org\"]")
        assertEquals(20031L, FeedParser.parseUpdate(extended.toByteArray()).app.versionCode)
    }

    @Test
    fun `flags values the updater must not act on`() {
        val feed = FeedParser.parseUpdate(Fixtures.updateJson)
        fun problems(app: AppRelease) = feed.copy(app = app).problems()

        assertEquals(listOf("app.url"), problems(feed.app.copy(url = "http://github.com/a.apk")))
        assertEquals(listOf("app.url"), problems(feed.app.copy(url = "https://api.github.com/repos/a/b")))
        assertEquals(listOf("app.sha256"), problems(feed.app.copy(sha256 = "abc")))
        assertEquals(listOf("app.size"), problems(feed.app.copy(size = 0)))
        assertEquals(listOf("app.version"), problems(feed.app.copy(version = "latest")))
        assertEquals(emptyList<String>(), problems(feed.app.copy(signer = null, notes = null)))
    }

    @Test
    fun `digests are lowercase hex, with or without colons`() {
        assertEquals(Fixtures.SIGNER, Digests.normalize("AB:CD" + ":0F".repeat(30)))
        assertEquals(Fixtures.SIGNER, Digests.normalize(" ${Fixtures.SIGNER.uppercase()} "))
        assertNull(Digests.normalize("…"))
        assertNull(Digests.normalize(Fixtures.SIGNER.dropLast(2)))
    }

    @Test
    fun `channels and sources`() {
        assertEquals(UpdateSources.STABLE_URL, UpdateSources.feedUrl(UpdateChannel.STABLE, null))
        assertEquals(UpdateSources.BETA_URL, UpdateSources.feedUrl(UpdateChannel.BETA, "  "))
        assertEquals(
            "https://github.com/efrul/ozer-sheli/releases/latest/download/update.json",
            UpdateSources.STABLE_URL,
        )
        assertEquals(
            "https://github.com/efrul/ozer-sheli/releases/download/channel-beta/update.json",
            UpdateSources.BETA_URL,
        )
        val mirror = "https://mirror.example.org/ozer/{channel}/update.json"
        assertEquals(
            "https://mirror.example.org/ozer/beta/update.json",
            UpdateSources.feedUrl(UpdateChannel.BETA, mirror),
        )
        assertEquals(
            "https://example.org/update.json",
            UpdateSources.feedUrl(UpdateChannel.BETA, "https://example.org/update.json"),
        )

        assertTrue(UpdateSources.isAllowed(UpdateSources.STABLE_URL))
        assertFalse("never the GitHub API", UpdateSources.isAllowed("https://api.github.com/repos/efrul/ozer-sheli"))
        assertFalse("never plain HTTP", UpdateSources.isAllowed("http://example.org/update.json"))
        assertFalse("no credentials in the URL", UpdateSources.isAllowed("https://user:secret@example.org/u.json"))
        assertFalse(UpdateSources.isAllowed("update.json"))
        assertFalse(UpdateSources.isAllowed("https://exa mple.org/update.json"))
        assertTrue(UpdateSources.isGitHub(UpdateSources.BETA_URL))
        assertFalse(UpdateSources.isGitHub("https://mirror.example.org/update.json"))
    }
}

/** The release fixtures and the values they were made with. */
internal object Fixtures {
    const val SIGNER = "abcd0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f0f"
    const val APK_SHA256 = "7d36494c56633d31de3b426c94079e247b71f891372a80fc7f6170469992475d"
    const val APK_URL =
        "https://github.com/efrul/ozer-sheli/releases/download/v0.2.0-beta.1/ozer-sheli-0.2.0-beta.1.apk"
    const val CATALOG_URL = "https://github.com/efrul/ozer-sheli/releases/download/v0.2.0-beta.1/catalog.json"

    /** The 32 bytes the fixture's APK digest and size were computed from. */
    val apk: ByteArray = "apk bytes for the update fixture".toByteArray()

    /** SHA-256 of the certificate of the project's release key, as the 0.1.0-alpha.2 release reports it. */
    const val RELEASE_SIGNER = "bec4c6b85212c11cdc3e09c014652f377ad501404620a79c869c5c7ea21b88b2"

    val updateJson: ByteArray by lazy { resource("updates/update.json") }

    /** channel-beta/update.json as release.yml published it for 0.1.0-alpha.2 (unchanged download). */
    val publishedAlphaFeed: ByteArray by lazy { resource("updates/channel-beta-0.1.0-alpha.2.json") }
    val catalogJson: ByteArray by lazy { resource("updates/catalog.json") }

    fun sha256(bytes: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)

    /** The JSON block of docs/platform/updates.md §3, so the spec and the parser cannot drift apart. */
    fun specExample(): ByteArray {
        val spec = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "docs/platform/updates.md") }
            .first { it.isFile }
            .readText()
        val section = spec.substringAfter("## 3. `update.json`")
        return section.substringAfter("```json").substringBefore("```").toByteArray()
    }

    private fun resource(path: String): ByteArray =
        requireNotNull(Fixtures::class.java.classLoader?.getResourceAsStream(path)) { path }.use { it.readBytes() }
}
