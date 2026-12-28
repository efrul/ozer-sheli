package io.github.efrul.ozersheli.executors

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.MinyanNext
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.minyan.SavedMinyanim
import io.github.efrul.ozersheli.minyan.names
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
    private val change = MinyanimChange(minyanim) { changes++ }
    private val remove = MinyanimRemove(minyanim) { changes++ }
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
    fun `a synagogue is saved with no prayers yet, once, and undo takes it`() = runTest {
        val answer = add.call("shul" to "בית הכנסת אהבת חסד")
        assertEquals(
            "הוספתי את בית הכנסת אהבת חסד, עוד בלי תפילות. אפשר לומר למשל: להוסיף מנחה באהבת חסד ב-13:15.",
            answer.data["text"],
        )
        assertTrue(minyanim.all().single().minyanim.isEmpty())
        // Asked about, it is told, and sent to another app, by its name: the packs know it by its id.
        val id = minyanim.all().names().getValue(KnownKind.SHULS).single().id
        val next = MinyanNext(SavedMinyanim(minyanim)).call("prayer" to "mincha", "shul" to id)
        assertEquals("אהבת חסד" to 0L, next.data["wanted"] to next.data["count"])
        assertEquals("בית הכנסת אהבת חסד כבר שמור.", add.call("shul" to "אהבת חסד").data["text"])
        assertEquals(1, minyanim.all().size)
        // Its first prayer goes to it.
        add.call("prayer" to "mincha", "shul" to "אהבת חסד", "time" to "13:15")
        assertEquals(1, minyanim.all().single().minyanim.size)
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
    fun `a prayer is on the one day that was said, or that its zman has`() = runTest {
        val friday = add.call("prayer" to "shacharit", "shul" to "אוהל משה", "time" to "07:00", "day" to "6")
        assertEquals(setOf(6), minyanim.all().single().minyanim.single().weekdays)
        friday.undo?.invoke()

        val answer = add.call("prayer" to "arvit", "shul" to "אוהל משה", "zman" to "havdalah")
        assertEquals(setOf(7), minyanim.all().single().minyanim.single().weekdays)
        assertTrue(answer.data["text"].toString(), answer.data["text"].toString().contains("כל שבת"))
        // It used to be of the weekdays, which have no havdalah, and never came.
        val next = MinyanNext(SavedMinyanim(minyanim)).call("prayer" to "arvit")
        assertEquals(1L, next.data["count"])

        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        change.call("prayer" to "mincha", "zman" to "candle_lighting")
        assertEquals(setOf(6), minyanim.all().single().minyanim.first { it.prayer == "mincha" }.weekdays)
    }

    @Test
    fun `what was added is what is asked for`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        val next = MinyanNext(SavedMinyanim(minyanim)).call("prayer" to "mincha")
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

    @Test
    fun `a prayer moves to another time, and keeps its days and its reminder`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15", "days" to listOf(1, 2))
        remind.call("before" to 600)
        val before = minyanim.all()
        val answer = change.call("prayer" to "mincha", "time" to "01:30")
        assertEquals("שיניתי: מנחה באוהל משה, בימי ראשון ושני ב-13:30.", answer.data["text"])
        assertEquals(10, minyanim.all().single().minyanim.single().remindBefore)
        change.call("prayer" to "mincha", "shul" to "אוהל משה", "zman" to "sunset", "before" to 1200)
        val moved = minyanim.all().single().minyanim.single()
        assertEquals(listOf(null, "sunset", -20), listOf(moved.minute, moved.zman, moved.offset))
        answer.undo?.invoke()
        assertEquals(before.single().minyanim, minyanim.all().single().minyanim)
        assertFalse(change.call("prayer" to "mincha").ok)
    }

    @Test
    fun `of several prayers none is changed or deleted until it is said which`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        add.call("prayer" to "mincha", "shul" to "היכל שלום", "time" to "16:20")
        val before = minyanim.all()
        val which = "שמורות כמה תפילות מנחה: באוהל משה, בימי חול ב-13:15 ובהיכל שלום, בימי חול ב-16:20. " +
            "אפשר לבחור ביניהן במסך המניינים."
        assertEquals(which, change.call("prayer" to "mincha", "time" to "14:00").data["text"])
        assertEquals(which, remove.call("prayer" to "mincha").data["text"])
        assertEquals(before, minyanim.all())
        val answer = remove.call("prayer" to "mincha", "time" to "16:20")
        assertEquals("מחקתי: מנחה בהיכל שלום, בימי חול ב-16:20.", answer.data["text"])
        assertEquals(listOf(1, 0), minyanim.all().map { it.minyanim.size })
        answer.undo?.invoke()
        assertEquals(before, minyanim.all())
    }

    @Test
    fun `a synagogue goes with its prayers, and undo brings them back`() = runTest {
        add.call("prayer" to "mincha", "shul" to "אוהל משה", "time" to "13:15")
        add.call("prayer" to "arvit", "shul" to "אוהל משה", "time" to "20:00")
        val before = minyanim.all()
        assertEquals("לא שמור בית כנסת בשם הגדול.", remove.call("shul" to "הגדול").data["text"])
        val answer = remove.call("shul" to "בית הכנסת אוהל משה")
        assertEquals("מחקתי את בית הכנסת אוהל משה ואת 2 התפילות שלו.", answer.data["text"])
        assertTrue(minyanim.all().isEmpty())
        answer.undo?.invoke()
        assertEquals(before, minyanim.all())
        assertFalse(remove.call().ok)
    }

    @Test
    fun `a neighborhood is known by its name, and reminds of all that are in it`() = runTest {
        for (name in listOf("אוהל משה", "היכל שלום")) add.call("prayer" to "mincha", "shul" to name, "time" to "13:15")
        minyanim.all().forEach { minyanim.save(it.shul.copy(area = "גבעת הזית"), it.minyanim) }
        assertEquals("גבעת הזית", minyanim.all().names().getValue(KnownKind.SHULS).last().id)
        val answer = remind.call("shul" to "גבעת הזית", "before" to 600)
        assertEquals(2L, answer.data["count"])
        assertEquals("אזכיר 10 דקות לפני כל מניין בגבעת הזית. בשבת ובחג לא תהיה תזכורת.", answer.data["text"])
        // A neighborhood is not a synagogue to delete.
        assertEquals(false, remove.call("shul" to "גבעת הזית").data["removed"])
        assertEquals(2, minyanim.all().size)
    }
}
