package io.github.efrul.ozersheli.platform

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import org.xmlpull.v1.XmlPullParser

/**
 * What an installed app declares in its `shortcuts.xml` (docs/platform/assistant.md §6.1, 0.3, experimental): its App
 * Actions (`<capability android:name="actions.intent.…">`) and its static shortcuts. Read from the app's own
 * resources, through the `android.app.shortcuts` meta-data of its launcher activity, without any permission: the
 * assistant sees the launchable apps already (`<queries>` for `MAIN`/`LAUNCHER`). Dynamic shortcuts are not visible to
 * an app that is not the launcher.
 */
data class DeclaredActions(val capabilities: List<String>, val shortcuts: List<String>) {
    val isEmpty: Boolean get() = capabilities.isEmpty() && shortcuts.isEmpty()
}

class AppActions(private val context: Context) {
    /** The actions [entry] declares, or null when it has no `shortcuts.xml`. */
    fun of(entry: AppEntry): DeclaredActions? {
        val pm = context.packageManager
        val info = runCatching {
            pm.getActivityInfo(entry.component, PackageManager.GET_META_DATA)
        }.getOrNull() ?: return null
        val res = info.metaData?.getInt(META_SHORTCUTS)?.takeIf { it != 0 } ?: return null
        return runCatching {
            val resources = pm.getResourcesForApplication(info.applicationInfo)
            resources.getXml(res).use { parser ->
                read(parser) { id -> runCatching { resources.getString(id) }.getOrNull() }
            }
        }.getOrNull()
    }

    companion object {
        const val META_SHORTCUTS = "android.app.shortcuts"
        private const val ANDROID = "http://schemas.android.com/apk/res/android"
        private const val PREFIX = "actions.intent."

        /**
         * The capabilities and static shortcut labels in a `shortcuts.xml` [parser], each once and in order. A label
         * given as a string resource is looked up with [string]; a literal label is taken as is.
         */
        fun read(parser: XmlPullParser, string: (Int) -> String?): DeclaredActions {
            val capabilities = LinkedHashSet<String>()
            val shortcuts = LinkedHashSet<String>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "capability" -> attribute(parser, "name")?.let(capabilities::add)

                        "shortcut" -> {
                            val label = label(parser, "shortcutShortLabel", string)
                                ?: label(parser, "shortcutLongLabel", string)
                            label?.let(shortcuts::add)
                        }
                    }
                }
                event = parser.next()
            }
            return DeclaredActions(capabilities.toList(), shortcuts.toList())
        }

        private fun attribute(parser: XmlPullParser, name: String): String? =
            (parser.getAttributeValue(ANDROID, name) ?: parser.getAttributeValue(null, "android:$name"))
                ?.takeIf { it.isNotBlank() }

        private fun label(parser: XmlPullParser, name: String, string: (Int) -> String?): String? {
            if (parser is XmlResourceParser) {
                val id = parser.getAttributeResourceValue(ANDROID, name, 0)
                if (id != 0) return string(id)?.takeIf { it.isNotBlank() }
            }
            return attribute(parser, name)?.takeUnless { it.startsWith("@") }
        }

        /** How a built-in intent is said: "לשלוח הודעה" for `actions.intent.CREATE_MESSAGE`, else the intent's own name. */
        fun spoken(capability: String): String {
            val name = capability.removePrefix(PREFIX)
            return SPOKEN[name] ?: name.lowercase().replace('_', ' ')
        }

        private val SPOKEN = mapOf(
            "CREATE_MESSAGE" to "לשלוח הודעה",
            "CREATE_CALL" to "להתקשר",
            "GET_THING" to "לחפש",
            "OPEN_APP_FEATURE" to "לפתוח מסך באפליקציה",
            "CREATE_THING" to "ליצור פריט",
            "GET_NEWS_ARTICLE" to "חדשות",
            "CREATE_TAXI_RESERVATION" to "להזמין מונית",
            "GET_TAXI_RESERVATION" to "מצב הזמנת מונית",
            "ORDER_MENU_ITEM" to "להזמין אוכל",
            "GET_ORDER" to "מצב הזמנה",
            "START_EXERCISE" to "להתחיל אימון",
            "STOP_EXERCISE" to "לעצור אימון",
            "PAUSE_EXERCISE" to "להשהות אימון",
            "RESUME_EXERCISE" to "לחזור לאימון",
            "GET_EXERCISE_OBSERVATION" to "נתוני אימון",
            "GET_HEALTH_OBSERVATION" to "נתוני בריאות",
            "RECORD_HEALTH_OBSERVATION" to "לרשום נתון בריאות",
            "CREATE_MONEY_TRANSFER" to "להעביר כסף",
            "GET_ACCOUNT" to "מצב חשבון",
            "GET_FINANCIAL_POSITION" to "יתרה",
            "PLAY_GAME" to "לשחק",
            "GET_REVIEW" to "ביקורות",
            "UPDATE_APP_SETTINGS" to "לשנות הגדרה באפליקציה",
            "GET_RESERVATION" to "הזמנות",
            "CREATE_RESERVATION" to "להזמין מקום",
            "START_TIMER" to "טיימר",
            "PLAY_MEDIA" to "לנגן",
        )
    }
}
