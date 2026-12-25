package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.actions.ActionDraft
import io.github.efrul.ozersheli.ui.actions.ActionEditActions
import io.github.efrul.ozersheli.ui.actions.ActionEditScreen
import io.github.efrul.ozersheli.ui.automations.Piece
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/** The editor of a personal action (U17, sketch `action-edit`): the torch, turned on, as "אור למדרגות", in the evening. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ActionEditScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val stairs = ActionDraft(
        id = "my:1",
        name = "אור למדרגות",
        does = ActionDoes.Toggle(Switch.TORCH, set = true),
        from = ActionCatalog.torch,
        showWhen = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0)),
        condition = Piece(OzerIcons.Schedule, "בין 19:00 ל-23:00"),
        inTile = true,
        canPin = true,
        loaded = true,
    )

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

    /** "מה יקרה": a request in words, then the app's actions. */
    @Test
    fun picker() {
        compose.setThemed { ActionEditScreen(ActionDraft(loaded = true), ActionEditActions()) }
        compose.onNodeWithText("בחירת פעולה").performClick()
        compose.captureScreen("action_edit_pick")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhonePicker() = picker()
}
