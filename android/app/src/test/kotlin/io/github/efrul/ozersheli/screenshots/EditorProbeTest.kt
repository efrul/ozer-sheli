package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.espresso.IdlingPolicies
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

/** Temporary: which part of the reminder editor keeps laying itself out. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class EditorProbeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun probe(content: @Composable () -> Unit) {
        IdlingPolicies.setMasterPolicyTimeout(8, TimeUnit.SECONDS)
        compose.mainClock.autoAdvance = false
        compose.setThemed(content = content)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Composable
    private fun Editor() = ReminderEditorDialog(
        initial = ReminderDraft(
            id = 2,
            text = "להתקשר לסבתא",
            date = SampleData.now.toLocalDate(),
            time = SampleData.now.toLocalTime(),
            repeat = ReminderRepeat.WEEKLY,
        ),
        now = SampleData.now,
        onSave = {},
        onDismiss = {},
    )

    @Composable
    private fun Dialog(field: Boolean, rows: Int, label: Boolean = true) = AlertDialog(
        onDismissRequest = {},
        title = { Text("כותרת") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (field) {
                    OutlinedTextField(
                        value = "להתקשר לסבתא",
                        onValueChange = {},
                        label = if (label) ({ Text("על מה להזכיר?") }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                repeat(rows) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { FilterChip(selected = false, onClick = {}, label = { Text("כל שבוע") }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = {}) { Text("שמירה") } },
    )

    @Test
    @Config(qualifiers = Shots.PHONE)
    fun a_editorOnPhone() = probe { Editor() }

    @Test
    fun b_editorOnMiniWithoutLargeFont() = probe { Editor() }

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w349dp-h900dp-220dpi")
    fun c_editorOnTallMini() = probe { Editor() }

    @Test
    fun d_editorOnMini() {
        RuntimeEnvironment.setFontScale(Shots.MINI_PHONE_FONT)
        probe { Editor() }
    }

    @Test
    fun e_fieldAndOneRow() = probe { Dialog(field = true, rows = 1) }

    @Test
    fun f_fieldAndManyRows() = probe { Dialog(field = true, rows = 9) }

    @Test
    fun g_manyRowsAlone() = probe { Dialog(field = false, rows = 9) }

    @Test
    fun h_fieldWithoutLabelAndManyRows() = probe { Dialog(field = true, rows = 9, label = false) }
}
