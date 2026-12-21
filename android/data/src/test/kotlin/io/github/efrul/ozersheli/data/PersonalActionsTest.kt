package io.github.efrul.ozersheli.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.PersonalActions
import io.github.efrul.ozersheli.data.action.PersonalActions.Companion.toAction
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.PersonalAction
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** The user's own actions (U17): stored in the `actions` table of version 7, and read back as actions. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PersonalActionsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), zone)
    private lateinit var db: OzerDatabase

    @Before
    fun open() {
        db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
    }

    @After
    fun close() = db.close()

    @Test
    fun eachKindIsStoredAndReadBack() = runTest {
        val repo = PersonalActions(db.actions(), clock)
        val stairs = repo.save(Action("", "אור למדרגות", "torch", ActionDoes.Toggle(Switch.TORCH, set = true)))
        val work = repo.save(Action("", "לעבודה", "lightbulb", ActionDoes.Say("תנווט לעבודה")))
        val note = repo.save(Action("", "רעיון", "note", ActionDoes.OpenScreen(AppScreen.NEW_NOTE)))
        val air = repo.save(Action("", "טיסה", "airplane", ActionDoes.Toggle(Switch.AIRPLANE)))
        assertTrue(listOf(stairs, work, note, air).all { it.startsWith(PersonalActions.PREFIX) })

        val all = repo.actions.first()
        assertEquals(listOf("אור למדרגות", "לעבודה", "רעיון", "טיסה"), all.map { it.label })
        assertEquals(ActionDoes.Toggle(Switch.TORCH, set = true), all[0].does)
        assertEquals(ActionDoes.Say("תנווט לעבודה"), all[1].does)
        assertEquals(ActionDoes.OpenScreen(AppScreen.NEW_NOTE), all[2].does)
        assertEquals(ActionDoes.Toggle(Switch.AIRPLANE), all[3].does)

        repo.save(all[1].copy(label = "  נסיעה לעבודה "))
        assertEquals("נסיעה לעבודה", repo.get(work)?.label)
        repo.delete(note)
        assertEquals(3, repo.all().size)
    }

    @Test
    fun anActionIsFoundByItsNameAsSaidOrTyped() = runTest {
        val repo = PersonalActions(db.actions(), clock)
        repo.save(Action("", "שלום בית", "lightbulb", ActionDoes.Say("תתקשר לנועה")))
        repo.save(Action("", "Good Night!", "torch", ActionDoes.Toggle(Switch.TORCH, set = false)))

        assertEquals("שלום בית", repo.named("שלום  בית.")?.label)
        assertEquals("Good Night!", repo.named("good night")?.label)
        assertNull(repo.named("שלום"))
        assertNull(repo.named("שלום בית תתקשר לנועה"))
        assertNull(repo.named(" ? "))
    }

    @Test
    fun showWhenIsStoredAsPlanConditionsAndReadBack() = runTest {
        val evening = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0))
        assertEquals(
            """{"if":[{"call":"condition.time.between","args":{"from":"19:00","to":"23:00"}}]}""",
            evening.toJson(),
        )
        assertEquals("""{"call":"condition.time.between","args":{"from":"19:00","to":"23:00"}}""", evening.condition())
        assertEquals(evening, ShowWhen.parse(evening.toJson()))
        assertEquals(ShowWhen.Headphones, ShowWhen.parse(ShowWhen.Headphones.toJson()))
        assertEquals(ShowWhen.Car, ShowWhen.parse(ShowWhen.Car.toJson()))
        assertEquals(ShowWhen.Always, ShowWhen.parse(null))
        assertNull(ShowWhen.Always.condition())
        val two = """{"if":[{"call":"condition.headphones"},{"call":"condition.charging"}]}"""
        assertEquals("kept as it is", ShowWhen.Other(two), ShowWhen.parse(two))
        assertEquals(
            """{"all":[{"call":"condition.headphones"},{"call":"condition.charging"}]}""",
            ShowWhen.Other(two).condition(),
        )

        val repo = PersonalActions(db.actions(), clock)
        val id = repo.save(Action("", "מוזיקה", "music", ActionDoes.Say("המשך לנגן")), ShowWhen.Headphones)
        repo.save(Action("", "פנס", "torch", ActionDoes.Toggle(Switch.TORCH)))
        assertEquals(mapOf(id to ShowWhen.Headphones), repo.showWhen.first())
        assertEquals(ShowWhen.Headphones, repo.showWhenOf(id))
    }

    @Test
    fun anActionThisVersionCannotReadIsLeftOut() {
        fun row(kind: String, target: String?) =
            PersonalAction(id = "my:x", name = "x", kind = kind, target = target, createdAt = 0, updatedAt = 0)
        assertNull(row(PersonalAction.KIND_OPEN_SCREEN, """{"screen": "calendar.month"}""").toAction())
        assertNull(row("teleport", null).toAction())
        assertNull("steps come with the automation editor", row(PersonalAction.KIND_RUN_PLAN, null).toAction())
        assertNull(row(PersonalAction.KIND_SAY, "not json").toAction())
        assertEquals(
            ActionDoes.Toggle(Switch.WIFI, set = false),
            row(
                PersonalAction.KIND_TOGGLE,
                """{"tool": "setting.switch", "args": {"setting": "wifi", "state": "off"}}""",
            ).toAction()?.does,
        )
    }

    @Test
    fun aPinnedPersonalActionIsRankedFirst() {
        val mine = Action("my:1", "אור למדרגות", "torch", ActionDoes.Toggle(Switch.TORCH, set = true))
        val ranked = SuggestionRanker().rank(
            clock.instant(),
            zone,
            emptyList(),
            pinned = listOf("my:1"),
            personal = listOf(mine),
        )
        assertEquals(mine, ranked.first().action)
        assertTrue(ranked.first().pinned)
        val unpinned = SuggestionRanker().rank(clock.instant(), zone, emptyList(), personal = listOf(mine))
        assertTrue("not suggested until \"מתי להציג\"", unpinned.none { it.id == "my:1" })
    }
}
