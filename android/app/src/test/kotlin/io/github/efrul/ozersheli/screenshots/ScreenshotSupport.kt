package io.github.efrul.ozersheli.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Shared setup for the Roborazzi screenshot tests. Reference images are committed under src/test/screenshots/
 * (the Roborazzi outputDir in build.gradle.kts); record them with `./gradlew :android:app:recordRoborazziDebug` and
 * check them with `verifyRoborazziDebug`.
 *
 * Every screen gets fixed data and a fixed clock, and wallpaper colors are off, so the images depend only on the code.
 */
internal object Shots {
    /** Hebrew, right to left, the phone of docs/dev/testing.md §3 (411×891dp) at xhdpi to keep the PNGs small. */
    const val PHONE = "he-rIL-ldrtl-w411dp-h891dp-xhdpi"

    /** The small phone of docs/dev/testing.md §3. */
    const val SMALL_PHONE = "he-rIL-ldrtl-w360dp-h640dp-xhdpi"

    const val SDK = 36

    private const val DIR = "src/test/screenshots"

    fun path(name: String) = "$DIR/$name.png"
}

/**
 * Sets [content] inside [OzerTheme] without wallpaper colors (the dynamic preset uses its fixed seed) and captures
 * the whole window as [name]. [fontScale] stands in for the system font size setting.
 */
internal fun ComposeContentTestRule.capture(
    name: String,
    preset: StylePreset = StylePresets.Expressive,
    dark: Boolean = false,
    shapes: ShapeFamily = preset.shapes,
    fontScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            OzerTheme(preset = preset, shapeFamily = shapes, darkTheme = dark, dynamicColor = false) { content() }
        }
    }
    onRoot().captureRoboImage(Shots.path(name))
}

/** The data the screens show: one morning in December, in Israel. */
internal object SampleData {
    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")

    /** Wednesday, 16 December 2026, 08:30. */
    val now: LocalDateTime = LocalDateTime.of(2026, 12, 16, 8, 30)

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private val created = millis(now.minusDays(3))

    private val tomorrowAt8 = now.plusDays(1).withHour(8).withMinute(0)

    val reminders = listOf(
        Reminder(
            id = 1,
            text = "לקחת את הכביסה מהמייבש",
            triggerAt = millis(now.withHour(9).withMinute(0)),
            createdAt = created,
        ),
        Reminder(
            id = 2,
            text = "להתקשר לסבתא",
            triggerAt = millis(now.withHour(17).withMinute(30)),
            repeat = ReminderRepeat.WEEKLY,
            createdAt = created,
        ),
        Reminder(id = 3, text = "לשלם את חשבון החשמל", triggerAt = millis(tomorrowAt8), createdAt = created),
    )

    val lists = listOf(
        ListSummary(id = 1, name = "קניות", icon = "cart", pinned = true, total = 8, doneCount = 3),
        ListSummary(id = 2, name = "משימות לבית", icon = "home", pinned = false, total = 5, doneCount = 1),
        ListSummary(id = 3, name = "מתנות לחנוכה", icon = null, pinned = false, total = 4, doneCount = 4),
    )

    val notes = listOf(
        Note(
            id = 1,
            title = "קוד לשער",
            body = "4512, ואחר כך המפתח הקטן",
            color = "yellow",
            pinned = true,
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 2,
            title = "רעיונות לסוף השבוע",
            body = "טיול בנחל עמוד, פיקניק בפארק הירקון, לבקר את דודה רינה",
            color = "teal",
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 3,
            title = "",
            body = "מידת נעליים של נועה: 31",
            color = "pink",
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 4,
            title = "מתכון לעוגיות",
            body = "2 כוסות קמח, כוס סוכר, 200 גרם חמאה, 2 ביצים, שוקולד צ׳יפס",
            color = null,
            createdAt = created,
            updatedAt = created,
        ),
        Note(
            id = 5,
            title = "חניה",
            body = "קומה 2, ליד המעלית",
            color = "blue",
            createdAt = created,
            updatedAt = created,
        ),
    )

    val shopping = TaskListWithItems(
        list = TaskList(id = 1, name = "קניות", icon = "cart", pinned = true, createdAt = created),
        items = listOf(
            "חלב" to false,
            "לחם מחמצת" to false,
            "עגבניות" to false,
            "גבינה צהובה" to false,
            "קפה" to false,
            "ביצים" to true,
            "תפוחים" to true,
            "שמן זית" to true,
        ).mapIndexed { index, (text, done) ->
            ListItem(id = index + 1L, listId = 1, text = text, done = done, position = index, createdAt = created)
        },
    )
}
