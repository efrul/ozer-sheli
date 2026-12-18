package io.github.efrul.ozersheli.ui

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.AddressForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * "צורת פנייה" (docs/design/screens.md §10): every string that addresses the user in the plural has a masculine and a
 * feminine form, and [addressedString] shows the chosen one.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AddressedStringsTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun strings(file: String): Map<String, String> {
        val xml = listOf("src/main/res/values", "android/app/src/main/res/values").map { File(it, file) }
            .first { it.exists() }
        return STRING.findAll(xml.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    private fun id(name: String) = context.resources.getIdentifier(name, "string", context.packageName)

    private fun addresses(text: String) = PLURAL_ADDRESS.any { Regex("(^|[^א-ת])$it([^א-ת]|$)").containsMatchIn(text) }

    @Test
    fun everyStringThatAddressesTheUserHasBothForms() {
        val addressing = strings("strings.xml").filterValues(::addresses).keys
        assertTrue("found none: the check would test nothing", addressing.isNotEmpty())
        for (name in addressing) {
            assertTrue(
                "$name addresses the user in the plural: add its _masculine and _feminine forms to " +
                    "strings_address.xml and to AddressedStrings",
                id(name) in AddressedStrings.gendered,
            )
        }
    }

    @Test
    fun theOtherFormsDoNotAddressInThePluralAndKeepTheArguments() {
        val arg = Regex("%\\d+\\$[sd]")
        for (plural in AddressedStrings.gendered) {
            val text = context.getString(plural)
            for (form in listOf(AddressForm.MASCULINE, AddressForm.FEMININE)) {
                val other = AddressedStrings.pick(plural, form)
                assertNotEquals("$text has no $form form", plural, other)
                val otherText = context.getString(other)
                assertTrue("still plural: $otherText", !addresses(otherText))
                assertEquals(
                    arg.findAll(text).map {
                        it.value
                    }.toList(),
                    arg.findAll(otherText).map { it.value }.toList(),
                )
            }
        }
        assertEquals(
            "a string with one form comes back as it is",
            R.string.app_name,
            AddressedStrings.pick(R.string.app_name, AddressForm.FEMININE),
        )
    }

    @Test
    fun theChosenFormIsShown() {
        compose.setContent {
            CompositionLocalProvider(LocalAddressForm provides AddressForm.FEMININE) {
                Text(addressedString(R.string.onboarding_finish_body))
            }
        }
        compose.onNodeWithText("נסי להגיד או להקליד:").assertExists()
        assertEquals("נסו להגיד או להקליד:", context.getString(R.string.onboarding_finish_body))
        assertEquals(
            "נסה להגיד או להקליד:",
            context.getString(AddressedStrings.pick(R.string.onboarding_finish_body, AddressForm.MASCULINE)),
        )
    }

    private companion object {
        val STRING = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)

        /** Plural verbs and pronouns that address the user. */
        val PLURAL_ADDRESS = listOf(
            "נסו", "הקלידו", "בחרו", "הקישו", "לחצו", "אמרו", "תגידו", "תרצו", "תוכלו",
            "אתם", "לכם", "שלכם", "אתכם", "אצלכם", "אליכם", "עליכם",
        )
    }
}
