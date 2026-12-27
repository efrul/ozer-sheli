package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.actions.ActionDraft
import io.github.efrul.ozersheli.ui.actions.ActionEdit
import io.github.efrul.ozersheli.ui.actions.ActionEditActions
import io.github.efrul.ozersheli.ui.actions.ActionEditScreen
import io.github.efrul.ozersheli.ui.actions.ActionPart
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.automations.StepLine
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/** The editor of a personal action (U17, docs/design/screens.md §17). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ActionEditScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun step(id: String, icon: Int, text: String, access: Access? = null) =
        ActionPart.Step(PlanStep(id, "x.y")) to StepLine(id, Piece(icon, text), missing = access)

    /** The torch, turned on, as "אור למדרגות", in the evening. */
    private val stairs = ActionEdit(
        name = "אור למדרגות",
        parts = listOf(ActionPart.Whole(ActionDoes.Toggle(Switch.TORCH, set = true))),
        showWhen = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0)),
        inTile = true,
    ).let { edit ->
        ActionDraft(
            id = "my:1",
            edit = edit,
            kept = edit,
            lines = listOf(StepLine("whole", Piece(OzerIcons.Torch, "פנס"))),
            called = "להדליק פנס",
            condition = Piece(OzerIcons.Schedule, "בין 19:00 ל-23:00"),
            canPin = true,
            loaded = true,
        )
    }

    private val leaving = listOf(
        step("s1", OzerIcons.Wifi, "לכבות וויפי"),
        step("s2", OzerIcons.DoNotDisturb, "לעבור למצב שקט", Access.DO_NOT_DISTURB),
        step("s3", OzerIcons.Chat, "וואטסאפ לאמא: יצאתי, אהיה אצלך בעוד חצי שעה"),
    ).let { steps ->
        ActionDraft(
            edit = ActionEdit(name = "יוצאים מהבית", parts = steps.map { it.first }, askFirst = true),
            lines = steps.map { it.second },
            called = "לכבות וויפי, לעבור למצב שקט",
            canPin = true,
            loaded = true,
        )
    }

    @Test
    fun editor() = compose.capture("action_edit") { ActionEditScreen(stairs, ActionEditActions()) }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneEditor() {
        editor()
        // "איפה להציג" (U45), below the fold on this phone.
        compose.onNodeWithText("קיצור במסך הבית").performScrollTo()
        compose.captureRoot("action_edit_where")
    }

    /** A new one with several steps, which asks first. */
    @Test
    fun steps() = compose.capture("action_edit_steps") { ActionEditScreen(leaving, ActionEditActions()) }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSteps() = steps()

    @Test
    fun empty() = compose.capture("action_edit_new") {
        ActionEditScreen(ActionDraft(loaded = true), ActionEditActions())
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneEmpty() = empty()

    /** "מה יקרה": the pickers of an automation, and before them the app's own actions. */
    @Test
    fun picker() {
        compose.setThemed { ActionEditScreen(ActionDraft(loaded = true), ActionEditActions()) }
        compose.onNodeWithText("פעולה").performClick()
        compose.captureScreen("action_edit_pick")
        compose.onNodeWithText("פעולות מוכנות").performClick()
        compose.captureScreen("action_edit_ready")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhonePicker() = picker()
}
