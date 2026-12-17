package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackVerifier
import io.github.efrul.ozersheli.packs.TestKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The update checker against a fake server (docs/platform/updates.md §4-§5). */
class UpdateManagerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val http = FakeHttp()
    private val installer = FakeInstaller()
    private val notifier = FakeNotifier()
    private val scheduler = FakeScheduler()
    private val network = FakeNetwork()
    private val settings = MutableStateFlow(UpdateSettings(channel = UpdateChannel.BETA))
    private val clock = Clock.fixed(Instant.parse("2026-12-16T06:30:00Z"), ZoneOffset.UTC)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val installedPacks = listOf("core.calc", "core.notes", "core.time.alarms", "core.web")
        .map { InstalledPackVersion(it, "0.1.0", builtin = true) }

    /** What the package manager reads from the downloaded APK. */
    private var apkInfo: ApkInfo? = ApkInfo(PACKAGE, 20031, setOf(Fixtures.SIGNER))

    private val userAgentOnly = mapOf("User-Agent" to "OzerSheli/0.1.0")

    private fun manager(app: InstalledApp = FakeApp()) = UpdateManager(
        settings = settings,
        store = UpdateStore(File(folder.root, "updates")),
        http = http,
        app = app,
        packs = InstalledPacks { installedPacks },
        packReader = PackReader(PackVerifier(TestKeys.raw(TestKeys.generate()))),
        packStore = PackStore(File(folder.root, "packs")),
        apkInspector = ApkInspector { apkInfo },
        installer = installer,
        network = network,
        notifier = notifier,
        scheduler = scheduler,
        clock = clock,
        scope = scope,
    )

    /** Like a CDN: a strong ETag per content. */
    private fun etagOf(bytes: ByteArray) = "\"" + Digests.hex(Fixtures.sha256(bytes)).take(16) + "\""

    private fun serveRelease(feed: ByteArray = Fixtures.updateJson) {
        http.serve(UpdateSources.BETA_URL, feed, etag = etagOf(feed))
        http.serve(Fixtures.CATALOG_URL, Fixtures.catalogJson)
        http.serve(Fixtures.APK_URL, Fixtures.apk)
    }

    private val downloads: List<File>
        get() = File(folder.root, "updates/downloads").walk().filter { it.isFile }.toList()

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `a check sends only the user agent, and an unchanged feed downloads nothing`() = runBlocking {
        serveRelease()
        val updates = manager()
        assertEquals(CheckResult.Checked(null), updates.check())
        assertEquals(listOf(UpdateSources.BETA_URL, Fixtures.CATALOG_URL), http.urls)
        http.requests.forEach { assertEquals("no identifiers, no telemetry", userAgentOnly, it.headers) }
        val state = updates.state.value
        assertEquals("0.2.0-beta.1", state.app?.version)
        assertEquals(AppUpdateStatus.Available, state.app?.status)
        assertEquals(listOf("core.notes", "core.time.alarms"), state.packs.map { it.id })
        assertEquals(clock.millis(), state.lastCheckAt)
        assertNull(state.error)

        http.requests.clear()
        assertEquals(CheckResult.Checked(null), updates.check())
        assertEquals("304: the stored feed and catalog are reused", listOf(UpdateSources.BETA_URL), http.urls)
        assertEquals(userAgentOnly + ("If-None-Match" to etagOf(Fixtures.updateJson)), http.requests.single().headers)
        assertEquals(state.app, updates.state.value.app)
        assertEquals(state.packs, updates.state.value.packs)

        // After a restart the stored check is shown without the network.
        http.requests.clear()
        val restarted = manager()
        restarted.refresh()
        assertEquals("0.2.0-beta.1", restarted.state.value.app?.version)
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `when off, nothing touches the network`() = runBlocking {
        serveRelease()
        val updates = manager()
        updates.check()
        settings.value = settings.value.copy(mode = UpdateMode.OFF)
        http.requests.clear()

        assertEquals(CheckResult.Disabled, updates.check())
        assertTrue(updates.runScheduled())
        assertTrue(updates.runScheduled(downloadOnly = true))
        assertNull(updates.downloadApp(force = true))
        assertFalse(updates.installApp(interactive = true))
        assertNull(updates.preparePack("core.notes"))
        assertTrue(http.requests.isEmpty())
        assertNull("nothing is offered while off", updates.state.value.app)
        assertTrue(updates.state.value.packs.isEmpty())

        val job = updates.start()
        eventually { scheduler.modes == listOf(UpdateMode.OFF) }
        settings.value = settings.value.copy(mode = UpdateMode.ASK)
        eventually { scheduler.modes == listOf(UpdateMode.OFF, UpdateMode.ASK) }
        job.cancel()
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `a 404 from GitHub explains that the channel has no feed yet`() = runBlocking {
        // The stable channel before the first final release: GitHub has no "latest" release to serve.
        settings.value = UpdateSettings(channel = UpdateChannel.STABLE)
        val updates = manager()
        val noFeed = CheckError(CheckErrorKind.PRIVATE_REPOSITORY, 404)
        assertEquals(CheckResult.Failed(noFeed), updates.check())
        assertEquals(listOf(UpdateSources.STABLE_URL), http.urls)
        assertEquals(noFeed, updates.state.value.error)
        assertEquals("the server answered", clock.millis(), updates.state.value.lastCheckAt)

        // A mirror that answers 404 is a wrong address, not an empty channel on GitHub.
        settings.value = settings.value.copy(sourceUrl = "https://mirror.example.org/ozer/{channel}/update.json")
        assertEquals(CheckResult.Failed(CheckError(CheckErrorKind.NOT_FOUND, 404)), updates.check())
        assertEquals("https://mirror.example.org/ozer/stable/update.json", http.urls.last())

        http.offline("https://mirror.example.org/ozer/stable/update.json")
        assertEquals(CheckResult.Failed(CheckError(CheckErrorKind.NETWORK)), updates.check())
        http.status("https://mirror.example.org/ozer/stable/update.json", 503)
        assertEquals(CheckResult.Failed(CheckError(CheckErrorKind.HTTP, 503)), updates.check())
    }

    @Test
    fun `never the GitHub API, never plain HTTP`() = runBlocking {
        val updates = manager()
        for (source in listOf("https://api.github.com/repos/efrul/ozer-sheli/releases/latest", "http://a.org/u.json")) {
            settings.value = settings.value.copy(sourceUrl = source)
            assertEquals(CheckResult.Failed(CheckError(CheckErrorKind.BAD_SOURCE)), updates.check())
        }
        assertTrue(http.requests.isEmpty())

        // A feed that points the download at the API is refused as a whole.
        settings.value = settings.value.copy(sourceUrl = null)
        val feed = Fixtures.updateJson.decodeToString()
            .replace(Fixtures.APK_URL, "https://api.github.com/repos/efrul/ozer-sheli/releases/assets/1")
        serveRelease(feed.toByteArray())
        assertEquals(CheckResult.Failed(CheckError(CheckErrorKind.BAD_FEED)), updates.check())
        assertNull(updates.state.value.app)
        assertEquals(listOf(UpdateSources.BETA_URL), http.urls)
    }

    @Test
    fun `a catalog that does not match its digest in update json is not used`() = runBlocking {
        serveRelease()
        http.serve(Fixtures.CATALOG_URL, Fixtures.catalogJson.decodeToString().replace("0.2.0", "9.9.9").toByteArray())
        val updates = manager()
        assertEquals(CheckResult.Checked(CheckError(CheckErrorKind.BAD_CATALOG)), updates.check())
        assertEquals("the app update still counts", "0.2.0-beta.1", updates.state.value.app?.version)
        assertTrue(updates.state.value.packs.isEmpty())
    }

    @Test
    fun `only a higher versionCode is an update`() = runBlocking {
        serveRelease()
        val offered = mapOf(10099L to true, 20005L to true, 20031L to false, 20099L to false)
        for ((installed, expected) in offered) {
            val updates = manager(FakeApp(versionCode = installed))
            updates.check()
            assertEquals("installed $installed", expected, updates.state.value.app != null)
        }
        val tooNew = Fixtures.updateJson.decodeToString().replace("\"minSdk\": 26", "\"minSdk\": 40")
        serveRelease(tooNew.toByteArray())
        val updates = manager()
        updates.check()
        assertEquals(AppUpdateStatus.NeedsNewerAndroid(40), updates.state.value.app?.status)
        assertNull(updates.downloadApp(force = true))
        assertFalse(Fixtures.APK_URL in http.urls)
    }

    @Test
    fun `automatic mode downloads, verifies and installs without asking when allowed`() = runBlocking {
        serveRelease()
        val updates = manager()
        assertTrue(updates.runScheduled())
        val call = installer.calls.single()
        assertTrue(call.silent)
        assertFalse(call.interactive)
        assertEquals(20031L, call.versionCode)
        assertEquals(Fixtures.apk.toList(), call.file.readBytes().toList())
        assertTrue("in noBackupFilesDir", call.file.startsWith(File(folder.root, "updates")))
        assertEquals(AppUpdateStatus.Installing, updates.state.value.app?.status)
        val apkRequest = http.requests.single { it.url == Fixtures.APK_URL }
        assertEquals(userAgentOnly, apkRequest.headers)

        updates.onInstallResult("0.2.0-beta.1", InstallOutcome.FAILED)
        assertEquals(AppUpdateStatus.Failed(AppFailure.INSTALL), updates.state.value.app?.status)
        assertEquals(listOf("failed 0.2.0-beta.1"), notifier.posted)
    }

    @Test
    fun `when the system must ask, the notification says to tap and install`() = runBlocking {
        serveRelease()
        val app = FakeApp(installerInfo = null) // installed with adb: not our own installer yet
        val updates = manager(app)
        updates.runScheduled()
        assertTrue(installer.calls.isEmpty())
        assertEquals(AppUpdateStatus.Ready, updates.state.value.app?.status)
        assertEquals(listOf("ready 0.2.0-beta.1"), notifier.posted)
        updates.runScheduled()
        assertEquals("once per version", listOf("ready 0.2.0-beta.1"), notifier.posted)

        assertTrue(updates.installApp(interactive = true, allowSilent = false))
        val call = installer.calls.single()
        assertFalse(call.silent)
        assertTrue(call.interactive)
        updates.onInstallResult("0.2.0-beta.1", InstallOutcome.ABORTED)
        assertEquals(AppUpdateStatus.Ready, updates.state.value.app?.status)
    }

    @Test
    fun `an alpha installed from a file is offered the beta and installs it after the user confirms`() = runBlocking {
        // 0.1.0-alpha.2 as a phone has it: side-loaded from the browser, so the system's package installer is the
        // installer of record, and the first update needs the user (docs/platform/updates.md §5).
        val alpha = FakeApp(
            versionName = "0.1.0-alpha.2",
            versionCode = 10002,
            installerInfo = InstallerInfo("com.google.android.packageinstaller", "מתקין החבילות", systemApp = true),
        )
        serveReleaseWithPackForApp02()
        val updates = manager(alpha)
        assertEquals(CheckResult.Checked(null), updates.check())
        assertEquals(mapOf("User-Agent" to "OzerSheli/0.1.0-alpha.2"), http.requests.first().headers)
        val state = updates.state.value
        assertEquals(UpdateOwner.InApp(ownInstaller = false), state.owner)
        assertEquals("0.2.0-beta.1", state.app?.version)
        assertEquals(AppUpdateStatus.Available, state.app?.status)
        assertEquals("not core.notes 0.2.0, which needs app 0.2", listOf("core.time.alarms"), state.packs.map { it.id })

        // The daily run downloads and checks the APK, then asks: "הקישו להתקנה".
        assertTrue(updates.runScheduled())
        assertTrue(installer.calls.isEmpty())
        assertEquals(AppUpdateStatus.Ready, updates.state.value.app?.status)
        assertEquals(listOf("ready 0.2.0-beta.1"), notifier.posted)
        assertTrue(updates.installApp(interactive = true, allowSilent = false))
        val call = installer.calls.single()
        assertEquals(20031L, call.versionCode)
        assertFalse(call.silent)
        assertTrue(call.interactive)

        // The beta itself counts as app 0.2.0, so the pack for app 0.2 is offered to it (when it has an older one).
        val beta = manager(FakeApp(versionName = "0.2.0-beta.1", versionCode = 20031))
        beta.check()
        assertNull(beta.state.value.app)
        assertEquals(listOf("core.notes", "core.time.alarms"), beta.state.value.packs.map { it.id })
    }

    /** The fixture release, but its core.notes 0.2.0 needs app 0.2 (`>=0.2.0`), as core.device 0.2.0 does. */
    private fun serveReleaseWithPackForApp02() {
        val original = Fixtures.catalogJson.decodeToString()
        val catalog = original.replace(
            "\"version\": \"0.2.0\",\n      \"engine\": \">=0.1.0\"",
            "\"version\": \"0.2.0\",\n      \"engine\": \">=0.2.0\"",
        )
        check(catalog != original) { "the fixture's core.notes entry changed" }
        val digest = { text: String -> Digests.hex(Fixtures.sha256(text.toByteArray())) }
        val feed = Fixtures.updateJson.decodeToString().replace(digest(original), digest(catalog))
        check(feed != Fixtures.updateJson.decodeToString()) { "the fixture feed no longer names the catalog's digest" }
        http.serve(UpdateSources.BETA_URL, feed.toByteArray(), etag = etagOf(feed.toByteArray()))
        http.serve(Fixtures.CATALOG_URL, catalog.toByteArray())
        http.serve(Fixtures.APK_URL, Fixtures.apk)
    }

    @Test
    fun `a download that does not match update json is deleted and reported`() = runBlocking {
        serveRelease()
        val updates = manager()
        updates.check()
        http.serve(Fixtures.APK_URL, "other bytes of the same length!!".toByteArray())
        assertEquals(AppUpdateStatus.Failed(AppFailure.VERIFICATION), updates.downloadApp())
        assertEquals(listOf("rejected 0.2.0-beta.1"), notifier.posted)
        assertTrue(downloads.isEmpty())

        http.serve(Fixtures.APK_URL, Fixtures.apk + byteArrayOf(0))
        assertEquals(AppUpdateStatus.Failed(AppFailure.VERIFICATION), updates.downloadApp())
        assertTrue(downloads.isEmpty())
        assertFalse(updates.installApp(interactive = true))
        assertTrue(installer.calls.isEmpty())

        http.status(Fixtures.APK_URL, 404)
        assertEquals(AppUpdateStatus.Failed(AppFailure.NOT_FOUND), updates.downloadApp())
    }

    @Test
    fun `an APK signed with another key is deleted and reported`() = runBlocking {
        serveRelease()
        apkInfo = ApkInfo(PACKAGE, 20031, setOf("0".repeat(64)))
        val updates = manager()
        updates.check()
        assertEquals(AppUpdateStatus.Failed(AppFailure.VERIFICATION), updates.downloadApp())
        assertEquals(listOf("rejected 0.2.0-beta.1"), notifier.posted)
        assertTrue(downloads.isEmpty())
        assertFalse(updates.installApp(interactive = true))
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun `a file changed after the download is not installed`() = runBlocking {
        serveRelease()
        val updates = manager()
        updates.check()
        assertEquals(AppUpdateStatus.Ready, updates.downloadApp())
        downloads.single().writeBytes("other bytes of the same length!!".toByteArray())
        assertFalse(updates.installApp(interactive = true))
        assertTrue(installer.calls.isEmpty())
        assertTrue(downloads.isEmpty())
        assertEquals(listOf("rejected 0.2.0-beta.1"), notifier.posted)
    }

    @Test
    fun `a release signed with another key is not even downloaded`() = runBlocking {
        serveRelease()
        // A pre-release signed with the throwaway test key (docs/dev/release.md) offered to the release build.
        val updates = manager(FakeApp(signerDigests = setOf("1".repeat(64))))
        updates.runScheduled()
        assertEquals(AppUpdateStatus.SignedByAnotherKey, updates.state.value.app?.status)
        assertNull(updates.downloadApp(force = true))
        assertFalse(Fixtures.APK_URL in http.urls)
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun `Obtainium and other installers keep their updates`() = runBlocking {
        serveRelease()
        val app = FakeApp(installerInfo = InstallerInfo("dev.imranr.obtainium", "Obtainium", systemApp = false))
        val updates = manager(app)
        assertTrue(updates.runScheduled())
        assertEquals(UpdateOwner.Obtainium, updates.state.value.owner)
        assertEquals("what is new is still shown", "0.2.0-beta.1", updates.state.value.app?.version)
        assertNull(updates.downloadApp(force = true))
        assertFalse(updates.installApp(interactive = true))
        assertFalse(Fixtures.APK_URL in http.urls)
        assertTrue(installer.calls.isEmpty())
        assertTrue(notifier.posted.none { it.contains("0.2.0-beta.1") })

        app.installerInfo = InstallerInfo("com.android.vending", "Google Play", systemApp = true)
        updates.refresh()
        assertEquals(UpdateOwner.OtherInstaller("com.android.vending", "Google Play"), updates.state.value.owner)
        assertNull(updates.downloadApp(force = true))
    }

    @Test
    fun `ask mode notifies once and downloads nothing`() = runBlocking {
        settings.value = UpdateSettings(mode = UpdateMode.ASK, channel = UpdateChannel.BETA)
        serveRelease()
        val updates = manager()
        updates.runScheduled()
        updates.runScheduled()
        assertEquals(listOf("available 0.2.0-beta.1", "packs 2"), notifier.posted)
        assertFalse(Fixtures.APK_URL in http.urls)
        assertTrue(installer.calls.isEmpty())
    }

    @Test
    fun `with Wi-Fi only, a metered network waits for Wi-Fi`() = runBlocking {
        network.unmetered = false
        serveRelease()
        val updates = manager()
        updates.check()
        assertEquals(AppUpdateStatus.WaitingForWifi, updates.downloadApp())
        assertEquals(1, scheduler.waitingForWifi)
        assertFalse(Fixtures.APK_URL in http.urls)
        assertEquals("the user may insist", AppUpdateStatus.Ready, updates.downloadApp(force = true))

        settings.value = settings.value.copy(wifiOnly = false)
        val again = manager()
        File(folder.root, "updates/downloads").deleteRecursively()
        again.check()
        assertEquals(AppUpdateStatus.Ready, again.downloadApp())
        assertEquals(1, scheduler.waitingForWifi)
    }

    /** Waits for work running on other threads ([UpdateManager.start]). */
    private fun eventually(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(10)
        }
    }
}
