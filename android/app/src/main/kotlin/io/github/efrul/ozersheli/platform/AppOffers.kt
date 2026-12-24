package io.github.efrul.ozersheli.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/** One thing that an app opens for others: what it is called, the intent that opens it ([IntentText]), and its icon. */
@Immutable
data class AppOffer(
    val label: String,
    val intent: String,
    val detail: String? = null,
    /** A drawable of the app's own; 0 without one. */
    val icon: Int = 0,
)

/** A screen of an app that makes a shortcut of what is chosen there: "צ׳אט", "הוראות הגעה". */
@Immutable
data class ShortcutMaker(val label: String, val component: ComponentName) {
    /** What opens it. [AppOffers.made] reads its result. */
    val intent: Intent get() = Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(component)
}

/** All that one app opens for others. */
@Immutable
data class Offered(
    val shortcuts: List<AppOffer> = emptyList(),
    val makers: List<ShortcutMaker> = emptyList(),
    val screens: List<AppOffer> = emptyList(),
)

/**
 * What the installed apps open for others, to choose a step of an automation from (docs/platform/automation.md §10): the
 * fixed shortcuts of an app, as a long press on its icon shows them; the shortcuts it makes after a choice in it, which
 * launchers offer among their widgets; and its screens that are open to other apps. The shortcuts that an app adds while
 * it runs are only for the launcher.
 */
class AppOffers(private val context: Context, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val packages: PackageManager get() = context.packageManager

    suspend fun of(app: AppEntry): Offered = withContext(io) {
        Offered(
            shortcuts = runCatching { shortcuts(app) }.getOrDefault(emptyList()),
            makers = runCatching { makers(app) }.getOrDefault(emptyList()),
            screens = runCatching { screens(app) }.getOrDefault(emptyList()),
        )
    }

    /** The icon of [app], [size] pixels wide, as the launcher draws it. */
    suspend fun icon(app: AppEntry, size: Int): Bitmap? = drawn(size) { packages.getActivityIcon(app.component) }

    /** The icon of [offer], from the resources of [app]; null when it has none of its own. */
    suspend fun icon(app: AppEntry, offer: AppOffer, size: Int): Bitmap? = if (offer.icon == 0) {
        null
    } else {
        drawn(size) { packages.getDrawable(app.packageName, offer.icon, null) }
    }

    /**
     * What a [ShortcutMaker] answered, or null when it gave nothing that another app can open: some answer only the
     * launcher, since Android 8.
     */
    fun made(result: Intent?): AppOffer? = runCatching {
        val answer = result ?: return null
        val intent = IntentCompat.getParcelableExtra(answer, Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java)
        if (intent == null || !isOpen(intent)) return null
        AppOffer(answer.getCharSequenceExtra(Intent.EXTRA_SHORTCUT_NAME)?.toString().orEmpty(), IntentText.of(intent))
    }.getOrNull()

    /** The name of the screen that [intent] opens, with its app's; null when none does, or it is not for others. */
    suspend fun nameOf(intent: Intent): String? = withContext(io) {
        val found = runCatching { packages.resolveActivity(intent, 0) }.getOrNull()?.takeIf { it.activityInfo.isOpen() }
        found?.let {
            val name = it.loadLabel(packages).toString()
            val app = it.activityInfo.applicationInfo.loadLabel(packages).toString()
            if (app in name || app.isBlank()) name else "$name ($app)"
        }
    }

    private suspend fun drawn(size: Int, drawable: () -> Drawable?): Bitmap? = withContext(io) {
        runCatching { drawable()?.toBitmap(size, size) }.getOrNull()
    }

    private fun shortcuts(app: AppEntry): List<AppOffer> {
        val info = packages.getActivityInfo(app.component, PackageManager.GET_META_DATA)
        val file = info.metaData?.getInt(AppActions.META_SHORTCUTS)?.takeIf { it != 0 } ?: return emptyList()
        val resources = packages.getResourcesForApplication(info.applicationInfo)
        return resources.getXml(file).use { read(it, resources) }
    }

    private fun read(parser: XmlResourceParser, resources: Resources): List<AppOffer> {
        val found = ArrayList<AppOffer>()
        var label: String? = null
        var icon = 0
        // The last of a shortcut's intents is the screen it opens; those before it are what "back" goes to.
        var opens: Intent? = null
        while (true) {
            when (parser.next()) {
                XmlPullParser.END_DOCUMENT -> return found

                XmlPullParser.START_TAG -> when (parser.name) {
                    "shortcut" -> {
                        label = parser.text(resources, "shortcutLongLabel")
                            ?: parser.text(resources, "shortcutShortLabel")
                        icon = parser.getAttributeResourceValue(ANDROID, "icon", 0)
                        opens = null
                        if (!parser.isEnabled(resources)) label = null
                    }

                    "intent" -> if (label != null) opens = Intent.parseIntent(resources, parser, parser)
                }

                XmlPullParser.END_TAG -> if (parser.name == "shortcut") {
                    val name = label
                    val intent = opens
                    if (name != null && intent != null && isOpen(intent)) {
                        // As the launcher starts it: the shortcut, and not wherever the app was left.
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        found += AppOffer(name, IntentText.of(intent), icon = icon)
                    }
                    label = null
                }
            }
        }
    }

    private fun XmlResourceParser.text(resources: Resources, name: String): String? {
        val id = getAttributeResourceValue(ANDROID, name, 0)
        val text = if (id != 0) resources.getString(id) else getAttributeValue(ANDROID, name)
        return text?.trim()?.ifEmpty { null }
    }

    private fun XmlResourceParser.isEnabled(resources: Resources): Boolean {
        val id = getAttributeResourceValue(ANDROID, "enabled", 0)
        return if (id != 0) resources.getBoolean(id) else getAttributeBooleanValue(ANDROID, "enabled", true)
    }

    private fun makers(app: AppEntry): List<ShortcutMaker> =
        packages.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT).setPackage(app.packageName), 0)
            .filter { it.activityInfo.isOpen() }
            .map {
                val name = ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                ShortcutMaker(it.loadLabel(packages).toString().trim(), name)
            }

    /** The screens that other apps may open, those with a name of their own first. Many are only of use from inside. */
    private fun screens(app: AppEntry): List<AppOffer> {
        val info = packages.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
        val own = setOfNotNull(app.label, info.applicationInfo?.loadLabel(packages)?.toString())
        return info.activities.orEmpty()
            .filter { it.isOpen() && it.name != app.activity }
            .map { screen ->
                val label = screen.loadLabel(packages).toString().trim()
                val called = label.isNotEmpty() && label !in own && label != screen.name
                val intent = Intent(Intent.ACTION_MAIN).setComponent(ComponentName(screen.packageName, screen.name))
                val name = screen.name.substringAfterLast('.')
                called to AppOffer(
                    label = if (called) label else words(name),
                    intent = IntentText.of(intent),
                    detail = name.takeIf { called },
                )
            }
            .sortedWith(compareBy({ !it.first }, { it.second.label.lowercase() }))
            .map { it.second }
    }

    private fun isOpen(intent: Intent): Boolean = packages.resolveActivity(intent, 0)?.activityInfo?.isOpen() == true

    /** Whether another app, which this one is to it, may open the screen. */
    private fun ActivityInfo.isOpen(): Boolean = exported && isEnabled &&
        (permission == null || ContextCompat.checkSelfPermission(context, permission) == GRANTED)

    internal companion object {
        private const val ANDROID = "http://schemas.android.com/apk/res/android"
        private const val GRANTED = PackageManager.PERMISSION_GRANTED

        /** The name of a class in words: "Compose Mail" for `ComposeMailActivity`. */
        fun words(name: String): String = name.removeSuffix("Activity").ifEmpty { name }
            .replace('_', ' ')
            .replace(Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
