package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppOffer
import io.github.efrul.ozersheli.platform.PhoneSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What is picked from the phone's apps and settings, as steps, and how those steps read on the page. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppStepsTest {
    private val pieces = AutomationPieces(ApplicationProvider.getApplicationContext<Application>())
    private val chat = AppEntry("com.chat", "com.chat.Main", "וואטסאפ", emptyList())

    private fun said(call: PlanCall): Piece = pieces.step(AutomationTiles.step(call), said = "איך שהמנוע אומר")

    @Test
    fun `an app is kept by its screen in the launcher and told by its name`() {
        val open = AppSteps.open(chat)
        assertEquals("""{"query":"וואטסאפ","where":"com.chat/.Main"}""", open.args.getValue("app").toString())
        assertEquals("לפתוח את וואטסאפ", said(open).text)
        assertEquals(OzerIcons.Apps, said(open).icon)
    }

    @Test
    fun `what an app offers is told with the app, unless it says it itself`() {
        fun label(label: String) = AppSteps.offer(chat, AppOffer(label, "chat:x")).args.text("label")
        assertEquals("אמא (וואטסאפ)", label("אמא"))
        assertEquals("וואטסאפ עסקי", label("וואטסאפ עסקי"))
        assertEquals("וואטסאפ", label(""))
        val step = said(AppSteps.offer(chat, AppOffer("{אמא}", "chat:{mom}")))
        assertEquals("לפתוח: {אמא} (וואטסאפ)", step.text)
        assertEquals(OzerIcons.Shortcut, step.icon)
        assertFalse(AppSteps.isByHand(AppSteps.offer(chat, AppOffer("אמא", "chat:x"))))
    }

    @Test
    fun `a screen of the settings is told by its name`() {
        assertEquals("לפתוח הגדרות: נגישות", said(AppSteps.setting(PhoneSetting.ACCESSIBILITY)).text)
        assertEquals(PhoneSetting.ACCESSIBILITY.icon, said(AppSteps.setting(PhoneSetting.ACCESSIBILITY)).icon)
        assertEquals("לפתוח את הגדרות הטלפון", said(AppSteps.setting(PhoneSetting.ALL)).text)
        assertEquals("איך שהמנוע אומר", said(PlanCall(AppSteps.SETTING)).text)
    }

    @Test
    fun `an intent by hand is told by how it goes`() {
        fun said(how: String) = said(IntentDraft(label = "רענון", how = how, action = "com.a.B").call("")!!)
        assertEquals("לפתוח: רענון", said("screen").text)
        assertEquals("לשלוח שידור: רענון", said("broadcast").text)
        assertEquals("להפעיל שירות: רענון", said("service").text)
        assertEquals(OzerIcons.Code, said("screen").icon)
        assertTrue(AppSteps.isByHand(IntentDraft(action = "com.a.B").call("")!!))
    }
}
