package io.github.efrul.ozersheli.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.AddressForm

/** The user's form of address, "צורת פנייה" (docs/design/screens.md §10). [OzerAppTheme] provides the saved one. */
val LocalAddressForm = staticCompositionLocalOf { AddressForm.PLURAL }

/**
 * The strings that address the user, with their other forms. strings.xml has each one in the plural, the default;
 * strings_address.xml has `<name>_masculine` and `<name>_feminine`. Any other id has one form only, and comes back as
 * it is. AddressedStringsTest checks that every string in strings.xml that addresses the user in the plural is here.
 */
object AddressedStrings {
    private fun form(@StringRes plural: Int, @StringRes masculine: Int, @StringRes feminine: Int) =
        plural to (masculine to feminine)

    private val forms: Map<Int, Pair<Int, Int>> = mapOf(
        form(R.string.assistant_failed, R.string.assistant_failed_masculine, R.string.assistant_failed_feminine),
        form(
            R.string.home_suggested_why_body,
            R.string.home_suggested_why_body_masculine,
            R.string.home_suggested_why_body_feminine,
        ),
        form(
            R.string.onboarding_assistant_body,
            R.string.onboarding_assistant_body_masculine,
            R.string.onboarding_assistant_body_feminine,
        ),
        form(
            R.string.onboarding_finish_body,
            R.string.onboarding_finish_body_masculine,
            R.string.onboarding_finish_body_feminine,
        ),
        form(
            R.string.onboarding_welcome_body,
            R.string.onboarding_welcome_body_masculine,
            R.string.onboarding_welcome_body_feminine,
        ),
        form(R.string.pack_error_install, R.string.pack_error_install_masculine, R.string.pack_error_install_feminine),
        form(R.string.speech_error_busy, R.string.speech_error_busy_masculine, R.string.speech_error_busy_feminine),
        form(
            R.string.speech_error_no_match,
            R.string.speech_error_no_match_masculine,
            R.string.speech_error_no_match_feminine,
        ),
        form(R.string.speech_error_other, R.string.speech_error_other_masculine, R.string.speech_error_other_feminine),
    )

    /** The ids that have a masculine and a feminine form. */
    val gendered: Set<Int> get() = forms.keys

    /** The id of [id]'s text in [form]. */
    @StringRes
    fun pick(@StringRes id: Int, form: AddressForm): Int = when (form) {
        AddressForm.PLURAL -> id
        AddressForm.MASCULINE -> forms[id]?.first ?: id
        AddressForm.FEMININE -> forms[id]?.second ?: id
    }
}

/** [stringResource] in the user's form of address: use it for any string that may address the user. */
@Composable
@ReadOnlyComposable
fun addressedString(@StringRes id: Int): String = stringResource(AddressedStrings.pick(id, LocalAddressForm.current))
