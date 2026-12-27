package io.github.efrul.ozersheli.executors

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** "מה העתקתי" and the sizes of "כמה מקום פנוי". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ClipboardAndStorageTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val clipboard = app.getSystemService(ClipboardManager::class.java)
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-16T16:00"))

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `what was copied is said, and a password is not`() = runTest {
        val read = ClipboardRead(app)
        assertEquals(false, read.invoke(emptyMap(), context).data["found"])

        clipboard.setPrimaryClip(ClipData.newPlainText("", "רחוב הדוגמה 5"))
        assertEquals("העתקתם: רחוב הדוגמה 5", read.invoke(emptyMap(), context).data["text"])

        val secret = ClipData.newPlainText("", "not-a-real-one")
        secret.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        clipboard.setPrimaryClip(secret)
        val hidden = read.invoke(emptyMap(), context).data
        assertNull(hidden["copied"])
        assertEquals(false, "not-a-real-one" in hidden["text"].toString())
    }

    @Test
    fun `a size says a tenth only where it matters`() {
        assertEquals("350 מגה", StorageStatusBuiltin.size(350_000_000))
        assertEquals("4.5 ג׳יגה", StorageStatusBuiltin.size(4_560_000_000))
        assertEquals("5 ג׳יגה", StorageStatusBuiltin.size(5_000_000_000))
        assertEquals("128 ג׳יגה", StorageStatusBuiltin.size(128_000_000_000))
    }
}
