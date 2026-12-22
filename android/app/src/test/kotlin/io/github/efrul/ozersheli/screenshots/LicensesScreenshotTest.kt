package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.about.COMPONENTS
import io.github.efrul.ozersheli.ui.about.LicenseScreen
import io.github.efrul.ozersheli.ui.about.LicensesScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "רישיונות קוד פתוח" (docs/design/screens.md §12) on the mini phone: the components, and the license of one. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class LicensesScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val zmanim = COMPONENTS.flatMap { it.second }.first { it.name == "KosherJava Zmanim" }

    @Test
    fun licenses() {
        val opened = mutableListOf<String>()
        compose.setThemed { LicensesScreen(onOpen = { opened += it.name }, onBack = {}) }
        compose.captureRoot("licenses")
        compose.onNodeWithText("הלוח העברי וזמני היום", substring = true).performClick()
        assertEquals(listOf(zmanim.name), opened)
    }

    /** The license in English, from left to right, under who made it and a link to it. */
    @Test
    fun license() {
        val sites = mutableListOf<String>()
        compose.setThemed { LicenseScreen(zmanim, onSite = { sites += it }, onBack = {}) }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("GNU LESSER GENERAL", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.captureRoot("license")
        compose.onNodeWithText("האתר של הרכיב").performClick()
        assertEquals(listOf(zmanim.site), sites)
        assertEquals(1, compose.onAllNodesWithText("Eliyahu Hershfeld", substring = true).fetchSemanticsNodes().size)
    }
}
