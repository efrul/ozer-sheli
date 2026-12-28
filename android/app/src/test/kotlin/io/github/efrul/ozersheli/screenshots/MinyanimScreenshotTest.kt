package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.MinyanRule
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.ui.minyan.MinyanimActions
import io.github.efrul.ozersheli.ui.minyan.MinyanimScreen
import io.github.efrul.ozersheli.ui.minyan.ShulDraft
import io.github.efrul.ozersheli.ui.minyan.ShulScreen
import io.github.efrul.ozersheli.ui.minyan.minyanimUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The minyanim screens (docs/design/screens.md §19) on the mini phone, in Jerusalem on Wednesday 16.12.2026 at 12:50: the
 * next one on its card, the ones after it and the synagogues; one prayer only; a reminder; and writing a synagogue.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class MinyanimScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val now = LocalDateTime.of(2026, 12, 16, 12, 50).atZone(ZoneId.of("Asia/Jerusalem"))
    private val shuls = listOf(
        ShulWithMinyanim(
            Shul(
                id = 1,
                name = "אוהל משה",
                address = "רחוב הדוגמה 5",
                createdAt = 0,
                updatedAt = 0,
                area = "גבעת הזית",
            ),
            listOf(
                Minyan(id = 1, shulId = 1, prayer = "shacharit", days = "1,2,3,4,5,6", minute = 390),
                Minyan(id = 2, shulId = 1, prayer = "mincha", days = "1,2,3,4,5", minute = 795, remindBefore = 15),
                Minyan(id = 3, shulId = 1, prayer = "arvit", zman = "tzeit", offset = 10),
            ),
        ),
        ShulWithMinyanim(
            Shul(id = 2, name = "המניין המרכזי", createdAt = 0, updatedAt = 0),
            listOf(
                Minyan(id = 4, shulId = 2, prayer = "mincha", zman = "sunset", offset = -20),
                Minyan(id = 5, shulId = 2, prayer = "arvit", minute = 1260, note = "בקומה השנייה"),
            ),
        ),
    )

    @Test
    fun coming() = compose.capture("minyanim") { Screen() }

    @Test
    fun `the synagogues are under what comes`() {
        val edited = mutableListOf<Long?>()
        compose.setThemed {
            Screen(
                actions = object : NoActions() {
                    override fun edit(id: Long?) {
                        edited += id
                    }
                },
            )
        }
        compose.onNode(hasText("ערבית") and isSelectable()).performScrollTo().performClick()
        compose.captureScreen("minyanim_arvit")
        compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("הוספת בית כנסת"))
        compose.captureScreen("minyanim_shuls")
        compose.onNodeWithText("הוספת בית כנסת").performClick()
        assertEquals(listOf<Long?>(null), edited)
    }

    @Test
    fun remind() {
        val set = mutableListOf<Pair<Long, Int?>>()
        compose.setThemed {
            Screen(
                actions = object : NoActions() {
                    override fun remind(rule: MinyanRule, minutesBefore: Int?) {
                        set += rule.id to minutesBefore
                    }
                },
            )
        }
        compose.onNodeWithText("המניין הקרוב").performClick()
        compose.captureScreen("minyanim_minyan")
        compose.onNodeWithText("תזכורת לפני המניין").performClick()
        compose.onNodeWithText("10 דקות לפני").performClick()
        assertEquals(listOf<Pair<Long, Int?>>(2L to 10), set)
    }

    @Test
    fun empty() = compose.capture("minyanim_empty") { Screen(emptyList()) }

    @Test
    fun shul() = compose.capture("minyanim_shul") {
        ShulScreen(ShulDraft(shuls[0].shul, shuls[0].minyanim), {}, {}, {}, {})
    }

    /** A new one, with a prayer by the sunset. */
    @Test
    fun write() {
        var draft by mutableStateOf(ShulDraft.new())
        compose.setThemed { ShulScreen(draft, { draft = it }, {}, null, {}) }
        compose.onNodeWithText("שמירה").assertIsNotEnabled()
        compose.onNodeWithContentDescription("שם בית הכנסת").performTextInput("אוהל משה")
        compose.onNodeWithText("הוספת תפילה").performClick()
        compose.captureScreen("minyanim_prayer")
        compose.onNodeWithText("מנחה").performClick()
        compose.onNodeWithText("לפי זמני היום").performClick()
        compose.onNodeWithText("20 דקות לפני").performScrollTo().performClick()
        compose.captureScreen("minyanim_prayer_zman")
        compose.onNodeWithText("אישור").performClick()
        compose.waitForIdle()
        val minyan = draft.minyanim.single()
        assertEquals("mincha", minyan.prayer)
        assertEquals("sunset", minyan.zman)
        assertEquals(-20, minyan.offset)
        assertEquals(null, minyan.minute)
        assertEquals("1,2,3,4,5", minyan.days)
    }

    /** "צאת השבת" is only on Shabbat, and a prayer by it on the weekdays would never come. */
    @Test
    fun `a zman that only some days have brings its day`() {
        var draft by mutableStateOf(ShulDraft.new())
        compose.setThemed { ShulScreen(draft, { draft = it }, {}, null, {}) }
        compose.onNodeWithText("הוספת תפילה").performClick()
        compose.onNodeWithText("ערבית").performClick()
        compose.onNodeWithText("לפי זמני היום").performClick()
        compose.onNodeWithText("צאת השבת").performScrollTo().performClick()
        compose.onNodeWithText("אישור").performClick()
        compose.waitForIdle()
        assertEquals("havdalah", draft.minyanim.single().zman)
        assertEquals("7", draft.minyanim.single().days)
    }

    @Test
    fun `closing after a change asks first`() {
        var closed = false
        compose.setThemed { ShulScreen(ShulDraft(shuls[0].shul), {}, {}, null, { closed = true }, changed = true) }
        compose.onNodeWithContentDescription("סגירה").performClick()
        compose.onNodeWithText("לשמור את בית הכנסת?").assertIsDisplayed()
        assertEquals(false, closed)
        compose.onNodeWithText("לא לשמור").performClick()
        assertEquals(true, closed)
    }

    @Composable
    private fun Screen(shuls: List<ShulWithMinyanim> = this.shuls, actions: MinyanimActions = NoActions()) {
        MinyanimScreen(remember { minyanimUi(now, shuls, ZmanimPlaces.JERUSALEM) }, actions, onBack = {})
    }

    private open class NoActions : MinyanimActions {
        override fun edit(id: Long?) = Unit

        override fun remind(rule: MinyanRule, minutesBefore: Int?) = Unit

        override fun navigate(address: String) = Unit
    }
}
