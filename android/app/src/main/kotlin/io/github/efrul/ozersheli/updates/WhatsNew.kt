package io.github.efrul.ozersheli.updates

import android.content.Context
import android.content.res.AssetManager
import io.github.efrul.ozersheli.data.prefs.KnownChanges
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.ui.about.Change
import io.github.efrul.ozersheli.ui.about.Changelog
import io.github.efrul.ozersheli.ui.about.Release
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * "מה חדש" (docs/design/screens.md §12): the changes of every version, and those that came with the last update.
 *
 * An update is told by the time of the installation, and what is new in it by the changes themselves: a trial build has
 * the number of the version before it. The changelog is read only after an update and in its own screen, and not
 * whenever the app starts.
 */
class WhatsNew(
    private val assets: AssetManager,
    private val settings: SettingsRepository,
    private val install: Install,
) {
    /** When the app was installed and when it was last updated, as [android.content.pm.PackageInfo] has it. */
    data class Install(val first: Long, val last: Long) {
        companion object {
            fun of(context: Context): Install = context.packageManager.getPackageInfo(context.packageName, 0)
                .let { Install(it.firstInstallTime, it.lastUpdateTime) }
        }
    }

    /** Every version with its changes, the last one first, and the changes that came with the last update. */
    data class News(val releases: List<Release>, val fresh: List<Change>)

    private val updating = Mutex()

    /** What the last update brought, for the notice on the dashboard; empty once it was read or put away. */
    val notice: Flow<List<Change>> = flow {
        val known = known()
        val fresh = if (known.read) emptyList() else releases().since(known.before)
        emitAll(settings.knownChanges.map { if (it?.read == false) fresh else emptyList() })
    }.flowOn(Dispatchers.Default)

    suspend fun news(): News {
        val releases = releases()
        return News(releases, releases.since(known().before))
    }

    /** The notice was read, or put away. The screen goes on marking what is new until the next update. */
    suspend fun dismiss() = updating.withLock {
        settings.knownChanges.first()?.let { settings.setKnownChanges(it.copy(read = true)) }
    }

    /** What was known before the last update. The first call after one keeps it, for as long as this version is here. */
    private suspend fun known(): KnownChanges = updating.withLock {
        val known = settings.knownChanges.first()
        if (known?.update == install.last) return@withLock known
        val now = releases().firstOrNull()?.changes.orEmpty().mapTo(HashSet()) { it.id }
        val new = install.first == install.last
        val next = KnownChanges(
            update = install.last,
            // Nothing is new in a new installation, since everything is.
            before = known?.now ?: if (new) now else emptySet(),
            now = now,
            read = new && known == null,
        )
        settings.setKnownChanges(next)
        next
    }

    private suspend fun releases(): List<Release> = withContext(Dispatchers.IO) {
        runCatching { assets.open(Changelog.ASSET).bufferedReader().use { Changelog.parse(it.readText()) } }
            .getOrDefault(emptyList())
    }
}

/**
 * What is new to someone who knew these changes: whole versions, down to the one that some of them are from, and in it
 * those that were added since. Without one that is [known], the last version.
 */
internal fun List<Release>.since(known: Set<String>): List<Change> {
    val last = indexOfFirst { release -> release.changes.any { it.id in known } }
    if (last < 0) return firstOrNull()?.changes.orEmpty()
    return take(last + 1).flatMap { it.changes }.filter { it.id !in known }
}
