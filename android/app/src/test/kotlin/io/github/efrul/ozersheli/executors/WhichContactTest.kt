package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.Failures
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.ContactChoices
import io.github.efrul.ozersheli.platform.ContactPhone
import io.github.efrul.ozersheli.platform.ContactSource
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** "לאיזה נועם?" (U7, docs/design/screens.md §18): asked when several contacts fit a name, and the pick is kept. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WhichContactTest {
    private val now = LocalDateTime.parse("2026-12-16T16:00")

    // Names and numbers are made up.
    private class Contacts(private val phones: List<ContactPhone>) : ContactSource {
        override fun canRead() = true

        override fun phones() = phones

        override fun nicknames(): Map<Long, List<String>> = mapOf(4L to listOf("נוני"))
    }

    private class Memory : ContactChoices {
        val picks = mutableMapOf<String, Long>()

        override fun picked(key: String) = picks[key]

        override fun pick(key: String, contactId: Long) {
            picks[key] = contactId
        }
    }

    private val phones = listOf(
        ContactPhone(1, "נועם לוי", "0521112222", primary = false, kind = "נייד"),
        ContactPhone(2, "נועם כהן", "035553333", primary = false, kind = "בית"),
        ContactPhone(3, "יעל ברק", "0544445555", primary = false, kind = "נייד"),
        ContactPhone(4, "אלון שחר", "0546667777", primary = false),
    )

    private val memory = Memory()
    private val find = ContactsFind(ContactsDirectory(Contacts(phones), memory))

    private suspend fun find(query: String, at: LocalDateTime = now) =
        find.invoke(mapOf("query" to query), BuiltinContext(at)).data

    @Test
    fun `the number that was asked for, or the ones that there are`() = runTest {
        val many = listOf(
            ContactPhone(1, "נועם לוי", "0521112222", primary = true, kind = "נייד"),
            ContactPhone(1, "נועם לוי", "035553333", primary = false, kind = "בית"),
            ContactPhone(2, "נועם כהן", "0533334444", primary = false),
            ContactPhone(3, "יעל ברק", "0544445555", primary = false, kind = "נייד"),
            ContactPhone(4, "רונית", "0546667777", primary = false, kind = "נייד"),
            ContactPhone(5, "רונית בית", "036667777", primary = false, kind = "נייד"),
        )
        val contacts = ContactsFind(ContactsDirectory(Contacts(many), Memory()))
        suspend fun ask(query: String, line: String) =
            contacts.invoke(mapOf("query" to query, "line" to line), BuiltinContext(now)).data

        assertEquals("only one of them has one", "035553333", ask("נועם", "home")["phone"])
        assertEquals(false, ask("נועם", "home")["ambiguous"])
        val mobile = ask("נועם", "mobile")
        assertEquals(true, mobile["ambiguous"])
        assertEquals(
            setOf("להתקשר לנועם לוי בנייד", "להתקשר לנועם כהן בנייד"),
            (mobile["items"] as List<*>).map { (it as Map<*, *>)["request"] }.toSet(),
        )
        assertEquals("a contact whose name says it", "036667777", ask("רונית", "home")["phone"])
        val none = ask("יעל", "work")
        assertEquals("nobody is called instead", true, none["ambiguous"])
        assertEquals("לא מצאתי ליעל ברק מספר בעבודה. יש נייד 054-444-5555.", none["text"])
        assertEquals("להתקשר ל-054-444-5555", ((none["items"] as List<*>).single() as Map<*, *>)["request"])
        assertEquals(false, ask("מישהו אחר לגמרי", "home")["found"])
    }

    @Test
    fun `someone whose name only begins so is not called in place of a contact without that number`() = runTest {
        val two = listOf(
            ContactPhone(1, "נועם", "0521112222", primary = false, kind = "נייד"),
            ContactPhone(2, "נועם לוי", "035553333", primary = false, kind = "בית"),
            ContactPhone(3, "דנה", "0544445555", primary = false, kind = "נייד"),
            ContactPhone(4, "דינה", "036667777", primary = false, kind = "עבודה"),
        )
        val contacts = ContactsFind(ContactsDirectory(Contacts(two), Memory()))
        suspend fun ask(query: String, line: String) =
            contacts.invoke(mapOf("query" to query, "line" to line), BuiltinContext(now)).data

        assertEquals("לא מצאתי לנועם מספר בבית. יש נייד 052-111-2222.", ask("נועם", "home")["text"])
        assertNull(ask("נועם", "home")["phone"])
        assertEquals("לא מצאתי לדנה מספר בעבודה. יש נייד 054-444-5555.", ask("דנה", "work")["text"])
        assertEquals("035553333", ask("נועם לוי", "home")["phone"])
    }

    @Test
    fun `all the numbers of a name are of everyone with it, a row for each`() = runTest {
        val many = listOf(
            ContactPhone(1, "נועם לוי", "0521112222", primary = false, kind = "נייד"),
            ContactPhone(1, "נועם לוי", "035553333", primary = true, kind = "בית"),
            ContactPhone(1, "נועם לוי", "+972521112222", primary = false),
            ContactPhone(2, "נועם", "0533334444", primary = false, kind = "נייד"),
            ContactPhone(3, "יעל ברק", "0544445555", primary = false, kind = "נייד"),
        )
        val numbers = ContactsNumbers(ContactsDirectory(Contacts(many), Memory()))
        suspend fun ask(query: String, all: Boolean) =
            numbers.invoke(mapOf("query" to query, "all" to all), BuiltinContext(now))

        val all = ask("נועם", all = true).data
        assertEquals("נועם: נייד 053-333-4444.\nנועם לוי: בית 03-555-3333, נייד 052-111-2222.", all["text"])
        assertEquals(
            listOf("להתקשר לנועם", "להתקשר ל-03-555-3333", "להתקשר ל-052-111-2222"),
            (all["items"] as List<*>).map { (it as Map<*, *>)["request"] },
        )
        // Without "all" it is the contact that is meant.
        assertEquals("המספר של נועם: 053-333-4444.", ask("נועם", all = false).data["text"])
        assertEquals(
            "המספרים של נועם לוי: בית 03-555-3333, נייד 052-111-2222.",
            ask("נועם לוי", all = false).data["text"],
        )
        assertEquals("המספר של יעל ברק: 054-444-5555.", ask("יעל", all = true).data["text"])
        assertFalse(ask("רונית", all = true).ok)
    }

    @Test
    fun `over the lock screen it does not say which numbers there are`() = runTest {
        val locked = ContactsFind(ContactsDirectory(Contacts(phones), Memory()), closed = { true })
        suspend fun ask(query: String) =
            locked.invoke(mapOf("query" to query, "line" to "work"), BuiltinContext(now)).data

        assertEquals("לא מצאתי ליעל ברק מספר בעבודה. יש נייד.", ask("יעל")["text"])
        assertEquals(emptyList<Any>(), ask("יעל")["items"])
        assertEquals("לא מצאתי לאלון שחר מספר בעבודה. יש מספר אחר.", ask("נוני")["text"])
    }

    @Test
    fun `a row dials a number of another country with its plus`() = runTest {
        val abroad = listOf(
            ContactPhone(1, "דוד", "+1 212-555-1234", primary = false, kind = "נייד"),
            ContactPhone(1, "דוד", "035553333", primary = false, kind = "בית"),
        )
        val contacts = ContactsDirectory(Contacts(abroad), Memory())
        val numbers = ContactsNumbers(contacts).invoke(mapOf("query" to "דוד"), BuiltinContext(now)).data
        assertEquals("המספרים של דוד: נייד +1 212-555-1234, בית 03-555-3333.", numbers["text"])
        assertEquals(
            listOf("להתקשר ל-+12125551234", "להתקשר ל-03-555-3333"),
            (numbers["items"] as List<*>).map { (it as Map<*, *>)["request"] },
        )
        val none = ContactsFind(contacts).invoke(mapOf("query" to "דוד", "line" to "work"), BuiltinContext(now)).data
        assertEquals("להתקשר ל-+12125551234", ((none["items"] as List<*>)[0] as Map<*, *>)["request"])
        assertEquals("+12125551234", CallLines.dialed("001 (212) 555-1234"))
        assertEquals("03-555-3333", CallLines.dialed("03-5553333,,12"))
        assertEquals("*2700", CallLines.dialed("*2700"))
    }

    @Test
    fun `a mark before a name in the contacts is neither said nor written`() = runTest {
        val marked = listOf(
            ContactPhone(1, ".נועם לוי", "0521112222", primary = false, kind = "נייד"),
            ContactPhone(2, "- נועם כהן", "035553333", primary = false, kind = "בית"),
        )
        val contacts = ContactsFind(ContactsDirectory(Contacts(marked), Memory()))
        suspend fun find(query: String) = contacts.invoke(mapOf("query" to query), BuiltinContext(now)).data
        assertEquals("לאיזה נועם? נועם לוי או נועם כהן?", find("נועם")["text"])
        assertEquals("נועם לוי", find("נועם לוי")["name"])
        assertEquals("נועם כהן: בית 03-555-3333.", find("נועם כהן")["card"])
    }

    @Test
    fun `two contacts whose first name it is are asked about, with their kind and number`() = runTest {
        val data = find("נועם")
        assertEquals(true, data["ambiguous"])
        assertEquals("לאיזה נועם? נועם לוי או נועם כהן?", data["text"])
        assertEquals(
            listOf(
                mapOf(
                    "name" to "נועם לוי",
                    "kind" to "נייד",
                    "phone" to "052-111-2222",
                    "dial" to "052-111-2222",
                    "detail" to "נייד · 052-111-2222",
                    "request" to "להתקשר לנועם לוי",
                ),
                mapOf(
                    "name" to "נועם כהן",
                    "kind" to "בית",
                    "phone" to "03-555-3333",
                    "dial" to "03-555-3333",
                    "detail" to "בית · 03-555-3333",
                    "request" to "להתקשר לנועם כהן",
                ),
            ),
            data["items"],
        )
    }

    @Test
    fun `an automation has nobody to ask which one, so it fails`() = runTest {
        suspend fun alone(vararg args: Pair<String, Any?>) =
            withContext(Unattended("שבת שלום")) { find.invoke(mapOf(*args), BuiltinContext(now)) }

        val two = alone("query" to "נועם")
        assertFalse(two.ok)
        assertEquals(ContactsFind.WHICH, two.error)
        assertEquals(R.string.fail_which_contact, Failures.text(two.error))
        assertEquals("no such number", ContactsFind.WHICH, alone("query" to "יעל", "line" to "work").error)
        assertEquals("0521112222", alone("query" to "נועם לוי").data["phone"])
        assertEquals("nobody by that name", false, alone("query" to "מישהו אחר לגמרי").data["found"])
        assertEquals("in a conversation it asks", true, find("נועם")["ambiguous"])
    }

    @Test
    fun `two contacts by the same full name are told apart by where, not with a broken question`() = runTest {
        val twice = listOf(
            ContactPhone(1, "נועם לוי", "0521112222", primary = false, kind = "נייד"),
            ContactPhone(5, "נועם לוי", "035553333", primary = false, kind = "בית"),
        )
        val data = ContactsFind(ContactsDirectory(Contacts(twice), Memory()))
            .invoke(mapOf("query" to "נועם"), BuiltinContext(now)).data
        assertEquals(true, data["ambiguous"])
        assertEquals("לאיזה נועם לוי? יש שני מספרים, בנייד ובבית.", data["text"])
        val requests = (data["items"] as List<*>).map { (it as Map<*, *>)["request"] }
        assertEquals(listOf("להתקשר ל-052-111-2222", "להתקשר ל-03-555-3333"), requests)

        val more = twice + ContactPhone(2, "נועם כהן", "0544445555", primary = false)
        val withOther = ContactsFind(ContactsDirectory(Contacts(more), Memory()))
            .invoke(mapOf("query" to "נועם"), BuiltinContext(now)).data
        assertEquals("לאיזה נועם? נועם לוי בנייד, נועם לוי בבית או נועם כהן?", withOther["text"])

        val noKind = listOf(
            ContactPhone(1, "נועם לוי", "0521112222", primary = false),
            ContactPhone(5, "נועם לוי", "035553333", primary = false),
        )
        val byNumber = ContactsFind(ContactsDirectory(Contacts(noKind), Memory()))
            .invoke(mapOf("query" to "נועם"), BuiltinContext(now)).data
        assertEquals("לאיזה נועם לוי? יש שני מספרים, במספר 052-111-2222 ובמספר 03-555-3333.", byNumber["text"])
    }

    @Test
    fun `two separate contacts by the very full name that was said are asked about`() = runTest {
        val twice = listOf(
            ContactPhone(1, "נועם לוי", "0521112222", primary = false, kind = "נייד"),
            ContactPhone(5, "נועם לוי", "035553333", primary = false, kind = "בית"),
            ContactPhone(2, "נועם כהן", "0544445555", primary = false),
        )
        val data = ContactsFind(ContactsDirectory(Contacts(twice), Memory()))
            .invoke(mapOf("query" to "נועם לוי"), BuiltinContext(now)).data
        assertEquals(true, data["ambiguous"])
        assertEquals("לאיזה נועם לוי? יש שני מספרים, בנייד ובבית.", data["text"])
        assertEquals(2, (data["items"] as List<*>).size)
    }

    @Test
    fun `אבא is nobody called Avi, and who says אבי may mean their father`() = runTest {
        val others = listOf(
            ContactPhone(1, "אבי לוי", "0521112222", primary = false),
            ContactPhone(2, "אמיר כהן", "0533334444", primary = false),
        )
        val without = ContactsFind(ContactsDirectory(Contacts(others), Memory()))
        for (word in listOf("אבא", "אמא")) {
            assertEquals(word, false, without.invoke(mapOf("query" to word), BuiltinContext(now)).data["found"])
        }
        val more = others + ContactPhone(3, "אבא נייד", "0545556666", primary = false)
        val both = ContactsFind(ContactsDirectory(Contacts(more), Memory()))
        val dad = both.invoke(mapOf("query" to "אבא"), BuiltinContext(now)).data
        assertEquals("אבא נייד" to false, dad["name"] to dad["ambiguous"])
        val father = ContactsFind(ContactsDirectory(Contacts(more.drop(1)), Memory()))
        assertEquals("אבא נייד", father.invoke(mapOf("query" to "אבי"), BuiltinContext(now)).data["name"])
    }

    @Test
    fun `the number for WhatsApp is without an extension`() = runTest {
        val clinic = listOf(ContactPhone(1, "מרפאה", "03-5551234,,12", primary = false))
        val data = ContactsFind(ContactsDirectory(Contacts(clinic), Memory()))
            .invoke(mapOf("query" to "מרפאה"), BuiltinContext(now)).data
        assertEquals("+97235551234", data["intl"])
        assertEquals("a call goes to the extension", "03-5551234,,12", data["phone"])
    }

    @Test
    fun `a contact that is saved twice with one number is not asked about`() = runTest {
        val twice = listOf(
            ContactPhone(1, "דני כהן", "0521112222", primary = false),
            ContactPhone(5, "דני כהן", "+972-52-111-2222", primary = false),
        )
        suspend fun ask(contacts: List<ContactPhone>) =
            ContactsFind(ContactsDirectory(Contacts(contacts), Memory()))
                .invoke(mapOf("query" to "דני כהן"), BuiltinContext(now)).data

        val one = ask(twice)
        assertEquals(false, one["ambiguous"])
        assertEquals("0521112222", one["phone"])
        val other = ContactPhone(6, "דני כהן", "035553333", primary = false)
        val two = ask(twice + other)
        assertEquals("with another number it is", true, two["ambiguous"])
        assertEquals("לאיזה דני כהן? יש שני מספרים, במספר 052-111-2222 ובמספר 03-555-3333.", two["text"])
    }

    @Test
    fun `one contact by that name, a full name or a nickname is not asked about`() = runTest {
        assertEquals(false, find("יעל")["ambiguous"])
        assertEquals(false, find("נועם כהן")["ambiguous"])
        assertEquals("אלון שחר", find("נוני")["name"])
        assertNull(find("יעל")["text"])
    }

    @Test
    fun `the contact picked by its full name right after is remembered for the name`() = runTest {
        find("נועם")
        assertEquals("נועם כהן", find("נועם כהן", now.plusMinutes(1))["name"])
        assertEquals(mapOf("נועם" to 2L), memory.picks)
        val again = find("נועם", now.plusDays(1))
        assertEquals(false, again["ambiguous"])
        assertEquals("נועם כהן", again["name"])
    }

    @Test
    fun `a full name said long after, or someone not offered, is not a pick`() = runTest {
        find("נועם")
        find("נועם כהן", now.plusMinutes(30))
        find("נועם")
        find("יעל ברק", now.plusMinutes(1))
        assertTrue(memory.picks.isEmpty())
        assertFalse(find("נועם")["ambiguous"] == false)
    }

    @Test
    fun `a clear contact comes with its card, and an unclear one without (U55)`() = runTest {
        assertEquals("יעל ברק: נייד 054-444-5555.", find("יעל")["card"])
        assertEquals("אלון שחר: 054-666-7777.", find("נוני")["card"])
        assertNull(find("נועם")["card"])
    }

    @Test
    fun `a remembered contact that the name no longer fits is not called without asking`() = runTest {
        // As after a backup to a new phone, where contact 3 is someone else.
        memory.picks["נועם"] = 3L
        val data = find("נועם")
        assertEquals(true, data["ambiguous"])
        assertEquals(listOf("נועם לוי", "נועם כהן"), (data["items"] as List<*>).map { (it as Map<*, *>)["name"] })
    }
}
