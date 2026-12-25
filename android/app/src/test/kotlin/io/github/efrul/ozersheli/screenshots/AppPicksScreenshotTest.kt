package io.github.efrul.ozersheli.screenshots

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppOffer
import io.github.efrul.ozersheli.platform.Offered
import io.github.efrul.ozersheli.platform.ShortcutMaker
import io.github.efrul.ozersheli.ui.automations.AppPicks
import io.github.efrul.ozersheli.ui.automations.AppSteps
import io.github.efrul.ozersheli.ui.automations.AutomationActions
import io.github.efrul.ozersheli.ui.automations.AutomationPage
import io.github.efrul.ozersheli.ui.automations.AutomationScreen
import io.github.efrul.ozersheli.ui.automations.DoRow
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.automations.WhenRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Picking what a step does in another app (docs/design/screens.md §7): the installed apps, what one of them opens, the
 * screens of the phone's settings, and an intent written by hand.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AppPicksScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val picked = mutableListOf<PlanStep>()
    private val tried = mutableListOf<PlanCall>()
    private val chat = app("וואטסאפ", "com.chat")
    private val apps = listOf(
        app("אנשי קשר", "com.contacts"),
        app("בנק", "com.bank"),
        app("גלריה", "com.gallery"),
        chat,
        app("וייז", "com.waze"),
        app("יוטיוב", "com.video"),
        app("מוביט", "com.moovit"),
        app("מפות", "com.maps"),
        app("מצלמה", "com.camera"),
        app("תמונות", "com.photos"),
    )

    private fun app(label: String, name: String) = AppEntry(name, "$name.Main", label, emptyList())

    private fun offer(label: String, detail: String? = null) =
        AppOffer(label, "intent:#Intent;package=com.chat;S.to=$label;end", detail)

    private val offered = Offered(
        shortcuts = listOf(offer("מצלמה"), offer("הודעה חדשה")),
        makers = listOf(ShortcutMaker("צ׳אט", app("", "com.chat").component)),
        screens = listOf(offer("סריקת קוד", "QRScanner"), offer("Starred Messages"), offer("Settings Data Usage")),
    )

    private val picks = AppPicks(
        apps = { apps },
        offered = { if (it == chat) offered else Offered() },
        icon = { app, offer, size -> picture(offer?.label ?: app.label, size) },
        opens = { intent -> "צילום (מצלמה)".takeIf { intent.action == "android.media.action.IMAGE_CAPTURE" } },
        onTry = { call ->
            tried += call
            "לא הצלחתי לפתוח את זה.".takeIf { tried.size > 1 }
        },
    )

    /** An app's own icon: a letter in a circle of a color of its own. */
    private fun picture(label: String, size: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            paint.color = COLORS[Math.floorMod(label.hashCode(), COLORS.size)]
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
            paint.color = 0xFFFFFFFF.toInt()
            paint.textSize = size * 0.5f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(label.take(1), size / 2f, size * 0.68f, paint)
        }
    }

    private val page = AutomationPage(
        loading = false,
        trigger = WhenRow(PlanCall("trigger.car"), Piece(OzerIcons.Car, "כשנכנסים לרכב")),
    )

    private fun open(state: AutomationPage = page) = compose.setThemed {
        AutomationScreen(state, state.name, AutomationActions(onStep = { _, step -> picked += step }, picks = picks))
    }

    private fun scrollPanelTo(text: String) =
        compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText(text))

    @Test
    fun anApp_andWhatItOpens() {
        open()
        compose.onNodeWithText("פעולה").performClick()
        compose.captureScreen("automation_do")
        compose.onNodeWithText("אפליקציה").performScrollTo().performClick()
        compose.captureScreen("automation_do_apps")
        compose.onNodeWithContentDescription("חיפוש אפליקציה").performTextInput("וו")
        compose.onNodeWithText("בנק").assertDoesNotExist()
        compose.onNodeWithText("וואטסאפ").performClick()
        compose.onNodeWithText("מסכים (3)").performClick()
        compose.captureScreen("automation_do_app")
        repeat(2) { compose.onAllNodesWithContentDescription("ניסיון")[1].performClick() }
        assertEquals(2, tried.size)
        compose.onNodeWithText("לא הצלחתי לפתוח את זה.").assertIsDisplayed()
        compose.onNodeWithText("הודעה חדשה").performClick()
        val step = picked.single()
        assertEquals("intent.send", step.call)
        assertEquals("\"הודעה חדשה (וואטסאפ)\"", step.args.getValue("label").toString())
    }

    @Test
    fun aScreenOfTheSettings() {
        open()
        compose.onNodeWithText("פעולה").performClick()
        compose.onNodeWithText("הגדרות הטלפון").performScrollTo().performClick()
        compose.captureScreen("automation_do_settings")
        scrollPanelTo("נגישות")
        compose.onNodeWithText("נגישות").performClick()
        assertEquals("{setting=\"accessibility\"}", picked.single().args.toString())
    }

    @Test
    fun anIntentByHand() {
        open()
        compose.onNodeWithText("פעולה").performClick()
        compose.onNodeWithText("אינטנט").performScrollTo().performClick()
        compose.captureScreen("automation_do_intent")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithContentDescription("פעולה (action)")
            .performTextInput("android.media.action.IMAGE_CAPTURE")
        compose.onNodeWithText("הוספת ערך").performScrollTo().performClick()
        compose.onNodeWithContentDescription("שם").performTextReplacement("quickCapture")
        compose.onNodeWithText("ייפתח: צילום (מצלמה)").performScrollTo()
        compose.captureScreen("automation_do_intent_filled")
        compose.onNodeWithText("אישור").assertIsEnabled().performClick()
        val step = picked.single()
        assertEquals("\"צילום (מצלמה)\"", step.args.getValue("label").toString())
        assertEquals(true, AppSteps.isByHand(PlanCall(step.call, step.args)))
    }

    /** A screen that may not come up by itself: what happens in its place, and what would let it. */
    @Test
    fun aScreenThatWaits() {
        val step = PlanStep("s1", "apps.open")
        val row = DoRow(step, Piece(OzerIcons.Apps, "לפתוח את וייז"))
        open(page.copy(steps = listOf(row), waitsForTap = true))
        compose.captureRoot("automation_screen_waits")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneApp() = anApp_andWhatItOpens()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettings() = aScreenOfTheSettings()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIntent() = anIntentByHand()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneScreenThatWaits() = aScreenThatWaits()

    private companion object {
        val COLORS = listOf(0xFF1A73E8, 0xFF188038, 0xFFE8710A, 0xFF9334E6, 0xFFD93025, 0xFF12858D).map { it.toInt() }
    }
}
