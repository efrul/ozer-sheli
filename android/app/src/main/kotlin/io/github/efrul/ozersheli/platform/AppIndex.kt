package io.github.efrul.ozersheli.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A launchable app with the names people use for it. */
data class AppEntry(val packageName: String, val activity: String, val label: String, val aliases: List<String>) {
    val component: ComponentName get() = ComponentName(packageName, activity)
}

data class AppMatch(val app: AppEntry, val score: Double)

/**
 * Index of launcher apps for `apps.open` / `apps.find` (docs/skills-system/builtins.md). Matches labels and Hebrew
 * aliases ("וואטסאפ", "מפות"), ignoring niqqud, punctuation and case, with a small typo tolerance.
 */
class AppIndex(private val context: Context) {
    private val mutex = Mutex()
    private var cache: List<AppEntry>? = null

    suspend fun all(refresh: Boolean = false): List<AppEntry> = mutex.withLock {
        if (refresh || cache == null) cache = load()
        cache.orEmpty()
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

    /** The app for a package name, or the best label match. */
    suspend fun resolve(query: String): AppEntry? {
        val trimmed = query.trim()
        all().firstOrNull { it.packageName == trimmed }?.let { return it }
        return find(trimmed, limit = 1).firstOrNull()?.app
    }

    fun launchIntent(app: AppEntry): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    private suspend fun load(): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { info ->
                val pkg = info.activityInfo.packageName
                AppEntry(
                    packageName = pkg,
                    activity = info.activityInfo.name,
                    label = info.loadLabel(pm).toString(),
                    aliases = ALIASES[pkg].orEmpty(),
                )
            }
            .distinctBy { it.packageName to it.activity }
            .sortedBy { it.label }
    }

    companion object {
        private const val MIN_SCORE = 0.6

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
