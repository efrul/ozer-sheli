package io.github.efrul.ozersheli.executors

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ScreenTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/** What `usage.time` asks of the phone. */
interface UsageSource {
    /** Milliseconds in front, by package; null without usage access. */
    fun byApp(from: Instant, to: Instant): Map<String, Long>?

    suspend fun apps(): List<AppEntry>

    /** The app that [query] names: a package or a name. */
    suspend fun find(query: String): AppEntry?

    /** The packages of the home screen, which is no app that anyone spends time in. */
    fun homes(): Set<String>
}

class AndroidUsage(private val context: Context, private val index: AppIndex, private val time: ScreenTime) :
    UsageSource {
    override fun byApp(from: Instant, to: Instant) = time.byApp(from, to)

    override suspend fun apps() = index.all()

    override suspend fun find(query: String) = index.resolve(query)

    override fun homes(): Set<String> = context.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
        PackageManager.MATCH_DEFAULT_ONLY,
    ).mapTo(HashSet()) { it.activityInfo.packageName }
}

/**
 * `usage.time { app?, day? }`: how long the phone, or one app of it, was used `today` or `yesterday` → `minutes`,
 * `text` ("היום הטלפון היה בשימוש שעתיים ו-10 דקות. הכי הרבה: וואטסאפ, 50 דקות."), and without `app` `items`, the apps
 * that were used for a minute or more, the longest first (`name`, `detail`). Without usage access it fails with
 * [MissingAccess.reason].
 */
class UsageTime(private val source: UsageSource) : Builtin {
    override val id = "usage.time"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val today = context.now.toLocalDate()
        val yesterday = Args.string(args, "day") == "yesterday"
        val day = if (yesterday) today.minusDays(1) else today
        val from = day.atStartOfDay(context.zone).toInstant()
        val to = if (yesterday) {
            today.atStartOfDay(context.zone).toInstant()
        } else {
            context.now.atZone(context.zone).toInstant()
        }
        val said = if (yesterday) "אתמול" else "היום"
        val app = Args.string(args, "app")?.let {
            source.find(it) ?: return BuiltinResult.fail("usage.time: not_found")
        }
        val times = withContext(Dispatchers.IO) { source.byApp(from, to) }
            ?: return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.PACKAGE_USAGE_STATS))
        if (app != null) {
            val time = times[app.packageName] ?: 0L
            val text = if (time == 0L) {
                "$said ${app.label} לא הייתה פתוחה."
            } else {
                "$said ${app.label} הייתה פתוחה ${length(time)}."
            }
            return BuiltinResult(data = mapOf("minutes" to time / MINUTE, "text" to text))
        }
        val total = times.values.sum()
        if (total < MINUTE) {
            return BuiltinResult(data = mapOf("minutes" to 0, "text" to "$said כמעט לא היה שימוש בטלפון."))
        }
        val labels = source.apps().associate { it.packageName to it.label }
        val homes = source.homes()
        val most = times.entries.filter { it.value >= MINUTE && it.key in labels && it.key !in homes }
            .sortedByDescending { it.value }
        val named = most.take(NAMED).joinToString("; ") { "${labels[it.key]}, ${length(it.value)}" }
        val text = "$said הטלפון היה בשימוש ${length(total)}." + if (most.isEmpty()) "" else "\nהכי הרבה: $named."
        return BuiltinResult(
            data = mapOf(
                "minutes" to total / MINUTE,
                "text" to text,
                "items" to most.take(ROWS).map { mapOf("name" to labels[it.key], "detail" to length(it.value)) },
            ),
        )
    }

    private fun length(millis: Long): String =
        if (millis < MINUTE) "פחות מדקה" else HebrewText.duration(millis / MINUTE * 60)

    private companion object {
        const val MINUTE = 60_000L
        const val NAMED = 3
        const val ROWS = 8
    }
}
