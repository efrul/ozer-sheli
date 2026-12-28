package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.ContactAddresses
import io.github.efrul.ozersheli.assist.PlaceResolver
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.platform.ContactAddress
import io.github.efrul.ozersheli.platform.ContactChoices
import io.github.efrul.ozersheli.platform.ContactPhone
import io.github.efrul.ozersheli.platform.ContactSource
import io.github.efrul.ozersheli.platform.ContactsDirectory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** Where a contact lives, for a question and for the way there, and whose a number is. Names and addresses are made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ContactAddressTest {
    private val source = object : ContactSource {
        override fun canRead() = true

        override fun phones() = listOf(
            ContactPhone(1, "נועם לוי", "052-111-2222", primary = false, kind = "נייד"),
            ContactPhone(2, "נועם כהן", "035553333", primary = false),
            ContactPhone(3, "יעל", "0544445555", primary = false),
            ContactPhone(4, "יעל ברק", "0546667777", primary = false),
            ContactPhone(5, "אילת שחר", "0547778888", primary = false),
            ContactPhone(6, "אמא", "0548889999", primary = false),
        )

        override fun nicknames(): Map<Long, List<String>> = emptyMap()

        override fun addresses() = listOf(
            ContactAddress(1, "נועם לוי", "הדקל 5, חולון", "בית"),
            ContactAddress(4, "יעל ברק", "הגפן 3, חיפה"),
            ContactAddress(5, "אילת שחר", "התמר 7, יבנה"),
            ContactAddress(6, "אמא", "הזית 1, ערד", "בית"),
            ContactAddress(6, "אמא", "הברוש 2, ערד", "עבודה"),
            ContactAddress(7, "רונית גל", "האלון 4, לוד"),
            ContactAddress(8, "רונית שמש", "הערבה 6, לוד"),
            ContactAddress(9, "אבי רון", "הרימון 9, לוד"),
        )
    }
    private val choices = object : ContactChoices {
        override fun picked(key: String): Long? = null

        override fun pick(key: String, contactId: Long) = Unit
    }
    private val contacts = ContactsDirectory(source, choices)
    private val context = BuiltinContext(LocalDateTime.of(2026, 12, 27, 12, 0))

    private suspend fun ask(name: String) = ContactsAddress(contacts).invoke(mapOf("query" to name), context)

    @Test
    fun `the address of a contact is said`() = runTest {
        val one = ask("נועם").data
        assertEquals("the one of them who has one", "הכתובת של נועם לוי: הדקל 5, חולון.", one["text"])
        assertEquals("הדקל 5, חולון", one["address"])
        val two = ask("אמא").data
        assertEquals("הכתובות של אמא: בית הזית 1, ערד; עבודה הברוש 2, ערד.", two["text"])
        assertNull(two["address"])
        assertEquals("לנווט להזית 1, ערד", (two["items"] as List<*>).map { (it as Map<*, *>)["request"] }.first())
        assertEquals(2, ask("רונית").data["count"])
        assertFalse("someone else has a longer name and an address", ask("יעל").ok)
        assertFalse(ask("דנה").ok)
        assertFalse("Avi is not Dad", ask("אבא").ok)
    }

    @Test
    fun `the way to a contact is to their address`() = runTest {
        val sister = SavedPlace("1", "רונית", address = "השקמה 8, לוד")
        val addresses = ContactAddresses(contacts) { setOf("אילת", "ערד", "אמא") }
        val resolver = PlaceResolver({ addresses.of(it) }) { listOf(sister) }
        suspend fun where(said: String) = resolver.resolve(SlotType.PLACE, said, context)?.get("where")

        assertEquals("הדקל 5, חולון", where("נועם"))
        assertEquals("the home", "הזית 1, ערד", where("אמא"))
        assertEquals("a saved place comes first", "השקמה 8, לוד", where("רונית"))
        assertEquals("הדקל 5, חולון", where("הכתובת של נועם"))
        assertEquals("השקמה 8, לוד", where("בית של רונית"))
        assertNull("the town", where("אילת"))
        assertEquals("התמר 7, יבנה", where("אילת שחר"))
        assertNull("one of two", ContactAddresses(contacts) { emptySet() }.of("רונית"))
        assertNull(where("קניון עזריאלי"))
        assertNull("only sounds near", where("נועה"))
    }

    @Test
    fun `whose a number is, however it is written`() = runTest {
        suspend fun who(number: String) = ContactsWho(contacts).invoke(mapOf("number" to number), context).data
        assertEquals("052-111-2222 הוא המספר של נועם לוי (נייד).", who("0521112222")["text"])
        assertEquals("נועם לוי", who("+972521112222")["name"])
        assertEquals(false, who("0521112223")["found"])
        assertEquals("052-111-2223 לא שמור באנשי הקשר.", who("0521112223")["text"])
    }
}
