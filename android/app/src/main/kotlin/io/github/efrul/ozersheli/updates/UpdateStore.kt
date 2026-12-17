package io.github.efrul.ozersheli.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Why the last check failed. */
@Serializable
enum class CheckErrorKind {
    /** No connection, a timeout, or the server dropped the connection. */
    NETWORK,

    /**
     * github.com answered 401, 403 or 404: the channel has no feed yet (the stable channel has none before the first
     * final release, updates.md §2), or the repository is private. GitHub answers the same for both. The name is
     * from when the repository was private; it stays, because `state.json` stores it.
     */
    PRIVATE_REPOSITORY,

    /** A custom source answered 404. */
    NOT_FOUND,

    /** Any other HTTP status. */
    HTTP,

    /** `update.json` is malformed, or its values are invalid. */
    BAD_FEED,

    /** `update.json` is in a format this version cannot read. */
    UNSUPPORTED_FORMAT,

    /** `catalog.json` could not be downloaded, does not match its SHA-256 in `update.json`, or is malformed. */
    BAD_CATALOG,

    /** The configured source is not an https URL (or is the GitHub API). */
    BAD_SOURCE,
}

@Serializable
data class CheckError(val kind: CheckErrorKind, val code: Int? = null)

/** The last `update.json` received, kept for `If-None-Match`: a 304 reuses [body]. Per URL, so per channel. */
@Serializable
data class CachedFeed(val url: String, val etag: String? = null, val body: String)

/** The last `catalog.json`, reused while `update.json` names the same [sha256]: an unchanged feed downloads nothing. */
@Serializable
data class CachedCatalog(val sha256: String, val body: String)

/** A downloaded APK whose size and SHA-256 were checked. Its signer is checked again before every install. */
@Serializable
data class DownloadedApk(val version: String, val versionCode: Long, val path: String, val sha256: String)

/** What the update checker remembers between runs. */
@Serializable
data class UpdateRecord(
    val lastCheckAt: Long? = null,
    val lastError: CheckError? = null,
    val feed: CachedFeed? = null,
    val catalog: CachedCatalog? = null,
    val downloaded: DownloadedApk? = null,
    /** The newest app versionCode a notification was posted for, so a daily check does not repeat it. */
    val notifiedVersionCode: Long? = null,
    /** The pack updates (`id@version`) a notification was posted for. */
    val notifiedPacks: List<String> = emptyList(),
    /** Pack versions (`id@version`) the user went back from: automatic mode does not install them again. */
    val declinedPacks: List<String> = emptyList(),
)

/**
 * [UpdateRecord] in `state.json` under [dir] (`noBackupFilesDir/updates`: a cache that should not move to another
 * device with a backup). Writes go to a temporary file first and then replace the old one.
 */
class UpdateStore(val dir: File) {
    private val file = File(dir, "state.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val mutex = Mutex()
    private var cached: UpdateRecord? = null

    suspend fun read(): UpdateRecord = mutex.withLock { load() }

    /** Applies [change] and saves the result. A failed save keeps the change in memory only. */
    suspend fun update(change: (UpdateRecord) -> UpdateRecord): UpdateRecord = mutex.withLock {
        val next = change(load())
        cached = next
        withContext(Dispatchers.IO) {
            try {
                dir.mkdirs()
                val temporary = File(dir, "state.json.tmp")
                temporary.writeText(json.encodeToString(UpdateRecord.serializer(), next))
                if (!temporary.renameTo(file)) {
                    file.delete()
                    if (!temporary.renameTo(file)) throw IOException("cannot replace $file")
                }
            } catch (_: IOException) {
                // The state is a cache; the next check rebuilds it.
            }
        }
        next
    }

    private suspend fun load(): UpdateRecord = cached ?: withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString(UpdateRecord.serializer(), file.readText()) }.getOrNull() ?: UpdateRecord()
    }.also { cached = it }
}
