package io.github.efrul.ozersheli.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import io.github.efrul.ozersheli.assist.AssistActivity
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.io.InputStream

/** The assistant's own window, which is over the screen that is asked about. */
interface ScreenCover {
    /** Whether Android already gave this window what is under it, when the user lets it: it is the assistant's session. */
    val given: Boolean

    /** Goes off the screen for as long as [look] takes, and comes back. */
    suspend fun <T> aside(look: suspend () -> T): T
}

/** What a look at the screen brought: [value], or [reason], which says why there is none. */
data class Look<T : Any>(val value: T?, val reason: String? = null)

/**
 * The screen under the assistant, however the assistant was opened (docs/platform/assistant.md §4.5). Android gives the
 * session the screen as it opens ([ScreenContent]). The activity, which a widget, a headset or a key of the phone opens,
 * gets nothing. So when it is asked about the screen it steps aside ([ScreenCover.aside]), and then the default
 * assistant opens a session that shows nothing and only gets the screen ([session]). What Android does not give, a phone
 * with root does: `screencap` and `uiautomator dump`, from the closed list of ADR-0017.
 *
 * @param isAssistant whether the app is the default assistant now, so that [session] is worth stepping aside for.
 * @param session asks Android for the screen on top, into [content]; false when the app is not the default assistant.
 * @param ownInSight whether a screen of the app itself is seen, the assistant's window too.
 * @param dir a folder of the app's own for the files of the root commands, which are deleted once they are read.
 */
class ScreenLook(
    private val content: ScreenContent,
    private val root: RootShell,
    private val rootEnabled: suspend () -> Boolean,
    private val isAssistant: () -> Boolean,
    private val session: () -> Boolean,
    private val ownInSight: () -> Boolean,
    private val dir: File,
    private val waitMs: Long = WAIT_MS,
) {
    /** The window that is up now, if there is one. */
    @Volatile
    var cover: ScreenCover? = null

    private val turn = Mutex()

    suspend fun text(): Look<String> = look(
        kept = content::text,
        byRoot = { file ->
            if (root.run(ScreenRoot.text(file.path)).ok) ScreenText.of(file.inputStream()).ifBlank { null } else null
        },
        nothing = NO_TEXT,
    )

    suspend fun screenshot(): Look<Bitmap> = look(
        kept = content::screenshot,
        byRoot = { file ->
            if (root.run(ScreenRoot.shot(file.path)).ok) BitmapFactory.decodeFile(file.path) else null
        },
        nothing = NO_SHOT,
    )

    private suspend fun <T : Any> look(kept: () -> T?, byRoot: suspend (File) -> T?, nothing: String): Look<T> =
        turn.withLock {
            kept()?.let { return@withLock Look(it) }
            val over = cover
            // Right after the window opened, Android may still be on its way with it.
            if (over?.given == true) arrives(kept)?.let { return@withLock Look(it) }
            if (over == null && ownInSight()) return@withLock Look(null, OWN)
            val rooted = rootEnabled() && root.available()
            val found: suspend () -> Look<T> = {
                val asked = over?.given != true && session()
                val value = (if (asked) arrives(kept) else null) ?: if (rooted) inFile(byRoot) else null
                Look(
                    value,
                    if (value != null) {
                        null
                    } else if (asked || over?.given == true) {
                        nothing
                    } else {
                        NOT_ASSISTANT
                    },
                )
            }
            when {
                // Nobody's window: an automation. What Android gave is not kept for the next one.
                over == null -> found().also { content.close() }

                // Nothing that is asked for would come: the window has no reason to go.
                over.given && !rooted -> Look(null, nothing)

                !over.given && !rooted && !isAssistant() -> Look(null, NOT_ASSISTANT)

                // It is about this screen until the window closes, as what Android gives it by itself.
                else -> over.aside(found).also { if (!over.given) content.handOver() }
            }
        }

    private suspend fun <T : Any> arrives(kept: () -> T?): T? {
        var left = waitMs
        while (left > 0) {
            kept()?.let { return it }
            delay(POLL_MS)
            left -= POLL_MS
        }
        return kept()
    }

    /** What [read] makes of a file that the app makes and root fills, so that the file is the app's own to read. */
    private suspend fun <T : Any> inFile(read: suspend (File) -> T?): T? = withContext(Dispatchers.IO) {
        val file = File(dir, "look")
        try {
            dir.mkdirs()
            file.delete()
            file.createNewFile()
            read(file)
        } catch (_: IOException) {
            null
        } finally {
            file.delete()
        }
    }

    companion object {
        /** The screen that is asked about is the app's own: nothing is under it. */
        const val OWN = "screen: own"

        /** The app is not the default assistant, and does not act as root: Android shows it no other app's screen. */
        const val NOT_ASSISTANT = "screen: not the assistant"

        /** Android gave no text: the user turned that off, or the app on the screen hides itself. */
        const val NO_TEXT = "screen: no text"

        /** As [NO_TEXT], for a picture. */
        const val NO_SHOT = "screen: no screenshot"

        private const val WAIT_MS = 2_000L
        private const val POLL_MS = 50L
    }
}

/** The root commands that look at the screen (ADR-0017). All they take is a file of the app's own, or its package. */
object ScreenRoot {
    fun shot(path: String) = "screencap -p ${quoted(path)}"

    /** The views of the window on top, as XML. It waits up to ten seconds for the screen to stop moving. */
    fun text(path: String) = "uiautomator dump --compressed ${quoted(path)}"

    /** Brings the assistant's window back once it stepped aside, where Android does not let it come back by itself. */
    fun back(app: String) = "am start -n $app/${AssistActivity::class.java.name} " +
        "-a ${WidgetIntents.ACTION_OPEN_ASSISTANT} --es ${WidgetIntents.EXTRA_MODE} ${AssistActivity.MODE_BACK}"

    private fun quoted(path: String): String {
        require('\'' !in path && '\n' !in path) { "not a path of the app" }
        return "'$path'"
    }
}

/** The text in what `uiautomator dump` writes. */
object ScreenText {
    private const val SYSTEM = "com.android.systemui"

    /**
     * The text of [xml], line by line in view order, each line once ([ScreenContent.join]), without the status bar. A
     * screen with no text at all, such as a picture, gives what its views are called for a screen reader.
     */
    fun of(xml: InputStream): String {
        val texts = ArrayList<String>()
        val names = ArrayList<String>()
        try {
            xml.use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, null)
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG || parser.name != "node") continue
                    if (parser.getAttributeValue(null, "package") == SYSTEM) continue
                    parser.getAttributeValue(null, "text")?.let(texts::add)
                    parser.getAttributeValue(null, "content-desc")?.let(names::add)
                }
            }
        } catch (_: XmlPullParserException) {
            // Cut in the middle, or an error in place of the views: what was read until there is what there is.
        }
        return ScreenContent.join(texts).ifEmpty { ScreenContent.join(names) }
    }
}
