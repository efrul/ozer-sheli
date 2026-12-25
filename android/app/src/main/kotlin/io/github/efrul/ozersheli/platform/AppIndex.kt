package io.github.efrul.ozersheli.platform

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.lexicon.AppAlias
import io.github.efrul.ozersheli.nlu.lexicon.AppAliases
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** A launchable app with the names people use for it. */
data class AppEntry(val packageName: String, val activity: String, val label: String, val aliases: List<String>) {
    val component: ComponentName get() = ComponentName(packageName, activity)

    /** One app may have several icons in the launcher, each a screen of its own ("טלפון", "אנשי קשר"). */
    val id: String get() = component.flattenToShortString()
}

data class AppMatch(val app: AppEntry, val score: Double)

/**
 * Index of launcher apps for `apps.open` / `apps.find` (docs/skills-system/builtins.md). Matches labels and Hebrew
 * aliases ("וואטסאפ", "מפות"), ignoring niqqud, punctuation and case, with a small typo tolerance. The aliases are
 * [ALIASES] and the names in the APK's `nlu/he/apps.json`, the same names `ozer test` treats as installed.
 *
 * It also gives the recognizer the names of the installed apps ([installedApps]): a request that is only one of them
 * opens the app (docs/nlu/stage1-rules.md §2.3).
 */
class AppIndex(private val context: Context, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val mutex = Mutex()
    private var cache: List<AppEntry>? = null

    /** The names of [cache], for the recognizer: none until the index first loads. */
    @Volatile
    private var names: InstalledApps = InstalledApps.NONE

    /** Whether there is a player, by the [names] that were there when it was asked. */
    @Volatile
    private var players: Pair<InstalledApps, Boolean>? = null

    suspend fun all(refresh: Boolean = false): List<AppEntry> = mutex.withLock {
        if (refresh || cache == null) {
            val loaded = load()
            cache = loaded
            names = namesOf(loaded)
        }
        cache.orEmpty()
    }

    /**
     * The labels and aliases of the installed apps, for every request the assistant reads: the same instance until the
     * apps change, and none before the index first loads ([start]).
     */
    fun installedApps(): InstalledApps = names

    /**
     * Loads the index in [scope] and keeps it current: installing, updating or removing an app loads it again, so the
     * next request knows the new name. [io.github.efrul.ozersheli.OzerApp] calls it once.
     */
    fun start(scope: CoroutineScope) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scope.launch { all(refresh = true) }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        // System broadcasts reach a receiver that is not exported.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch { all() }
    }

    fun invalidate() {
        cache = null
    }

    suspend fun find(query: String, limit: Int = 5): List<AppMatch> {
        val key = normalize(query)
        if (key.isEmpty()) return emptyList()
        return all()
            .map { AppMatch(it, score(key, it)) }
            .filter { it.score >= MIN_SCORE }
            .sortedByDescending { it.score }
            .take(limit)
    }

    /** The app for a package name, or for one of its launcher screens ([AppEntry.id]), or the best label match. */
    suspend fun resolve(query: String): AppEntry? {
        val trimmed = query.trim()
        val apps = all()
        apps.firstOrNull { it.id == trimmed }?.let { return it }
        apps.firstOrNull { it.packageName == trimmed.substringBefore('/') }?.let { return it }
        return find(trimmed, limit = 1).firstOrNull()?.app
    }

    /** The apps that take [intent], such as every maps app for a place; this one is not among them. */
    suspend fun taking(intent: Intent): List<AppEntry> {
        val packages = withContext(io) {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapTo(HashSet()) { it.activityInfo.packageName }
        }
        return all().filter { it.packageName in packages }.distinctBy { it.packageName }
    }

    /** Whether an app of the phone can be told to play: it has a media service, or takes the keys of headphones. */
    suspend fun hasPlayer(): Boolean {
        val known = players
        val apps = installedApps()
        if (known?.first === apps) return known.second
        return withContext(io) {
            val pm = context.packageManager
            val services = pm.queryIntentServices(Intent(MEDIA_SERVICE), 0).map { it.serviceInfo.packageName }
            val receivers = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0)
                .map { it.activityInfo.packageName }
            (services + receivers).any { it != context.packageName }
        }.also { players = apps to it }
    }

    fun launchIntent(app: AppEntry): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    private suspend fun load(): List<AppEntry> = withContext(io) {
        val pm = context.packageManager
        val spoken = spokenNames()
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { info ->
                val pkg = info.activityInfo.packageName
                AppEntry(
                    packageName = pkg,
                    activity = info.activityInfo.name,
                    label = info.loadLabel(pm).toString(),
                    aliases = (ALIASES[pkg].orEmpty() + spoken[pkg].orEmpty()).distinct(),
                )
            }
            .distinctBy { it.packageName to it.activity }
            .sortedBy { it.label }
    }

    /** The names in the APK's `apps.json` ([AppAliases]) by package; none when the file cannot be read. */
    private fun spokenNames(): Map<String, List<String>> = try {
        val text = context.assets.open(APPS).use { it.readBytes().decodeToString() }
        spokenByPackage(AppAliases.parse(text))
    } catch (_: IOException) {
        emptyMap()
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }

    companion object {
        private const val MIN_SCORE = 0.6

        /** The action of a player's service (`MediaBrowserService`). */
        private const val MEDIA_SERVICE = "android.media.browse.MediaBrowserService"

        /** The spoken names of common apps, as the APK has `nlu-data/he/apps.yaml`. */
        private const val APPS = "nlu/he/apps.json"

        /** Each package of [aliases] with the names of its app. */
        internal fun spokenByPackage(aliases: List<AppAlias>): Map<String, List<String>> {
            val byPackage = HashMap<String, MutableList<String>>()
            for (alias in aliases) {
                for (pkg in alias.packages) byPackage.getOrPut(pkg) { ArrayList() } += alias.names
            }
            return byPackage
        }

        /** The names the recognizer knows [apps] by: each label and alias. */
        internal fun namesOf(apps: List<AppEntry>): InstalledApps =
            InstalledApps(apps.flatMap { listOf(it.label) + it.aliases })

        /** Hebrew names for common apps. Packs can add more later (`lexicon`). */
        val ALIASES: Map<String, List<String>> = mapOf(
            "com.whatsapp" to listOf("וואטסאפ", "ווטסאפ", "וואצאפ", "ווצאפ", "וואטסאפ עסקי"),
            "com.google.android.youtube" to listOf("יוטיוב", "יו טיוב"),
            "com.waze" to listOf("וייז", "ווייז", "waze"),
            "com.google.android.apps.maps" to listOf("מפות", "גוגל מפות"),
            "com.android.chrome" to listOf("כרום", "דפדפן", "גוגל כרום"),
            "com.google.android.gm" to listOf("ג׳ימייל", "גימייל", "מייל", "דואר"),
            "com.google.android.apps.photos" to listOf("תמונות", "גלריה", "גוגל תמונות"),
            "com.google.android.GoogleCamera" to listOf("מצלמה"),
            "com.android.camera" to listOf("מצלמה"),
            "com.android.camera2" to listOf("מצלמה"),
            "com.spotify.music" to listOf("ספוטיפיי", "ספוטיפי"),
            "com.instagram.android" to listOf("אינסטגרם", "אינסטה"),
            "com.facebook.katana" to listOf("פייסבוק"),
            "org.telegram.messenger" to listOf("טלגרם"),
            "com.android.settings" to listOf("הגדרות"),
            "com.google.android.calendar" to listOf("יומן", "לוח שנה", "גוגל יומן"),
            "com.google.android.deskclock" to listOf("שעון", "שעון מעורר"),
            "com.android.deskclock" to listOf("שעון", "שעון מעורר"),
            "com.google.android.dialer" to listOf("טלפון", "חייגן"),
            "com.android.dialer" to listOf("טלפון", "חייגן"),
            "com.google.android.apps.messaging" to listOf("הודעות", "מסרונים"),
            "com.google.android.contacts" to listOf("אנשי קשר"),
            "com.android.vending" to listOf("חנות", "חנות פליי", "גוגל פליי"),
            "com.google.android.calculator" to listOf("מחשבון"),
            "com.tranzmate" to listOf("מוביט"),
            "com.google.android.keep" to listOf("קיפ", "גוגל קיפ"),
            "com.google.android.apps.translate" to listOf("תרגום", "גוגל תרגום"),
            "com.google.android.apps.docs" to listOf("דרייב", "גוגל דרייב"),
            "org.thoughtcrime.securesms" to listOf("סיגנל"),
            "com.microsoft.teams" to listOf("טימס"),
            "us.zoom.videomeetings" to listOf("זום"),
            "com.netflix.mediaclient" to listOf("נטפליקס"),
            "com.android.documentsui" to listOf("קבצים"),
            "com.google.android.apps.nbu.files" to listOf("קבצים"),
        )

        fun normalize(text: String): String = HebrewText.normalize(text)
            .removePrefix("את ה").removePrefix("את ")
            .removePrefix("אפליקציית ").removePrefix("אפליקציה ").removePrefix("האפליקציה ")
            .removePrefix("ה")
            .trim()

        internal fun score(key: String, app: AppEntry): Double =
            Fuzzy.score(key, (listOf(app.label) + app.aliases).map { normalize(it) })
    }
}
