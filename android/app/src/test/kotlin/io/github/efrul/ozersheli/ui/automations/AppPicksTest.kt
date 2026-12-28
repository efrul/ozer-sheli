package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.executors.IntentSend
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppOffer
import io.github.efrul.ozersheli.platform.IntentText
import io.github.efrul.ozersheli.platform.PhoneSetting
import io.github.efrul.ozersheli.platform.install
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** Steps that are picked from the phone's apps and settings, with the real packs and engine (docs/platform/automation.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class AppPicksTest {
    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 10L
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val database = OzerDatabase.inMemory(app)
    private val graph = AppGraph(app, WidgetShots.clock, { database })
    private val scope = CoroutineScope(Dispatchers.Default)
    private val headphones = PlanCall("trigger.headphones", mapOf("state" to JsonPrimitive("connected")))
    private val torch = PlanStep("", "torch.set", mapOf("state" to JsonPrimitive("on")))
    private val chat = AppEntry("com.chat", "com.chat.Main", "צ׳אטים", emptyList())

    /** A chat with a person, which the app opens for others. */
    private val mom = AppOffer("אמא {1}", IntentText.of(Intent(Intent.ACTION_VIEW, Uri.parse("chat:mom?q=%7B1%7D"))))

    @Before
    fun setUp() = app.install(
        chat.packageName,
        chat.label,
        IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("chat")
        },
    )

    @After
    fun stop() {
        scope.cancel()
        ShadowSettings.setCanDrawOverlays(false)
    }

    private fun page() = AutomationPageViewModel(graph).also { vm ->
        scope.launch { vm.state.collect {} }
        idleUntil { !vm.state.value.loading && !vm.state.value.tools.isNullOrEmpty() }
    }

    private fun idleUntil(done: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertTrue("it took too long", done())
    }

    /** [work] beside the main thread, which it needs in order to open a screen. */
    private fun <T> beside(work: suspend () -> T): T {
        val answer = scope.async { work() }
        idleUntil { answer.isCompleted }
        return runBlocking { answer.await() }
    }

    @Test
    fun `what is picked is saved, and opens as it was picked`() {
        app.install(
            "com.android.settings",
            "הגדרות",
            IntentFilter(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
        val vm = page()
        vm.setTrigger(headphones)
        val refresh = IntentDraft(how = IntentSend.BROADCAST, action = "com.chat.REFRESH", app = "com.chat")
        val calls = listOf(
            AppSteps.open(chat),
            AppSteps.offer(chat, mom),
            AppSteps.setting(PhoneSetting.ACCESSIBILITY),
            refresh.call("רענון")!!,
        )
        calls.forEach { vm.setStep(null, AutomationTiles.step(it)) }
        idleUntil { vm.state.value.steps.size == calls.size && vm.state.value.complete }
        var said: String? = null
        scope.launch { said = vm.done.first() }
        vm.save()
        idleUntil { said != null }
        val saved = runBlocking { graph.automations.all() }.single()
        assertEquals(
            "לפתוח את צ׳אטים, ואז לפתוח: אמא {1} (צ׳אטים), ואז לפתוח הגדרות: נגישות, ואז לשלוח שידור: רענון",
            saved.thenText,
        )

        val run = beside { graph.automationManager.runNow(saved.id) }!!
        assertTrue("$run", run.steps.all { it.error == null })
        // The last that was opened comes first.
        val opened = generateSequence { shadowOf(app).nextStartedActivity }.toList().reversed()
        assertEquals("$opened", 3, opened.size)
        assertEquals("com.chat/.Main", opened[0].component?.flattenToShortString())
        assertEquals("chat:mom?q=%7B1%7D", opened[1].dataString)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened[2].action)
        assertEquals("com.chat.REFRESH", shadowOf(app).broadcastIntents.last().action)
        assertTrue(run.say, "אמא {1} (צ׳אטים)" in run.say)
    }

    @Test
    fun `a step is tried before it is picked, and says why it did not go`() {
        shadowOf(app).checkActivities(true)
        val picks = graph.appPicks()
        assertTrue(chat.label in beside { picks.apps() }.map { it.label })
        assertNull(beside { picks.onTry(AppSteps.offer(chat, mom)) })
        assertEquals("chat:mom?q=%7B1%7D", shadowOf(app).nextStartedActivity.dataString)
        assertEquals("צ׳אטים", beside { picks.opens(IntentText.read(mom.intent)!!) })

        val gone = AppOffer("אבא", IntentText.of(Intent(Intent.ACTION_VIEW, Uri.parse("gone:dad"))))
        assertNotNull(beside { picks.onTry(AppSteps.offer(chat, gone)) })
        assertNull(beside { picks.opens(IntentText.read(gone.intent)!!) })
    }

    @Test
    fun `an app of two icons opens by the one that was picked`() {
        val contacts = AppEntry("com.phone", "com.phone.Contacts", "אנשי קשר", emptyList())
        app.install("com.phone", "טלפון")
        val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(contacts.component)
            addIntentFilterForActivity(contacts.component, launcher)
        }
        runBlocking { graph.appIndex.all(refresh = true) }
        assertNull(beside { graph.appPicks().onTry(AppSteps.open(contacts)) })
        assertEquals("com.phone/.Contacts", shadowOf(app).nextStartedActivity.component?.flattenToShortString())
        // One saved by its package alone, before it was kept by its screen.
        val old = PlanCall(AppSteps.OPEN, AppSteps.open(contacts.copy(activity = "com.phone.Gone")).args)
        assertNull(beside { graph.appPicks().onTry(old) })
        assertEquals("com.phone", shadowOf(app).nextStartedActivity.component?.packageName)
    }

    /** Android lets no automation open a screen by itself: the page says that it will wait for a tap. */
    @Test
    fun `a screen that may not open by itself is said to wait for a tap`() {
        val vm = page()
        vm.setTrigger(headphones)
        vm.setStep(null, torch)
        idleUntil { vm.state.value.steps.size == 1 }
        assertFalse(vm.state.value.waitsForTap)
        vm.setStep(null, AutomationTiles.step(AppSteps.open(chat)))
        idleUntil { vm.state.value.steps.size == 2 }
        assertTrue(vm.state.value.waitsForTap)

        ShadowSettings.setCanDrawOverlays(true)
        vm.refresh()
        idleUntil { !vm.state.value.waitsForTap }

        ShadowSettings.setCanDrawOverlays(false)
        vm.refresh()
        idleUntil { vm.state.value.waitsForTap }
        vm.setTrigger(PlanCall(SaidCommands.TOOL))
        idleUntil { vm.state.value.command }
        assertFalse("a command runs while the assistant is seen", vm.state.value.waitsForTap)
    }
}
