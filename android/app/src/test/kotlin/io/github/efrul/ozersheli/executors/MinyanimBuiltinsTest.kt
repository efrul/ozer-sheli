package io.github.efrul.ozersheli.executors

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.MinyanNext
import io.github.efrul.ozersheli.builtins.Minyanim
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.minyan.names
import io.github.efrul.ozersheli.minyan.rules
import io.github.efrul.ozersheli.skills.KnownKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

/** Adding a prayer by voice, and a reminder before each of them (ADR-0024). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class MinyanimBuiltinsTest {
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        OzerDatabase::class.java,
    )
        .allowMainThreadQueries().build()
    private val minyanim = MinyanimRepository(database.minyanim(), Clock.systemUTC())
    private var changes = 0
    private val add = MinyanimAdd(minyanim) { changes++ }
    private val remind = MinyanimRemind(minyanim) { changes++ }
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-20T12:50"), zone = ZoneId.of("Asia/Jerusalem"))

    @After
    fun close() = database.close()

    private suspend fun Builtin.call(vararg args: Pair<String, Any?>) = invoke(mapOf(*args), context)

    @Test
    fun `the first prayer of a synagogue brings the synagogue, and undo takes both`() = runTest {
        val answer = add.call("prayer" to "mincha", "shul" to "בית הכנסת אוהל משה", "time" to "01:15")
        assertEquals("הוספתי: מנחה באוהל משה, בימי חול ב-13:15.", answer.data["text"])
        val saved = minyanim.all().single()
        assertEquals("אוהל משה", saved.shul.name)
        assertEquals(setOf(1, 2, 3, 4, 5), saved.minyanim.single().weekdays)
        assertEquals(1, changes)
        answer.undo?.invoke()
        assertTrue(minyanim.all().isEmpty())
    }

    @Test
    fun `another one goes to the synagogue that is there, and the same one is not saved twice`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        val evening = add.call(
            "prayer" to "arvit",
            "shul" to minyanim.all().single().shul.id.toString(),
            "zman" to "sunset",
            "after" to 1200,
            "days" to listOf(1, 2, 3, 4, 5, 6, 7),
        )
        assertEquals("הוספתי: ערבית באוהל משה, כל יום 20 דקות אחרי השקיעה.", evening.data["text"])
        val again = add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        assertEquals(false, again.data["added"])
        assertEquals(2, minyanim.all().single().minyanim.size)
        evening.undo?.invoke()
        assertEquals(listOf("mincha"), minyanim.all().single().minyanim.map { it.prayer })
        assertFalse(add.call("prayer" to "mincha", "shul" to "אוהל משה").ok)
    }

    @Test
    fun `what was added is what is asked for`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        val next = MinyanNext(Minyanim { minyanim.all().rules() }).call("prayer" to "mincha")
        assertEquals("מנחה הקרובה: היום ב-13:15, באוהל משה, בעוד 25 דקות.", next.data["text"])
        assertEquals(listOf("אוהל משה"), minyanim.all().names().getValue(KnownKind.SHULS).map { it.name })
    }

    @Test
    fun `a reminder before every one of a prayer, and none again`() = runTest {
        assertEquals("עוד לא שמורים מניינים.", remind.call().data["text"])
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        add.call("prayer" to "arvit", "shul" to "אוהל משה", "time" to "20:00")
        val answer = remind.call("prayer" to "mincha", "shul" to "אוהל משה", "before" to 600)
        assertEquals("אזכיר 10 דקות לפני כל מנחה באוהל משה. בשבת ובחג לא תהיה תזכורת.", answer.data["text"])
        suspend fun set() = minyanim.all().single().minyanim.associate { it.prayer to it.remindBefore }
        assertEquals(mapOf("mincha" to 10, "arvit" to null), set())
        val off = remind.call("off" to "true")
        assertEquals("ביטלתי את התזכורות לפני כל מניין.", off.data["text"])
        assertEquals(mapOf("mincha" to null, "arvit" to null), set())
        off.undo?.invoke()
        assertEquals(mapOf("mincha" to 10, "arvit" to null), set())
        assertEquals("לא שמורה תפילת שחרית.", remind.call("prayer" to "shacharit").data["text"])
    }
}
