package io.github.efrul.ozersheli.platform

import android.app.Application
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** A look that needs nothing of the phone, for the tools: what [content] has, or nothing. */
fun lookAt(content: ScreenContent, dir: File = File("build")) = ScreenLook(
    content = content,
    root = object : RootShell {
        override fun available() = false

        override suspend fun run(command: String) = ShellResult(false)
    },
    rootEnabled = { false },
    isAssistant = { false },
    session = { false },
    ownInSight = { false },
    dir = dir,
    waitMs = 0,
)

/** The screen under the assistant, by each way that opens it: what Android gave, a silent session, and root. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ScreenLookTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ScreenContent()
    private var rooted = false
    private var assistant = false

    /** What a session that is asked for gets from Android. */
    private var gives: String? = null
    private var own = false
    private val done = mutableListOf<String>()

    private val root = object : RootShell {
        override fun available() = true

        override suspend fun run(command: String): ShellResult {
            done += command.substringBefore(" '")
            val path = command.substringAfter('\'').substringBefore('\'')
            if (command.startsWith("uiautomator")) {
                File(path).writeText(DUMP)
            } else {
                File(path).outputStream().use { file ->
                    Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, file)
                }
            }
            return ShellResult(true)
        }
    }

    private val look by lazy {
        ScreenLook(
            content,
            root,
            rootEnabled = { rooted },
            isAssistant = { assistant },
            session = {
                done += "session"
                if (assistant) {
                    content.open()
                    content.update(gives)
                }
                assistant
            },
            ownInSight = { own },
            dir = folder.root,
            waitMs = 200,
        )
    }

    private fun cover(given: Boolean) = object : ScreenCover {
        override val given = given

        override suspend fun <T> aside(look: suspend () -> T): T {
            done += "away"
            return look().also { done += "back" }
        }
    }

    @Test
    fun `what Android gave the window is the answer, and the window stays`() = runTest {
        look.cover = cover(given = true)
        content.update("שלום")
        rooted = true
        assertEquals(Look("שלום"), look.text())
        assertTrue(done.isEmpty())
    }

    @Test
    fun `the activity of the default assistant steps aside, and a silent session gets the screen`() = runTest {
        look.cover = cover(given = false)
        own = true
        assistant = true
        gives = "שלום"
        assertEquals("שלום", look.text().value)
        assertEquals(listOf("away", "session", "back"), done)

        // "תשמרו את זה כפתק" after it is about the same screen, until the window closes.
        assertEquals("שלום", look.text().value)
        assertEquals(3, done.size)
        content.clearHandedOver()
        assertNull(content.text)
    }

    @Test
    fun `with root and without the role the window steps aside too, and nothing is left of the files`() = runTest {
        look.cover = cover(given = false)
        rooted = true
        assertEquals("מרפאת השיניים\nלתורים: 02-6543210", look.text().value)
        assertNotNull(look.screenshot().value)
        assertEquals(
            listOf("away", "session", "uiautomator dump --compressed", "back") +
                listOf("away", "session", "screencap -p", "back"),
            done,
        )
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `an app that hides itself from the session is read with root, from under the window`() = runTest {
        look.cover = cover(given = true)
        rooted = true
        assertEquals("מרפאת השיניים\nלתורים: 02-6543210", look.text().value)
        assertEquals(listOf("away", "uiautomator dump --compressed", "back"), done)
    }

    @Test
    fun `without a way to see the screen the window stays, and the reason says what to do`() = runTest {
        look.cover = cover(given = false)
        own = true
        assertEquals(ScreenLook.NOT_ASSISTANT, look.text().reason)
        look.cover = cover(given = true)
        assertEquals(ScreenLook.NO_TEXT, look.text().reason)
        assertEquals(ScreenLook.NO_SHOT, look.screenshot().reason)
        look.cover = null
        assertEquals("asked from the app itself", ScreenLook.OWN, look.text().reason)
        assertTrue(done.isEmpty())
    }

    @Test
    fun `an automation looks with no window to move, and what Android gave it is not kept`() = runTest {
        assistant = true
        gives = "שלום"
        assertEquals("שלום", look.text().value)
        assertNull(content.text)
    }

    @Test
    fun `what Android sends once an automation has looked is not kept either`() = runTest {
        assistant = true
        gives = "שלום"
        assertEquals("שלום", look.text().value)
        // The picture comes apart from the text, and later.
        content.update(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        content.update("המסך הישן")
        assertNull(content.screenshot)
        assertNull(content.text)
        gives = "מסך חדש"
        assertEquals("מסך חדש", look.text().value)
    }

    @Test
    fun `half of a screen that comes after the other was handed on is forgotten with it`() = runTest {
        content.open()
        content.update("שלום")
        content.handOver()
        content.update(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        assertNotNull(content.screenshot)
        content.clearHandedOver()
        assertNull(content.text)
        assertNull(content.screenshot)
    }

    @Test
    fun `a dump that was cut gives what is there, and a picture gives the names of its views`() {
        assertEquals("אחת", ScreenText.of("<hierarchy><node text=\"אחת\"/><node text=\"שת".byteInputStream()))
        val picture = "<hierarchy><node text=\"\" content-desc=\"תמונה של חתול\"/></hierarchy>"
        assertEquals("תמונה של חתול", ScreenText.of(picture.byteInputStream()))
        assertEquals("", ScreenText.of("ERROR: could not get idle state.".byteInputStream()))
    }

    private companion object {
        const val DUMP = "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation=\"0\">" +
            "<node text=\"08:31\" package=\"com.android.systemui\" content-desc=\"\"/>" +
            "<node text=\"\" package=\"a.b\" content-desc=\"\"><node text=\"מרפאת השיניים\" package=\"a.b\"/>" +
            "<node text=\"לתורים: 02-6543210\" package=\"a.b\" content-desc=\"טלפון\"/></node></hierarchy>"
    }
}
