package io.github.efrul.ozersheli.ui.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The battery row of the onboarding shows only on a phone that needs it (docs/design/screens.md §11, U30). */
class OnboardingGrantsTest {
    @Test
    fun `a maker that stops apps needs the exemption, whatever its spelling`() {
        assertTrue(OnboardingGrants.needsBatteryExemption("Xiaomi", forceStopped = false))
        assertTrue(OnboardingGrants.needsBatteryExemption("samsung ", forceStopped = false))
        assertTrue(OnboardingGrants.needsBatteryExemption("HONOR", forceStopped = false))
        assertTrue(OnboardingGrants.needsBatteryExemption("Unihertz", forceStopped = false))
    }

    @Test
    fun `elsewhere only once the app was stopped by force`() {
        assertFalse(OnboardingGrants.needsBatteryExemption("Google", forceStopped = false))
        assertFalse(OnboardingGrants.needsBatteryExemption(null, forceStopped = false))
        assertTrue(OnboardingGrants.needsBatteryExemption("Google", forceStopped = true))
    }
}
