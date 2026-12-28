package io.github.efrul.ozersheli.screenshots

import android.content.res.Resources
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteWithItems
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.data.suggest.SuggestionSignals
import io.github.efrul.ozersheli.data.suggest.UpcomingReminder
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.nlu.ActionLabels
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.ui.notes.NoteDraft
import org.junit.Assert.assertEquals
import org.junit.rules.ExternalResource
import org.junit.runners.model.MultipleFailureException
import org.robolectric.RuntimeEnvironment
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

    /**
     * The densest phone the app is made for (docs/design/README.md §6): a small screen, with the system font at
     * [MINI_PHONE_FONT]. What fits here fits on every phone, so every screen and every widget has a shot of it, named
     * `*_mini_phone`, in which no text may be cut ([ShotDevice]).
     */
    const val MINI_PHONE = "he-rIL-ldrtl-w349dp-h597dp-220dpi"
    const val MINI_PHONE_FONT = 1.31f

    /** [MINI_PHONE] with the display size of Android's settings one step up: for what fits there by a few dp only. */
    const val MINI_PHONE_ZOOMED = "he-rIL-ldrtl-w339dp-h604dp-220dpi"

    const val SDK = 36

    private const val DIR = "src/test/screenshots"

    /** Whether the running test's device is [MINI_PHONE], the only one at 220 dpi. */
    val onMiniPhone: Boolean get() = Resources.getSystem().displayMetrics.densityDpi == 220

    /** The reference image of [name] on the test's device. */
    fun path(name: String) = if (onMiniPhone) "$DIR/${name}_mini_phone.png" else "$DIR/$name.png"
}

/**
 * The device of a screenshot test. Its class has it before the Compose rule (a lower `order`), since the activity reads
 * the font size when it starts.
 *
 * On the mini phone it sets the system font size. As on a phone, dialogs, which are windows of their own, get it too,
 * and text grows along the curve that Compose has for large fonts: small text more than titles.
 *
 * A shot that fails (it differs from its reference image, or cuts text) does so when the test ends, after the test's
 * other shots were taken.
 */
class ShotDevice : ExternalResource() {
    override fun before() {
        failures = mutableListOf()
        if (Shots.onMiniPhone) RuntimeEnvironment.setFontScale(Shots.MINI_PHONE_FONT)
    }

    override fun after() {
        val found = failures.orEmpty()
        failures = null
        MultipleFailureException.assertEmpty(found)
    }

    companion object {
        /** What failed in the running test; null in a class without this rule. */
        private var failures: MutableList<Throwable>? = null

        /** Runs [check], keeping its failure for the end of the test. */
        fun check(check: () -> Unit) {
            try {
                check()
            } catch (e: AssertionError) {
                failures?.add(e) ?: throw e
            }
        }
    }
}

/**
 * Sets [content] inside [OzerTheme] without wallpaper colors (the dynamic preset uses its fixed seed). [fontScale]
 * replaces the system font size, in the window's own content only.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun ComposeContentTestRule.setThemed(
    preset: StylePreset = StylePresets.Expressive,
    dark: Boolean = false,
    shapes: ShapeFamily = preset.shapes,
    fontScale: Float? = null,
    content: @Composable () -> Unit,
) {
    setContent {
        val system = LocalDensity.current
        val density = if (fontScale == null) system else Density(system.density, fontScale)
        CompositionLocalProvider(LocalDensity provides density) {
            OzerTheme(preset = preset, shapeFamily = shapes, darkTheme = dark, dynamicColor = false) {
                // The ripple of a tap spreads by the computer's clock and not by the test's, so a picture taken after a
                // tap would show another stage of it each time.
                CompositionLocalProvider(LocalRippleConfiguration provides null) { content() }
            }
        }
    }
}

/** Sets [content] as [setThemed] does and captures the whole window as [name]. */
internal fun ComposeContentTestRule.capture(
    name: String,
    preset: StylePreset = StylePresets.Expressive,
    dark: Boolean = false,
    shapes: ShapeFamily = preset.shapes,
    fontScale: Float? = null,
    content: @Composable () -> Unit,
) {
    setThemed(preset, dark, shapes, fontScale, content)
    captureRoot(name)
}

/** In the window now, even if a part of it only. The page beside the one that is shown may be there too, out of it. */
internal val isInWindow = SemanticsMatcher("is in the window") { it.layoutInfo.isPlaced && !it.boundsInRoot.isEmpty }

/** Captures the window as it is now, as [name]. */
internal fun ComposeContentTestRule.captureRoot(name: String) {
    ShotDevice.check { onRoot().captureRoboImage(Shots.path(name)) }
    ShotDevice.check { assertNothingCut(name, cutTexts()) }
    ShotDevice.check { assertAllNamed(name) }
}

/**
 * Captures every window as [name]: a dialog together with the screen under it. A dialog is a window of its own, so
 * [captureRoot], which takes the one Compose root, cannot.
 */
@OptIn(ExperimentalRoborazziApi::class)
internal fun ComposeContentTestRule.captureScreen(name: String) {
    // This capture does not wait for a dialog that is just opening, as the one of a Compose root does.
    waitForIdle()
    ShotDevice.check { captureScreenRoboImage(Shots.path(name)) }
    ShotDevice.check { assertNothingCut(name, cutTexts()) }
    ShotDevice.check { assertAllNamed(name) }
}

/**
 * On the mini phone, fails when [texts] of shot [name] are cut, other than the ones that may be. A reference image only
 * shows that something changed; this finds the text that a new screen, or a longer string, cuts.
 */
internal fun assertNothingCut(name: String, texts: List<String>) {
    if (Shots.onMiniPhone) assertEquals("$name: text that is cut", emptyList<String>(), texts - MAY_BE_CUT)
}

/** Fails when shot [name] has something to tap that TalkBack would call only "button": it has no text and no name. */
private fun SemanticsNodeInteractionsProvider.assertAllNamed(name: String) {
    val nameless = onAllNodes(hasClickAction() and !hasAnyName).fetchSemanticsNodes()
        .filterNot { it.boundsInRoot.isEmpty }
    assertEquals(
        "$name: buttons without a name",
        emptyList<String>(),
        nameless.map {
            "${it.boundsInRoot} ${it.config}"
        },
    )
}

private val hasAnyName = SemanticsMatcher("has a name") { node ->
    val config = node.config
    val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    texts.any { it.isNotBlank() } || SemanticsProperties.EditableText in config
}

/**
 * The texts on screen that do not fit their place: they end with "…", they are taller or wider than the room they got,
 * or a word of theirs is broken between two lines.
 */
private fun SemanticsNodeInteractionsProvider.cutTexts(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .mapNotNull { it.textLayout() }
        .filter { it.isCut() }
        .map { it.layoutInput.text.text }

private fun SemanticsNode.textLayout(): TextLayoutResult? {
    val results = mutableListOf<TextLayoutResult>()
    config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
    return results.firstOrNull()
}

private fun TextLayoutResult.isCut(): Boolean {
    val text = layoutInput.text.text
    // Not didOverflowWidth: for the semantics the text is laid out again, in all the width that it could have taken.
    // In a row that scrolls sideways a text takes the width it needs, and what is measured again is a pixel or two off.
    val limited = layoutInput.constraints.hasBoundedWidth
    return didOverflowHeight || (0 until lineCount).any { line ->
        val end = getLineEnd(line)
        isLineEllipsized(line) ||
            (limited && getLineRight(line) - getLineLeft(line) > size.width + 1) ||
            (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter())
    }
}

/** The texts that may be cut on the mini phone. */
private val MAY_BE_CUT = setOf(
    // What people wrote themselves, and the actions learned from their requests, can be longer than any room.
    "לקחת את הכביסה מהמייבש",
    "להתקשר לסבתא",
    "להחליף נורה במטבח, לתקן את הברז, לסדר את המחסן ועוד 1",
    "קוד לשער",
    "4512, ואחר כך המפתח הקטן",
    "מידת נעליים של נועה: 31",
    "מתכון לעוגיות",
    "2 כוסות קמח, כוס סוכר, 200 גרם חמאה, 2 ביצים, שוקולד צ׳יפס",
    "טיימר ל-10 דקות",
    "לנווט הביתה",
    "להתקשר לאמא",
    "קומה 2, ליד המעלית",
    "טיול בנחל עמוד, פיקניק בפארק הירקון, לבקר את דודה רינה",
    "רעיונות לסוף השבוע",
    // A list in the widget of the notes.
    "• חלב 3%\n• לחם אחיד פרוס\n• עגבניות\n• גבינה לבנה\n✓ ביצים L",
)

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

    /** Requests of the last weeks, as the history table keeps them, for the suggested actions. */
    val history: List<HistoryEntry> = buildList {
        var id = 1L
        fun add(text: String, tool: String, daysAgo: Long, hour: Int, minute: Int = 0) {
            val at = millis(now.minusDays(daysAgo).withHour(hour).withMinute(minute))
            add(HistoryEntry(id = id++, text = text, source = "voice", outcome = "done", toolId = tool, createdAt = at))
        }
        listOf(1L, 2L, 7L).forEach { add("טיימר לעשר דקות", "timer.set", it, 8, 20) }
        listOf(1L, 2L, 3L, 5L).forEach { add("נווט הביתה", "navigate.home", it, 17, 30) }
        listOf(1L, 3L, 4L).forEach { add("תתקשר לאמא", "phone.call", it, 18) }
        listOf(2L, 6L).forEach { add("להדליק את הפנס", "torch.set", it, 22) }
    }

    /** Neutral names for the learned actions, from the repository's lexicon, as the app names them. */
    private val actionLabels: ActionLabels by lazy {
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "nlu-data/he") }
            .first { it.isDirectory }
        ActionLabels(LexiconYaml.loadDir(dir.toPath()))
    }

    /** The ranked suggestions for [now]: a pinned note, the morning, habits, and the 09:00 reminder coming up. */
    val suggestions: List<RankedSuggestion> = SuggestionRanker(labeler = { actionLabels.of(it) }).rank(
        now = now.atZone(zone).toInstant(),
        zone = zone,
        history = history,
        pinned = listOf(ActionCatalog.NOTE),
        signals = SuggestionSignals(
            nextReminder = UpcomingReminder(
                text = "לקחת את הכביסה מהמייבש",
                at = now.withHour(9).withMinute(0).atZone(zone).toInstant(),
            ),
        ),
    )

    /** A list, which is a note with rows; two of them are not pinned. Quantities as in the sketch (the design review, D39). */
    val shopping = list(
        Note(id = 101, title = "קניות", body = "", pinned = true, createdAt = created, updatedAt = created),
        Triple("חלב", false, "×2"),
        Triple("לחם מחמצת", false, null),
        Triple("עגבניות", false, "1 ק״ג"),
        Triple("גבינה צהובה", false, null),
        Triple("קפה", false, null),
        Triple("ביצים", true, "12"),
        Triple("תפוחים", true, null),
        Triple("שמן זית", true, null),
    )

    val otherLists = listOf(
        list(
            Note(id = 102, title = "משימות לבית", body = "", createdAt = created, updatedAt = created),
            Triple("להחליף נורה במטבח", false, null),
            Triple("לתקן את הברז", false, null),
            Triple("לסדר את המחסן", false, null),
            Triple("לנקות חלונות", false, null),
            Triple("להזמין טכנאי", true, null),
        ),
        list(
            Note(id = 103, title = "מתנות לחנוכה", body = "", createdAt = created, updatedAt = created),
            Triple("ספר לנועם", true, null),
            Triple("פאזל", true, null),
        ),
    )

    val lists: List<Note> = (listOf(shopping) + otherLists).map { it.note }

    /** The rows of [lists], by their ids. */
    val rows: Map<Long, List<NoteItem>> = (listOf(shopping) + otherLists).associate { it.note.id to it.items }

    /** [lists], to choose one from. */
    val summaries: List<ListSummary> = (listOf(shopping) + otherLists).map { (note, items) ->
        ListSummary(note.id, note.title, note.pinned, total = items.size, doneCount = items.count { it.done })
    }

    private fun list(note: Note, vararg items: Triple<String, Boolean, String?>) = NoteWithItems(
        note = note.copy(checklist = true),
        items = items.mapIndexed { index, (text, done, quantity) ->
            NoteItem(
                // Those of "קניות" are 1, 2, 3.
                id = (note.id - 101) * 100 + index + 1,
                noteId = note.id,
                text = text,
                done = done,
                position = index,
                createdAt = created,
                quantity = quantity,
            )
        },
    )
}

/** An open list as its page has it. */
internal fun NoteWithItems.asDraft() = NoteDraft(
    id = note.id,
    title = note.title,
    body = note.body,
    color = note.color,
    pinned = note.pinned,
    loaded = true,
    checklist = note.checklist,
    items = items,
)
