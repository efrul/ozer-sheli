package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.packs.InstalledPack
import io.github.efrul.ozersheli.packs.PackReader
import io.github.efrul.ozersheli.packs.PackStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock

/** Where a new app version stands. */
sealed interface AppUpdateStatus {
    /** Offered; nothing downloaded yet. */
    data object Available : AppUpdateStatus

    /** "Wi-Fi only" is on and the network is metered: a background download waits for Wi-Fi. */
    data object WaitingForWifi : AppUpdateStatus

    data class Downloading(val progress: Float) : AppUpdateStatus

    /** Downloaded and verified (size, SHA-256, signer): ready to install. */
    data object Ready : AppUpdateStatus

    data object Installing : AppUpdateStatus

    /** The new version's minSdk is above this device's Android. */
    data class NeedsNewerAndroid(val minSdk: Int) : AppUpdateStatus

    /** `app.signer` is not the installed app's certificate: Android would refuse it, so it is not downloaded. */
    data object SignedByAnotherKey : AppUpdateStatus

    data class Failed(val reason: AppFailure) : AppUpdateStatus
}

enum class AppFailure {
    /** No network, or the server failed. */
    DOWNLOAD,

    /** The file is not on the server, or needs a login (a private repository). */
    NOT_FOUND,

    /** Size, SHA-256, package, version or signer did not match: the file was deleted. */
    VERIFICATION,

    /** The system installer failed. */
    INSTALL,
}

data class AppUpdate(
    val version: String,
    val versionCode: Long,
    val size: Long,
    val notesUrl: String?,
    val status: AppUpdateStatus,
)

data class PackUpdateItem(
    val id: String,
    val title: String,
    val installedVersion: String,
    val version: String,
    val signed: Boolean,
    /** The version in use is the one inside the APK. */
    val builtin: Boolean,
    val busy: Boolean = false,
    val failure: PackRejection? = null,
)

/** Everything the "עדכונים" screen shows, kept current by [UpdateManager]. */
data class UpdatesState(
    val checking: Boolean = false,
    /** The last check that reached the server (an answer, even 304), in epoch millis. */
    val lastCheckAt: Long? = null,
    val error: CheckError? = null,
    val owner: UpdateOwner = UpdateOwner.InApp(ownInstaller = false),
    /** A newer app version, or null. */
    val app: AppUpdate? = null,
    val packs: List<PackUpdateItem> = emptyList(),
)

sealed interface CheckResult {
    /** The checker is off: nothing was requested. */
    data object Disabled : CheckResult

    /** The server answered. [error] is set when only part of it failed (the pack catalog). */
    data class Checked(val error: CheckError?) : CheckResult

    data class Failed(val error: CheckError) : CheckResult
}

/** How an install session ended (`PackageInstaller.STATUS_*`). */
enum class InstallOutcome { SUCCESS, PENDING_USER_ACTION, ABORTED, FAILED }

/** The updater's notifications (docs/platform/updates.md §5). [AndroidUpdateNotifier] posts them. */
interface UpdateNotifier {
    /** Mode "ask": a new version can be installed from the updates screen. */
    fun appAvailable(version: String)

    /** Downloaded and verified, but the user has to confirm: "הקישו להתקנה". */
    fun appReadyToInstall(version: String)

    /** The download did not match `update.json` or the installed app's certificate, and was deleted. */
    fun appRejected(version: String)

    fun appInstallFailed(version: String)

    /** Pack updates wait in the updates screen (mode "ask", or they need a review). */
    fun packsAvailable(count: Int)

    /** Pack updates were installed without asking (mode "automatic"). */
    fun packsUpdated(names: List<String>)

    /** The app notifications no longer apply (the new version is installed). */
    fun cancelApp()
}

/** Background work: the daily check, and a download that waits for Wi-Fi. [WorkUpdateScheduler] uses WorkManager. */
interface UpdateScheduler {
    /** A daily check on any network, or, for [UpdateMode.OFF], no background work at all. */
    fun schedule(mode: UpdateMode)

    fun downloadWhenUnmetered()
}

/**
 * The update checker (docs/platform/updates.md §4-§6, ADR-0007): reads `update.json` with `If-None-Match`, offers a
 * newer app (downloaded to `noBackupFilesDir`, checked, and installed with `PackageInstaller`) and newer packs (checked
 * with the pack signature and installed through [PackStore], the import pipeline).
 *
 * Privacy: requests carry only `User-Agent: OzerSheli/<version>` (and `If-None-Match`); in [UpdateMode.OFF] nothing is
 * requested at all. Everything that touches Android is behind an interface, so this class runs in plain JVM tests.
 */
class UpdateManager(
    private val settings: Flow<UpdateSettings>,
    private val store: UpdateStore,
    private val http: HttpClient,
    private val app: InstalledApp,
    private val packs: InstalledPacks,
    private val packReader: PackReader,
    private val packStore: PackStore,
    private val apkInspector: ApkInspector,
    private val installer: AppInstallBackend,
    private val network: NetworkStatus,
    private val notifier: UpdateNotifier,
    private val scheduler: UpdateScheduler,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val downloader = Downloader(http) { userAgent }
    private val userAgent: String get() = UpdateRequests.userAgent(app.versionName)
    private val downloads = File(store.dir, "downloads")
    private val checkMutex = Mutex()
    private val appMutex = Mutex()
    private val packMutex = Mutex()
    private val mutableState = MutableStateFlow(UpdatesState())

    val state: StateFlow<UpdatesState> = mutableState.asStateFlow()

    /** The installed app's versionName, as the screen shows it. */
    val currentVersion: String get() = app.versionName

    /** At app start: drops a download the installed app already caught up with, and keeps the schedule. */
    fun start(): Job = scope.launch {
        cleanUp()
        settings.map { it.mode }.distinctUntilChanged().collect { mode ->
            runCatching { scheduler.schedule(mode) }
            refresh()
        }
    }

    /** [check] in the background, for the screen and the "בדיקה עכשיו" button. */
    fun checkInBackground(): Job = scope.launch { check() }

    /**
     * Asks the server for `update.json` (and `catalog.json` when it changed), then refreshes [state]. A 304 reuses
     * the stored files, so an unchanged feed downloads nothing.
     */
    suspend fun check(): CheckResult = checkMutex.withLock {
        val config = settings.first()
        if (config.mode == UpdateMode.OFF) {
            refresh()
            return CheckResult.Disabled
        }
        val url = UpdateSources.feedUrl(config.channel, config.sourceUrl)
        if (!UpdateSources.isAllowed(url)) return fail(CheckError(CheckErrorKind.BAD_SOURCE))
        mutableState.update { it.copy(checking = true) }
        try {
            val record = store.read()
            val cached = record.feed?.takeIf { it.url == url }
            val feedFile = when (val fetched = fetch(url, cached?.etag, MAX_FEED_BYTES)) {
                is Fetched.NotModified -> cached ?: return fail(CheckError(CheckErrorKind.HTTP, 304))
                is Fetched.Body -> CachedFeed(url, fetched.etag, fetched.bytes.toString(Charsets.UTF_8))
                is Fetched.Failure -> return fail(fetched.error(url))
            }
            val feed = try {
                FeedParser.parseUpdate(feedFile.body.toByteArray())
            } catch (e: FeedException) {
                val kind = when (e.reason) {
                    FeedException.Reason.UNSUPPORTED_FORMAT -> CheckErrorKind.UNSUPPORTED_FORMAT
                    FeedException.Reason.MALFORMED -> CheckErrorKind.BAD_FEED
                }
                return fail(CheckError(kind))
            }
            if (feed.problems().isNotEmpty()) return fail(CheckError(CheckErrorKind.BAD_FEED))
            val (catalog, catalogError) = loadCatalog(feed, record.catalog)
            store.update {
                it.copy(lastCheckAt = clock.millis(), lastError = catalogError, feed = feedFile, catalog = catalog)
            }
            refresh()
            CheckResult.Checked(catalogError)
        } finally {
            mutableState.update { it.copy(checking = false) }
        }
    }

    /**
     * Downloads the offered app version and checks it (size, SHA-256, package, version, signer). With "Wi-Fi only"
     * on a metered network it waits for Wi-Fi instead, unless [force]. Returns the resulting status.
     */
    suspend fun downloadApp(force: Boolean = false): AppUpdateStatus? = appMutex.withLock {
        val config = settings.first()
        if (config.mode == UpdateMode.OFF) return null
        val release = offeredRelease() ?: return null
        val record = store.read()
        record.downloaded?.takeIf { it.versionCode == release.versionCode && File(it.path).isFile }?.let {
            return setAppStatus(release.versionCode, AppUpdateStatus.Ready)
        }
        if (config.wifiOnly && !force && !network.isUnmetered()) {
            runCatching { scheduler.downloadWhenUnmetered() }
            return setAppStatus(release.versionCode, AppUpdateStatus.WaitingForWifi)
        }
        setAppStatus(release.versionCode, AppUpdateStatus.Downloading(0f))
        val target = File(downloads, "ozer-sheli-${release.versionCode}.apk")
        val result = withContext(io) {
            downloads.listFiles().orEmpty().filter { it.isFile && it != target }.forEach { it.delete() }
            downloader.download(release.url, release.size, release.sha256, target) { progress ->
                setAppStatus(release.versionCode, AppUpdateStatus.Downloading(progress))
            }
        }
        val failure = when (result) {
            is DownloadResult.Done -> null

            is DownloadResult.Failed -> when (result.reason) {
                DownloadFailure.NOT_FOUND -> AppFailure.NOT_FOUND
                DownloadFailure.SIZE_MISMATCH, DownloadFailure.SHA256_MISMATCH -> AppFailure.VERIFICATION
                DownloadFailure.NETWORK, DownloadFailure.HTTP -> AppFailure.DOWNLOAD
            }
        }
        if (failure == AppFailure.VERIFICATION) notifier.appRejected(release.version)
        if (failure != null) return setAppStatus(release.versionCode, AppUpdateStatus.Failed(failure))
        if (verifyApk(target, release) != ApkCheck.OK) {
            target.delete()
            notifier.appRejected(release.version)
            return setAppStatus(release.versionCode, AppUpdateStatus.Failed(AppFailure.VERIFICATION))
        }
        val sha256 = Digests.normalize(release.sha256) ?: ""
        store.update {
            it.copy(downloaded = DownloadedApk(release.version, release.versionCode, target.path, sha256))
        }
        setAppStatus(release.versionCode, AppUpdateStatus.Ready)
    }

    /**
     * Installs the downloaded version, after checking the file once more. Silent when [SilentUpdatePolicy] allows it
     * and [allowSilent]; otherwise the system asks the user. Never installs over another installer (Obtainium).
     */
    suspend fun installApp(interactive: Boolean, allowSilent: Boolean = true): Boolean = appMutex.withLock {
        if (settings.first().mode == UpdateMode.OFF) return false
        val owner = owner()
        if (owner !is UpdateOwner.InApp) return false
        val release = offeredRelease() ?: return false
        val downloaded = store.read().downloaded?.takeIf { it.versionCode == release.versionCode } ?: return false
        val file = File(downloaded.path)
        val intact = withContext(io) { file.isFile && Downloader.sha256(file) == downloaded.sha256 }
        if (!intact || verifyApk(file, release) != ApkCheck.OK) {
            file.delete()
            store.update { it.copy(downloaded = null) }
            notifier.appRejected(release.version)
            setAppStatus(release.versionCode, AppUpdateStatus.Failed(AppFailure.VERIFICATION))
            return false
        }
        val silent = allowSilent && SilentUpdatePolicy.allows(app, owner)
        setAppStatus(release.versionCode, AppUpdateStatus.Installing)
        return try {
            withContext(io) { installer.install(file, release.version, release.versionCode, silent, interactive) }
            true
        } catch (_: Exception) {
            // PackageInstaller throws IOException, SecurityException or IllegalStateException; all mean "not now".
            setAppStatus(release.versionCode, AppUpdateStatus.Failed(AppFailure.INSTALL))
            false
        }
    }

    /** What the install session reported (from `InstallStatusReceiver`). */
    suspend fun onInstallResult(version: String, outcome: InstallOutcome) {
        val versionCode = mutableState.value.app?.takeIf { it.version == version }?.versionCode ?: return
        when (outcome) {
            InstallOutcome.SUCCESS -> refresh()

            InstallOutcome.PENDING_USER_ACTION, InstallOutcome.ABORTED ->
                setAppStatus(versionCode, AppUpdateStatus.Ready)

            InstallOutcome.FAILED -> {
                setAppStatus(versionCode, AppUpdateStatus.Failed(AppFailure.INSTALL))
                notifier.appInstallFailed(version)
            }
        }
    }

    /** Downloads and checks the update of pack [id] (docs/platform/updates.md §6.1-§6.3); null when none is offered. */
    suspend fun preparePack(id: String): PackPreparation? = packMutex.withLock {
        if (settings.first().mode == UpdateMode.OFF) return null
        val update = offeredPacks().firstOrNull { it.entry.id == id } ?: return null
        setPackState(id, busy = true, failure = null)
        val prepared = withContext(io) { PackUpdates.prepare(update, downloader, packReader, File(downloads, "packs")) }
        setPackState(id, busy = false, failure = (prepared as? PackPreparation.Rejected)?.reason)
        prepared
    }

    /** Installs a prepared pack through the import pipeline, keeping the replaced version for a rollback. */
    suspend fun installPack(prepared: PackPreparation.Ready): InstalledPack? = packMutex.withLock {
        val id = prepared.update.entry.id
        setPackState(id, busy = true, failure = null)
        val installed = withContext(io) {
            try {
                packStore.install(prepared.candidate, clock.millis())
            } catch (_: IOException) {
                null
            }
        }
        setPackState(id, busy = false, failure = if (installed == null) PackRejection.DOWNLOAD else null)
        refresh()
        installed
    }

    /**
     * The user went back from [version] of pack [id] (a rollback, or removing the update of a built-in pack), so
     * automatic mode neither installs nor announces that version again. The updates screen still offers it, and a
     * newer version is a new offer.
     */
    suspend fun declinePack(id: String, version: String) {
        val key = "$id@$version"
        store.update { it.copy(declinedPacks = (it.declinedPacks - key + key).takeLast(MAX_DECLINED)) }
        refresh()
    }

    /**
     * The daily background run (WorkManager). [downloadOnly]: the run that waited for Wi-Fi, which skips the check.
     * Returns false when it should be retried later (no network).
     */
    suspend fun runScheduled(downloadOnly: Boolean = false): Boolean {
        val config = settings.first()
        if (config.mode == UpdateMode.OFF) return true
        if (!downloadOnly) {
            when (val result = check()) {
                is CheckResult.Failed -> return result.error.kind != CheckErrorKind.NETWORK
                CheckResult.Disabled -> return true
                is CheckResult.Checked -> Unit
            }
        }
        val update = mutableState.value.app?.takeIf { it.status.canProceed() }
        if (update != null && owner() is UpdateOwner.InApp) {
            if (config.mode == UpdateMode.AUTOMATIC || downloadOnly) {
                updateAppInBackground(update, silentAllowed = config.mode == UpdateMode.AUTOMATIC)
            } else {
                notifyOnce(update) { notifier.appAvailable(update.version) }
            }
        }
        if (!downloadOnly) updatePacksInBackground(config.mode)
        return true
    }

    /** Re-reads the stored feed and catalog and the installed versions, without the network. */
    suspend fun refresh() {
        val config = settings.first()
        val record = store.read()
        val owner = owner()
        if (config.mode == UpdateMode.OFF) {
            mutableState.update {
                it.copy(owner = owner, app = null, packs = emptyList(), error = null, lastCheckAt = record.lastCheckAt)
            }
            return
        }
        val url = UpdateSources.feedUrl(config.channel, config.sourceUrl)
        val feed = record.feed?.takeIf { it.url == url }?.let { parseFeed(it.body) }
        val app = feed?.app?.takeIf { it.versionCode > this.app.versionCode }?.let { release ->
            AppUpdate(release.version, release.versionCode, release.size, release.notes, baseStatus(release, record))
        }
        val catalog = feed?.packs?.let { ref ->
            record.catalog?.takeIf { it.sha256 == Digests.normalize(ref.sha256) }?.let { parseCatalog(it.body) }
        }
        val offered = catalog?.let { offered(it) }.orEmpty()
        mutableState.update { current ->
            val previousApp = current.app
            val keepStatus = previousApp != null && app != null && previousApp.versionCode == app.versionCode &&
                previousApp.status.isTransient()
            current.copy(
                lastCheckAt = record.lastCheckAt,
                error = record.lastError,
                owner = owner,
                app = if (keepStatus) app?.copy(status = previousApp.status) else app,
                packs = offered.map { update ->
                    val old = current.packs.firstOrNull {
                        it.id == update.entry.id && it.version == update.entry.version
                    }
                    PackUpdateItem(
                        id = update.entry.id,
                        title = update.entry.title,
                        installedVersion = update.installed.version,
                        version = update.entry.version,
                        signed = update.entry.signed,
                        builtin = update.installed.builtin,
                        busy = old?.busy ?: false,
                        failure = old?.failure,
                    )
                },
            )
        }
    }

    private suspend fun updateAppInBackground(update: AppUpdate, silentAllowed: Boolean) {
        val status = if (update.status == AppUpdateStatus.Ready) update.status else downloadApp(force = false)
        if (status != AppUpdateStatus.Ready) return
        val owner = owner()
        if (silentAllowed && owner is UpdateOwner.InApp && SilentUpdatePolicy.allows(app, owner)) {
            installApp(interactive = false)
        } else {
            notifyOnce(update) { notifier.appReadyToInstall(update.version) }
        }
    }

    private suspend fun updatePacksInBackground(mode: UpdateMode) {
        val declined = store.read().declinedPacks.toSet()
        val items = mutableState.value.packs.filter { "${it.id}@${it.version}" !in declined }
        if (items.isEmpty()) return
        val waiting = if (mode == UpdateMode.AUTOMATIC) {
            val installed = mutableListOf<String>()
            val review = mutableListOf<PackUpdateItem>()
            for (item in items) {
                when (val prepared = preparePack(item.id)) {
                    is PackPreparation.Ready -> if (prepared.review.isEmpty()) {
                        installPack(prepared)?.let { installed += item.title }
                    } else {
                        review += item
                    }

                    else -> Unit
                }
            }
            if (installed.isNotEmpty()) notifier.packsUpdated(installed)
            review
        } else {
            items
        }
        val keys = waiting.map { "${it.id}@${it.version}" }.sorted()
        if (keys.isEmpty() || store.read().notifiedPacks == keys) return
        notifier.packsAvailable(keys.size)
        store.update { it.copy(notifiedPacks = keys) }
    }

    private suspend fun notifyOnce(update: AppUpdate, post: () -> Unit) {
        if (store.read().notifiedVersionCode == update.versionCode) return
        post()
        store.update { it.copy(notifiedVersionCode = update.versionCode) }
    }

    private suspend fun cleanUp() {
        val downloaded = store.read().downloaded
        if (downloaded != null && downloaded.versionCode <= app.versionCode) {
            withContext(io) { downloads.deleteRecursively() }
            store.update { it.copy(downloaded = null) }
            runCatching { notifier.cancelApp() }
        }
    }

    private suspend fun loadCatalog(feed: UpdateFeed, cached: CachedCatalog?): Pair<CachedCatalog?, CheckError?> {
        val ref = feed.packs ?: return null to null
        val sha256 = Digests.normalize(ref.sha256) ?: return null to CheckError(CheckErrorKind.BAD_CATALOG)
        if (cached?.sha256 == sha256) return cached to null
        return when (val fetched = fetch(ref.url, null, MAX_CATALOG_BYTES)) {
            is Fetched.Body -> {
                val bytes = fetched.bytes
                val matches = Digests.hex(MessageDigest.getInstance("SHA-256").digest(bytes)) == sha256
                if (matches && parseCatalog(bytes.toString(Charsets.UTF_8)) != null) {
                    CachedCatalog(sha256, bytes.toString(Charsets.UTF_8)) to null
                } else {
                    cached to CheckError(CheckErrorKind.BAD_CATALOG)
                }
            }

            is Fetched.Failure -> cached to CheckError(CheckErrorKind.BAD_CATALOG, fetched.code)

            Fetched.NotModified -> cached to CheckError(CheckErrorKind.BAD_CATALOG, 304)
        }
    }

    private sealed interface Fetched {
        data object NotModified : Fetched

        class Body(val bytes: ByteArray, val etag: String?) : Fetched

        class Failure(val code: Int?) : Fetched {
            fun error(url: String): CheckError {
                val kind = when {
                    code == null -> CheckErrorKind.NETWORK
                    code in NOT_FOUND_CODES && UpdateSources.isGitHub(url) -> CheckErrorKind.PRIVATE_REPOSITORY
                    code == 404 -> CheckErrorKind.NOT_FOUND
                    else -> CheckErrorKind.HTTP
                }
                return CheckError(kind, code)
            }
        }
    }

    private suspend fun fetch(url: String, etag: String?, maxBytes: Int): Fetched = withContext(io) {
        if (!UpdateSources.isAllowed(url)) return@withContext Fetched.Failure(0)
        try {
            http.get(HttpRequest(url, UpdateRequests.headers(userAgent, etag))).use { response ->
                when {
                    response.code == 304 -> Fetched.NotModified

                    response.code == 200 && response.body != null -> {
                        val bytes = response.body.readNBytesCompat(maxBytes + 1)
                        val tooLarge = bytes.size > maxBytes
                        if (tooLarge) Fetched.Failure(413) else Fetched.Body(bytes, response.header("ETag"))
                    }

                    else -> Fetched.Failure(response.code)
                }
            }
        } catch (_: IOException) {
            Fetched.Failure(null)
        }
    }

    /** Keeps [error] for the screen; a check the server answered (even with an error) still counts as the last one. */
    private suspend fun fail(error: CheckError): CheckResult.Failed {
        val answered = error.kind != CheckErrorKind.NETWORK && error.kind != CheckErrorKind.BAD_SOURCE
        store.update { it.copy(lastError = error, lastCheckAt = if (answered) clock.millis() else it.lastCheckAt) }
        refresh()
        return CheckResult.Failed(error)
    }

    private fun owner(): UpdateOwner {
        val installer = runCatching { app.installer() }.getOrNull()
        return UpdateOwnership.classify(app.packageName, installer)
    }

    /** The app version that can be downloaded and installed now, or null. */
    private suspend fun offeredRelease(): AppRelease? {
        if (owner() !is UpdateOwner.InApp) return null
        val config = settings.first()
        val url = UpdateSources.feedUrl(config.channel, config.sourceUrl)
        val feed = store.read().feed?.takeIf { it.url == url }?.let { parseFeed(it.body) } ?: return null
        val release = feed.app
        return release.takeIf {
            it.versionCode > app.versionCode && it.minSdk <= app.sdkInt && !signedByAnotherKey(it)
        }
    }

    private suspend fun offeredPacks(): List<PackUpdate> {
        val config = settings.first()
        val record = store.read()
        val url = UpdateSources.feedUrl(config.channel, config.sourceUrl)
        val feed = record.feed?.takeIf { it.url == url }?.let { parseFeed(it.body) } ?: return emptyList()
        val ref = feed.packs ?: return emptyList()
        val cached = record.catalog?.takeIf { it.sha256 == Digests.normalize(ref.sha256) }
        val catalog = cached?.let { parseCatalog(it.body) }
        return catalog?.let { offered(it) }.orEmpty()
    }

    private suspend fun offered(catalog: PackCatalog): List<PackUpdate> {
        val engine = SemVer.parse(app.versionName)?.release() ?: return emptyList()
        val installed = withContext(io) { runCatching { packs.list() }.getOrDefault(emptyList()) }
        return PackUpdates.available(catalog, installed, engine)
    }

    private fun baseStatus(release: AppRelease, record: UpdateRecord): AppUpdateStatus = when {
        release.minSdk > app.sdkInt -> AppUpdateStatus.NeedsNewerAndroid(release.minSdk)

        signedByAnotherKey(release) -> AppUpdateStatus.SignedByAnotherKey

        record.downloaded?.versionCode == release.versionCode && File(record.downloaded.path).isFile ->
            AppUpdateStatus.Ready

        else -> AppUpdateStatus.Available
    }

    private fun signedByAnotherKey(release: AppRelease): Boolean {
        val signer = release.signer?.let(Digests::normalize) ?: return false
        val installed = runCatching { app.signers() }.getOrDefault(emptySet())
        return installed.isNotEmpty() && signer !in installed
    }

    private suspend fun verifyApk(file: File, release: AppRelease): ApkCheck {
        val info = withContext(io) { apkInspector.inspect(file) }
        return ApkVerifier.check(info, app, release.versionCode, release.signer)
    }

    private fun setAppStatus(versionCode: Long, status: AppUpdateStatus): AppUpdateStatus {
        mutableState.update { state ->
            val update = state.app?.takeIf { it.versionCode == versionCode } ?: return@update state
            state.copy(app = update.copy(status = status))
        }
        return status
    }

    private fun setPackState(id: String, busy: Boolean, failure: PackRejection?) {
        mutableState.update { state ->
            state.copy(packs = state.packs.map { if (it.id == id) it.copy(busy = busy, failure = failure) else it })
        }
    }

    private fun parseFeed(body: String): UpdateFeed? =
        runCatching { FeedParser.parseUpdate(body.toByteArray()) }.getOrNull()?.takeIf { it.problems().isEmpty() }

    private fun parseCatalog(body: String): PackCatalog? =
        runCatching { FeedParser.parseCatalog(body.toByteArray()) }.getOrNull()

    /** False when this version cannot be installed here at all (newer Android, another signing key). */
    private fun AppUpdateStatus.canProceed(): Boolean =
        this !is AppUpdateStatus.NeedsNewerAndroid && this != AppUpdateStatus.SignedByAnotherKey

    private fun AppUpdateStatus.isTransient(): Boolean = this is AppUpdateStatus.Downloading ||
        this == AppUpdateStatus.WaitingForWifi || this == AppUpdateStatus.Installing || this is AppUpdateStatus.Failed

    private companion object {
        const val MAX_FEED_BYTES = 256 * 1024
        const val MAX_CATALOG_BYTES = 2 * 1024 * 1024
        val NOT_FOUND_CODES = setOf(401, 403, 404)
        const val MAX_DECLINED = 100

        /** `InputStream.readNBytes` is Android 13+; this reads at most [limit] bytes on every version. */
        fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}
