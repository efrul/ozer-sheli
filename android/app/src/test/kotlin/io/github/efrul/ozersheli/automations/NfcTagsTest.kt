package io.github.efrul.ozersheli.automations

import android.app.Application
import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.automations.NfcTags.Tapped
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.model.SavedAutomation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

/** Which NFC tag is which: a tag gets the name of the automation that waits for one, and keeps it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class NfcTagsTest {
    private val saved = mutableListOf<SavedAutomation>()
    private val tags = NfcTags(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("tags", Context.MODE_PRIVATE),
        automations = { saved },
        dispatch = { event ->
            saved.filter { it.watched()?.let { armed -> DeviceEvents.matches(armed, event) } == true }.map { it.id }
        },
    )

    private val first = byteArrayOf(4, 1, 2, 3, 4, 5, 6)
    private val second = byteArrayOf(4, 9, 9, 9, 9, 9, 9)

    private fun automation(id: String, tag: String?) = SavedAutomation(
        id = id,
        title = id,
        plan = """{"ir":"ozer-plan/1","kind":"automation","trigger":{"call":"trigger.nfc","args":{""" +
            tag?.let { "\"tag\":\"$it\"" }.orEmpty() + """}},"steps":[{"id":"s1","call":"torch.set"}]}""",
        nextData = """{"watch":"nfc"${tag?.let { ",\"tag\":\"$it\"" }.orEmpty()}}""",
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun anUnknownTagGetsTheNameThatWaits() = runTest {
        assertEquals(Tapped.Unknown, tags.tapped(first))
        saved += automation("a", "המטבח")
        assertEquals(Tapped.Learned("המטבח"), tags.tapped(first))
        assertEquals(Tapped.Ran, tags.tapped(first))
        assertEquals("the name is taken", Tapped.Unknown, tags.tapped(second))
        saved += automation("b", "מיטה")
        assertEquals(Tapped.Learned("מיטה"), tags.tapped(second))
        assertEquals(Tapped.Ran, tags.tapped(first))
    }

    @Test
    fun aNameThatNoAutomationHasIsFreeAgain() = runTest {
        saved += automation("a", "המטבח")
        tags.tapped(first)
        saved.clear()
        saved += automation("b", "מטבח")
        assertEquals("the same place", Tapped.Ran, tags.tapped(first))
        saved.clear()
        saved += automation("c", "אוטו")
        assertEquals(Tapped.Learned("אוטו"), tags.tapped(first))
    }

    @Test
    fun withoutANameAnyTagWillDo() = runTest {
        saved += automation("a", null)
        assertEquals(Tapped.Ran, tags.tapped(first))
        assertEquals(Tapped.Ran, tags.tapped(second))
    }

    @Test
    fun aCardWhoseNumberChangesIsNotLearned() = runTest {
        saved += automation("a", "המטבח")
        assertEquals(Tapped.Changing, tags.tapped(byteArrayOf(8, 1, 2, 3)))
        assertEquals(Tapped.Learned("המטבח"), tags.tapped(first))
    }

    @Test
    fun onlyTheSystemsTagIsATap() {
        val tag = Shadow.newInstanceOf(Tag::class.java).also { ReflectionHelpers.setField(it, "mId", first) }
        val tapped = Intent(NfcAdapter.ACTION_TECH_DISCOVERED).putExtra(NfcAdapter.EXTRA_TAG, tag)
        assertArrayEquals(first, NfcTagActivity.tagId(tapped))
        // Another app that opens the screen with an id of its own.
        val made = Intent(NfcAdapter.ACTION_TECH_DISCOVERED).putExtra(NfcAdapter.EXTRA_ID, first)
        assertNull(NfcTagActivity.tagId(made))
        assertNull(NfcTagActivity.tagId(Intent().putExtra(NfcAdapter.EXTRA_TAG, tag)))
        assertNull(NfcTagActivity.tagId(null))
    }
}
