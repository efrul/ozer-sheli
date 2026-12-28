package io.github.efrul.ozersheli.ui.understanding

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.LearnedLayer
import io.github.efrul.ozersheli.engine.AllCapabilities
import io.github.efrul.ozersheli.engine.Expected
import io.github.efrul.ozersheli.engine.Expected.Mark
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Meaning
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Understood
import io.github.efrul.ozersheli.packs.PackStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock

/** "בדיקת ההבנה": how requests are marked, and the test that the APK carries with the app's own engine. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class UnderstandingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = TestScope(StandardTestDispatcher())
    private val assets = ApplicationProvider.getApplicationContext<Application>().assets
    private val asked = ArrayList<String>()

    @Before
    fun main() = Dispatchers.setMain(StandardTestDispatcher(scope.testScheduler))

    @After
    fun noMain() = Dispatchers.resetMain()

    private fun means(does: Meaning.Does, vararg tools: String) = Meaning(does, tools.map { Understood(it, it, 1.0) })

    private fun viewModel(cases: List<Expected> = emptyList(), meaning: suspend (String) -> Meaning?) =
        UnderstandingViewModel(
            meaning = {
                asked += it
                meaning(it)
            },
            cases = { cases },
            toolName = { "שם של $it" },
        )

    @Test
    fun `a request is right when what was meant is what is done`() {
        val cases = CheckCases.parse(
            "תדליק פנס\ttorch.set\nמה דעתך\t\nתדליק ותרשום\t+torch.set,notes.create\n\nלא שורה",
        )
        assertEquals(3, cases.size)
        val (torch, nothing, both) = cases
        assertEquals(Mark.RIGHT, torch.mark(means(Meaning.Does.RUN, "torch.set")))
        assertEquals(Mark.WRONG, torch.mark(means(Meaning.Does.RUN, "notes.create")))
        assertEquals(Mark.WRONG, torch.mark(means(Meaning.Does.SEVERAL, "torch.set", "notes.create")))
        assertEquals(Mark.ASKED, torch.mark(means(Meaning.Does.ASK, "notes.create", "torch.set")))
        assertEquals(Mark.MISSED, torch.mark(means(Meaning.Does.ASK, "notes.create")))
        assertEquals(Mark.MISSED, torch.mark(null))
        assertEquals(Mark.RIGHT, nothing.mark(means(Meaning.Does.ASK)))
        assertEquals(Mark.WRONG, nothing.mark(means(Meaning.Does.RUN, "web.search")))
        assertEquals(Mark.RIGHT, both.mark(means(Meaning.Does.SEVERAL, "torch.set", "notes.create")))
        assertEquals(Mark.WRONG, both.mark(means(Meaning.Does.RUN, "torch.set")))
    }

    @Test
    fun `one miss in a thousand is not a hundred percents`() {
        val marks = List(999) { Mark.RIGHT } + Mark.WRONG
        val result = CheckResult.of(marks, List(1000) { (it + 1) * 100_000L }, emptyList())
        assertEquals(listOf(99, 0, 0, 1), Mark.entries.map(result::percent))
        assertEquals(50 to 95, result.usualMillis to result.longMillis)
    }

    @Test
    fun `what is typed is read once the typing stops`() = scope.runTest {
        val vm = viewModel { means(Meaning.Does.RUN, it) }
        vm.setText("תדליק")
        advanceTimeBy(100)
        vm.setText("תדליק פנס")
        advanceUntilIdle()
        assertEquals(listOf("תדליק פנס"), asked)
        assertEquals("תדליק פנס", vm.state.value.meaning?.readings?.single()?.summary)
        vm.setText("")
        assertNull(vm.state.value.meaning)
    }

    @Test
    fun `the test counts, names what was missed, and can be stopped`() = scope.runTest {
        var gate: CompletableDeferred<Unit>? = null
        val cases = CheckCases.parse("א\ta.a\nב\tb.b\nג\t+a.a,b.b")
        val vm = viewModel(cases) {
            gate?.await()
            means(Meaning.Does.RUN, "a.a")
        }
        vm.check()
        advanceUntilIdle()
        val result = (vm.state.value.check as CheckState.Done).result
        assertEquals(1 to 2, result.count(Mark.RIGHT) to result.count(Mark.WRONG))
        assertEquals(
            listOf("ב" to "שם של b.b", "ג" to "שם של a.a + שם של b.b"),
            result.misses.map {
                it.text to it.meant
            },
        )
        gate = CompletableDeferred()
        vm.check()
        advanceUntilIdle()
        assertTrue(vm.state.value.check is CheckState.Running)
        vm.stop()
        gate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(CheckState.Ready, vm.state.value.check)
    }

    /** The requests of the APK, as a phone reads them: the packs, the lexicon and the learned layer that it carries. */
    @Test
    fun `the app understands most of the requests that it carries without asking`() {
        val layer = LearnedLayer(File(folder.root, "learned"), CoroutineScope(Job()), Dispatchers.Unconfined) {
            assets.open("nlu/learned/$it")
        }
        val nothing = object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent): LaunchResult = error("nothing is done")
        }
        val engine = EngineFactory(assets, PackStore(File(folder.root, "imported")))
            .create(emptyList(), nothing, AllCapabilities, Clock.systemDefaultZone(), learned = layer)
        val cases = CheckCases.parse(assets.open(CheckCases.ASSET).bufferedReader().use { it.readText() })
        assertTrue("${cases.size}", cases.size > 500)
        val marks = runBlocking { cases.map { it to it.mark(engine.meaning(it.text)) } }
        val result = CheckResult.of(marks.map { it.second }, emptyList(), emptyList())
        assertTrue("${result.counts}", result.percent(Mark.WRONG) <= 4)
        assertTrue("${result.counts}", result.percent(Mark.RIGHT) >= 85)
    }
}
