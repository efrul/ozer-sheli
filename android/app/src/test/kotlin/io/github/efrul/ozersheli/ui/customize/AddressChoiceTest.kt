package io.github.efrul.ozersheli.ui.customize

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.AddressForm
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "צורת פנייה" on the appearance screen (the design review, D12): plural, masculine or feminine. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class AddressChoiceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theFormOfAddressIsOneOfThree() {
        var form: AddressForm? = null
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                CustomizeScreen(
                    state = CustomizeUiState(dynamicColor = false, addressForm = AddressForm.PLURAL),
                    actions = CustomizeActions(onAddressForm = { form = it }),
                )
            }
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey("address")
        compose.onNodeWithText("רבים").assertIsOn()
        compose.onNodeWithText("נקבה").performClick()
        assertEquals(AddressForm.FEMININE, form)
    }
}
