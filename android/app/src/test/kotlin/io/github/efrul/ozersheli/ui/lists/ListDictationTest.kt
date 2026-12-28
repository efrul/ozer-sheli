package io.github.efrul.ozersheli.ui.lists

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.ui.common.Dictated
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A long dictation into a list: each line is an item, and only what was added now is corrected (screens.md §6). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class ListDictationTest {
    private val graph = ApplicationProvider.getApplicationContext<OzerApp>().graph

    private fun texts(id: Long) = runBlocking {
        graph.lists.all.first()
    }.first { it.list.id == id }.open.map { it.text }

    private fun await(id: Long, vararg expected: String) {
        val end = System.nanoTime() + 20_000_000_000
        while (texts(id) != expected.toList()) {
            if (System.nanoTime() > end) assertEquals(expected.toList(), texts(id))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
    }

    @Test
    fun `items are added as they are said, and the last one is corrected`() {
        val list = runBlocking { graph.lists.findOrCreate("לטיול").first }
        runBlocking { graph.lists.addItems(list.id, listOf("אוהל")) }
        val vm = ListViewModel(graph, list.id)
        vm.state.launchIn(MainScope())
        read(vm)
        vm.dictated(Dictated.Words("שק שינה\nפנס, מים", first = true))
        await(list.id, "אוהל", "שק שינה", "פנס", "מים")
        vm.dictated(Dictated.DropLine)
        vm.dictated(Dictated.DropWord)
        await(list.id, "אוהל", "שק שינה")
        vm.dictated(Dictated.DropWord)
        vm.dictated(Dictated.DropLine)
        // What was there before the dictation is not taken by "the last one".
        vm.dictated(Dictated.DropLine)
        vm.dictated(Dictated.Words("כרית"))
        await(list.id, "אוהל", "כרית")
    }

    @Test
    fun `what is said quickly is done in its order`() {
        val list = runBlocking { graph.lists.findOrCreate("לטיול").first }
        val vm = ListViewModel(graph, list.id)
        vm.state.launchIn(MainScope())
        read(vm)
        repeat(30) {
            vm.dictated(Dictated.Words("פנס"))
            vm.dictated(Dictated.DropLine)
        }
        vm.dictated(Dictated.Words("כרית"))
        await(list.id, "כרית")
    }

    private fun read(vm: ListViewModel) {
        val end = System.nanoTime() + 20_000_000_000
        while (vm.state.value.current == null) {
            assertTrue("the list is read", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
    }
}
