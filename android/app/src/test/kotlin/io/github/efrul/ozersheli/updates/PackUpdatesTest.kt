package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackVerifier
import io.github.efrul.ozersheli.packs.SignatureStatus
import io.github.efrul.ozersheli.packs.TestKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPair
import java.time.Clock
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Pack updates from `catalog.json` (docs/platform/updates.md §6). */
class PackUpdatesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val keys = TestKeys.generate()
    private val reader = PackReader(PackVerifier(TestKeys.raw(keys)))
    private val http = FakeHttp()
    private val downloader = Downloader(http) { "OzerSheli/0.1.0" }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun v(text: String) = requireNotNull(SemVer.parse(text))

    private fun builtin(id: String, version: String = "0.1.0", permissions: List<String> = emptyList()) =
        InstalledPackVersion(id, version, permissions, builtin = true)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `offers newer versions of installed packs whose engine range fits`() {
        val catalog = FeedParser.parseCatalog(Fixtures.catalogJson)
        val installed =
            listOf(builtin("core.calc"), builtin("core.notes"), builtin("core.time.alarms"), builtin("core.web"))
        fun offered(installed: List<InstalledPackVersion>, engine: String) =
            PackUpdates.available(catalog, installed, v(engine)).map { it.entry.id to it.entry.version }

        // community.weather is not installed, core.calc is at the same version, core.web needs engine 0.9.0.
        assertEquals(listOf("core.notes" to "0.2.0", "core.time.alarms" to "0.1.1"), offered(installed, "0.1.0"))
        // core.time.alarms 0.1.1 is for engines below 1.0.0.
        assertEquals(listOf("core.notes" to "0.2.0", "core.web" to "0.3.0"), offered(installed, "1.0.0"))
        // An imported copy that is already newer is the one in use.
        val imported = AndroidInstalledPacks.newest(installed + InstalledPackVersion("core.notes", "0.2.0"))
        assertEquals(listOf("core.time.alarms" to "0.1.1"), offered(imported, "0.1.0"))
        assertEquals(emptyList<Pair<String, String>>(), offered(emptyList(), "0.1.0"))
    }

    @Test
    fun `an entry with a broken range, digest or address is never offered`() {
        val good = FeedParser.parseCatalog(Fixtures.catalogJson).packs.single { it.id == "core.notes" }
        val catalog = PackCatalog(
            format = FeedParser.CATALOG_FORMAT,
            packs = listOf(
                good.copy(engine = "whenever"),
                good.copy(sha256 = "…"),
                good.copy(url = "http://example.org/core.notes.ozpack"),
                good.copy(version = "0.3"),
                good.copy(id = "../core.notes"),
            ),
        )
        assertTrue(PackUpdates.available(catalog, listOf(builtin("core.notes")), v("0.1.0")).isEmpty())
        val twice = catalog.copy(packs = listOf(good, good.copy(version = "0.2.1"), good.copy(version = "0.1.5")))
        assertEquals(
            "the highest of several offers",
            listOf("0.2.1"),
            PackUpdates.available(twice, listOf(builtin("core.notes")), v("0.1.0")).map { it.entry.version },
        )
    }

    @Test
    fun `the newest copy of a pack is the one in use`() {
        val newest = AndroidInstalledPacks.newest(
            listOf(
                builtin("core.notes"),
                InstalledPackVersion("core.notes", "0.1.0"),
                builtin("core.web", "0.2.0"),
                InstalledPackVersion("core.web", "0.1.0"),
            ),
        )
        assertEquals(listOf("core.notes" to false, "core.web" to true), newest.map { it.id to it.builtin })
    }

    @Test
    fun `a download is checked with its digest and the pack signature`() {
        val installed = builtin("core.notes", permissions = listOf("android.permission.POST_NOTIFICATIONS"))
        fun prepare(served: ByteArray, signed: Boolean = true, entry: CatalogPack = entryFor(served, signed = signed)) =
            http.serve(URL, served).let {
                PackUpdates.prepare(PackUpdate(entry, installed), downloader, reader, folder.root)
            }

        fun rejection(result: PackPreparation) = (result as PackPreparation.Rejected).reason

        val same = prepare(ozpack()) as PackPreparation.Ready
        assertEquals(SignatureStatus.VERIFIED, same.candidate.status)
        assertEquals(
            "nothing new to allow: installs by itself in automatic mode",
            emptySet<ReviewReason>(),
            same.review,
        )
        assertTrue("the download is deleted", folder.root.listFiles().orEmpty().none { it.isFile })
        http.requests.forEach { assertEquals(mapOf("User-Agent" to "OzerSheli/0.1.0"), it.headers) }

        val permission = prepare(ozpack(permissions = listOf("android.permission.READ_CONTACTS")))
        assertEquals(setOf(ReviewReason.NEW_PERMISSIONS), (permission as PackPreparation.Ready).review)
        val override = prepare(ozpack(overrides = listOf("core.web.search")))
        assertEquals(setOf(ReviewReason.NEW_OVERRIDES), (override as PackPreparation.Ready).review)
        assertEquals(
            "a core pack is updated only with the project's signature",
            PackRejection.SIGNATURE,
            rejection(prepare(ozpack(signer = null), signed = false)),
        )

        assertEquals(
            "the catalog promised a signature",
            PackRejection.SIGNATURE,
            rejection(prepare(ozpack(signer = null), signed = true)),
        )
        assertEquals(PackRejection.SIGNATURE, rejection(prepare(ozpack(signer = TestKeys.generate()))))
        assertEquals(
            "other bytes than the catalog's digest",
            PackRejection.DOWNLOAD,
            rejection(prepare(ozpack(), entry = entryFor(ozpack(version = "0.2.1")))),
        )
        assertEquals(
            "another version than the catalog named",
            PackRejection.MISMATCH,
            rejection(prepare(ozpack(version = "0.2.1"), entry = entryFor(ozpack(version = "0.2.1"), "0.2.0"))),
        )
        val model = zip("manifest.json" to """{"format":"ozer-model/1"}""".toByteArray())
        assertEquals(PackRejection.MISMATCH, rejection(prepare(model)))

        http.status(URL, 404)
        val missing = PackUpdates.prepare(PackUpdate(entryFor(ozpack()), installed), downloader, reader, folder.root)
        assertEquals(PackRejection.DOWNLOAD, rejection(missing))
        assertTrue(folder.root.listFiles().orEmpty().none { it.isFile })
    }

    @Test
    fun `an unsigned update of another pack waits for a review`() {
        val pack = ozpack(id = "my.notes", signer = null)
        http.serve(URL, pack)
        val installed = InstalledPackVersion("my.notes", "0.1.0", listOf("android.permission.POST_NOTIFICATIONS"))
        val entry = entryFor(pack, signed = false).copy(id = "my.notes")
        val ready = PackUpdates.prepare(PackUpdate(entry, installed), downloader, reader, folder.root)
        assertEquals(setOf(ReviewReason.NOT_VERIFIED), (ready as PackPreparation.Ready).review)
    }

    @Test
    fun `automatic mode installs a verified update and keeps the old version for a rollback`() = runBlocking {
        val store = PackStore(File(folder.root, "packs"))
        store.install(reader.read(ozpack(version = "0.1.0")), now = 1L)
        val manager = managerFor(store, ozpack())
        manager.runScheduled()
        assertEquals("0.2.0", store.find("core.notes")?.version)
        assertEquals("0.1.0", store.previous("core.notes")?.version)
        assertTrue("nothing left to update", manager.state.value.packs.isEmpty())
    }

    @Test
    fun `an update that asks for a new permission waits for the user`() = runBlocking {
        val store = PackStore(File(folder.root, "packs"))
        store.install(reader.read(ozpack(version = "0.1.0")), now = 1L)
        val notifier = FakeNotifier()
        val manager = managerFor(store, ozpack(permissions = listOf("android.permission.READ_CONTACTS")), notifier)
        manager.runScheduled()
        manager.runScheduled()
        assertEquals("0.1.0", store.find("core.notes")?.version)
        assertEquals("one notification for the same updates", listOf("packs 1"), notifier.posted)
        assertEquals(listOf("core.notes"), manager.state.value.packs.map { it.id })

        // The user reviews it on the updates screen and installs it.
        val prepared = manager.preparePack("core.notes") as PackPreparation.Ready
        assertEquals(setOf(ReviewReason.NEW_PERMISSIONS), prepared.review)
        assertEquals("0.2.0", manager.installPack(prepared)?.version)
        assertEquals("0.1.0", store.previous("core.notes")?.version)
    }

    @Test
    fun `a version the user went back from is not installed again by itself`() = runBlocking {
        val store = PackStore(File(folder.root, "packs"))
        store.install(reader.read(ozpack(version = "0.1.0")), now = 1L)
        val notifier = FakeNotifier()
        val manager = managerFor(store, ozpack(), notifier)
        manager.runScheduled()
        assertEquals("0.2.0", store.find("core.notes")?.version)

        // "חזרה לגרסה קודמת" in settings.
        assertEquals("0.1.0", store.rollback("core.notes", now = 2L)?.version)
        manager.declinePack("core.notes", "0.2.0")
        manager.runScheduled()
        assertEquals("0.1.0", store.find("core.notes")?.version)
        assertEquals("neither installed nor announced again", listOf("updated פתקים"), notifier.posted)
        assertEquals("still on the updates screen", listOf("core.notes"), manager.state.value.packs.map { it.id })
    }

    /** A manager whose feed offers [pack] as core.notes 0.2.0, and no app update. */
    private fun managerFor(store: PackStore, pack: ByteArray, notifier: FakeNotifier = FakeNotifier()): UpdateManager {
        val catalog = """
            {"format":"ozer-catalog/1","packs":[{"id":"core.notes","version":"0.2.0","engine":">=0.1.0",
            "title":"פתקים","url":"$URL","sha256":"${hex(pack)}","size":${pack.size},"signed":true}]}
        """.trimIndent().toByteArray()
        val catalogUrl = "https://example.org/catalog.json"
        val feed = Fixtures.updateJson.decodeToString()
            .replace(Fixtures.CATALOG_URL, catalogUrl)
            .replace(hex(Fixtures.catalogJson), hex(catalog))
        http.serve(UpdateSources.BETA_URL, feed.toByteArray())
        http.serve(catalogUrl, catalog)
        http.serve(URL, pack)
        return UpdateManager(
            settings = MutableStateFlow(UpdateSettings(channel = UpdateChannel.BETA)),
            store = UpdateStore(File(folder.root, "updates")),
            http = http,
            app = FakeApp(versionCode = 20031),
            packs = InstalledPacks {
                store.installed().map { installed ->
                    val summary = reader.read(store.manifest(installed.id)!!.readBytes()).summary
                    InstalledPackVersion(summary.id, summary.version, summary.permissions, summary.overrides)
                }
            },
            packReader = reader,
            packStore = store,
            apkInspector = { null },
            installer = FakeInstaller(),
            network = FakeNetwork(),
            notifier = notifier,
            scheduler = FakeScheduler(),
            clock = Clock.systemUTC(),
            scope = scope,
        )
    }

    private fun ozpack(
        version: String = "0.2.0",
        id: String = "core.notes",
        permissions: List<String> = listOf("android.permission.POST_NOTIFICATIONS"),
        overrides: List<String> = emptyList(),
        signer: KeyPair? = keys,
    ): ByteArray {
        val manifest = """
            {"format":"ozer-pack/1","id":"$id","version":"$version","engine":">=0.1.0",
             "name":{"he":"פתקים"},"permissions":${json(permissions)},"overrides":${json(overrides)},
             "tools":[{"id":"notes.create","run":{"builtin":"notes.create"}}]}
        """.trimIndent().toByteArray()
        val signature = signer?.let { "SIGNATURE" to TestKeys.sign(it, manifest) }
        return zip(*listOfNotNull("pack.json" to manifest, signature).toTypedArray())
    }

    /** The catalog entry for [pack], named [version] of core.notes. */
    private fun entryFor(pack: ByteArray, version: String = "0.2.0", signed: Boolean = true) = CatalogPack(
        id = "core.notes",
        version = version,
        engine = ">=0.1.0",
        title = "פתקים",
        url = URL,
        sha256 = hex(pack),
        size = pack.size.toLong(),
        signed = signed,
    )

    private fun json(values: List<String>) = values.joinToString(",", "[", "]") { "\"$it\"" }

    private fun hex(bytes: ByteArray) = Digests.hex(Fixtures.sha256(bytes))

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

    private companion object {
        const val URL = "https://example.org/core.notes-0.2.0.ozpack"
    }
}
