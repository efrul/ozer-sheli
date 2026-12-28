package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.platform.HeadsetAnswer
import io.github.efrul.ozersheli.platform.HeadsetPress
import io.github.efrul.ozersheli.platform.VoiceOutput
import io.github.efrul.ozersheli.ui.backup.RestoreDialog
import io.github.efrul.ozersheli.ui.settings.DefaultAppChoice
import io.github.efrul.ozersheli.ui.settings.DefaultAppKind
import io.github.efrul.ozersheli.ui.settings.DefaultAppOption
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
import io.github.efrul.ozersheli.ui.settings.WikiDownload
import io.github.efrul.ozersheli.wiki.WikiFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId

/**
 * Settings (docs/design/screens.md §12): the topics, and the pages of speech, defaults, privacy and about.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class SettingsScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun settings() = compose.capture("settings") {
        SettingsScreen(
            state = SettingsUiState(
                loaded = true,
                isDefaultAssistant = true,
                micGranted = true,
                version = "0.1.0",
                packs = 29,
                automationsOn = 3,
                zmanimCity = ZmanimPlaces.find("tel_aviv")!!,
            ),
            actions = SettingsActions(),
            onBack = {},
        )
    }

    /**
     * The row of the default assistant flashed each time settings opened, and later it was the values that came late: the
     * screen drew before the phone was asked. Until the state is read there is only the title and the search.
     */
    @Test
    fun nothingIsShownBeforeTheStateIsRead() {
        var state by mutableStateOf(SettingsUiState())
        compose.setThemed { SettingsScreen(state = state, actions = SettingsActions(), onBack = {}) }
        compose.onNodeWithText("הגדרות").assertIsDisplayed()
        compose.onNodeWithText("דיבור והקשבה").assertDoesNotExist()
        compose.onNodeWithText(SET_DEFAULT).assertDoesNotExist()

        compose.runOnIdle { state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true) }
        compose.onNodeWithText("דיבור והקשבה").assertIsDisplayed()
        compose.onNodeWithText(SET_DEFAULT).assertDoesNotExist()
        compose.onNodeWithText("חסר", substring = true).assertDoesNotExist()

        compose.runOnIdle { state = SettingsUiState(loaded = true, isDefaultAssistant = false, micGranted = true) }
        compose.onNodeWithText(SET_DEFAULT).assertIsDisplayed()
    }

    /** The search touched the cards under it: there is room between them, also on a small phone with large text. */
    @Test
    fun theSearchDoesNotTouchTheRows() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = false, micGranted = true),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        val search = compose.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        val first = compose.onNodeWithText(SET_DEFAULT).getUnclippedBoundsInRoot()
        assertTrue("${first.top} after ${search.bottom}", first.top - search.bottom >= 12.dp)
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneTheSearchDoesNotTouchTheRows() = theSearchDoesNotTouchTheRows()

    /** "דיבור והקשבה", the first topic, as its page opens from the list. */
    @Test
    fun settingsVoice() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true, version = "0.5.0"),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        compose.onNodeWithText("דיבור והקשבה").performClick()
        compose.onNodeWithText("תשובה בקול").assertExists()
        compose.captureRoot("settings_voice")
        // Back leads to the list of topics, and not out of settings.
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("ברירות מחדל").assertExists()
    }

    /**
     * "תשובה בקול" only with chosen devices (U29): wired headphones and the paired Bluetooth devices, each chosen by the
     * whole row, and "יש חיבור עכשיו" under the one connected now.
     */
    @Test
    fun `words that are heard wrong`() {
        var fixes by mutableStateOf(listOf(HeardFix("נועה", "נועם"), HeardFix("מוביט אוס", "מוביטוס")))
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, hearing = fixes),
                actions = SettingsActions(
                    onHearing = { before, after -> fixes = listOfNotNull(after) + (fixes - setOfNotNull(before)) },
                ),
                onBack = {},
                initialTopic = SettingsTopic.HEARING,
            )
        }
        compose.captureRoot("settings_hearing")
        compose.onNodeWithText("מוביטוס").performClick()
        compose.onNodeWithText("מוביט אוס").performTextReplacement("מובי טוס")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(HeardFix("מובי טוס", "מוביטוס"), fixes.first())
        compose.onNodeWithText("הוספת תיקון").performClick()
        compose.onNodeWithText("שמירה").assertIsNotEnabled()
    }

    @Test
    fun settingsVoiceDevices() {
        val chosen = mutableListOf<Pair<String, Boolean>>()
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.5.0",
                    voiceReplies = VoiceReplies.DEVICES,
                    voiceDevices = setOf(BUDS, CAR, VoiceReplies.WIRED),
                    voiceOutputs = listOf(
                        VoiceOutput(VoiceReplies.WIRED, null, "headphones", connected = false),
                        VoiceOutput(BUDS, "האוזניות שלי", "headphones", connected = true),
                        VoiceOutput(CAR, "הרכב", "car", connected = false),
                    ),
                ),
                actions = SettingsActions(onVoiceDevice = { key, on -> chosen += key to on }),
                onBack = {},
                initialTopic = SettingsTopic.VOICE,
            )
        }
        // The last device at the bottom, so that the choices and the devices are seen together.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("הרכב"))
        compose.onNodeWithText("יש חיבור עכשיו").assertExists()
        compose.captureRoot("settings_voice_devices")
        compose.onNodeWithText("הרכב").performClick()
        assertEquals(listOf(CAR to false), chosen)
    }

    /** Without Bluetooth access the paired devices cannot be listed: a row asks for it, under wired headphones. */
    @Test
    fun settingsVoiceNoBluetooth() {
        var asked = false
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.5.0",
                    voiceReplies = VoiceReplies.DEVICES,
                    voiceOutputs = listOf(VoiceOutput(VoiceReplies.WIRED, null, "headphones", connected = true)),
                    bluetoothListed = false,
                ),
                actions = SettingsActions(onGrantBluetooth = { asked = true }),
                onBack = {},
                initialTopic = SettingsTopic.VOICE,
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("מכשירי בלוטות׳"))
        compose.onNodeWithText("מכשירי בלוטות׳").performClick()
        assertEquals(true, asked)
    }

    /**
     * "ברירות מחדל" (U28): the app of each kind, with what is chosen now. Navigation was chosen, messages ask each time,
     * and the calendar is left to Android.
     */
    @Test
    fun settingsDefaults() {
        val picked = mutableListOf<Pair<String, String?>>()
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.5.0",
                    defaultApps = DEFAULT_APPS,
                    alsoSay = mapOf(SettingsTopic.DEFAULTS to "תנווטו לקניון עזריאלי"),
                ),
                actions = SettingsActions(onDefaultApp = { key, value -> picked += key to value }),
                onBack = {},
                initialTopic = SettingsTopic.DEFAULTS,
            )
        }
        compose.onNodeWithText("לשאול בכל פעם").assertExists()
        compose.captureRoot("settings_defaults")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("אפשר גם לומר", substring = true))
        compose.captureRoot("settings_defaults_end")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("ניווט"))
        compose.onNodeWithText("ניווט").performClick()
        compose.captureScreen("settings_defaults_navigation")
        compose.onNodeWithText("אורגניק מאפס").performClick()
        assertEquals(listOf("core.navigation/nav_app" to "organic"), picked)
    }

    /** A page opened from the end of the list started in its middle: they scroll apart, and back finds the list there. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun aTopicOpensAtItsTop() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = false, micGranted = true),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        val topic = "הרשאות ופרטיות"
        // From the end of the list, which moved when it was measured without the search over it.
        compose.onNodeWithText("אודות ועדכונים").performScrollTo()
        compose.onNodeWithText("אוטומציות").performTouchInput { swipeUp(startY = 0f, endY = -900f) }
        val before = compose.onNodeWithText(topic).getUnclippedBoundsInRoot().top
        compose.onNodeWithText(topic).performClick()
        compose.onNodeWithText("מיקרופון").assertIsDisplayed()
        compose.onNodeWithContentDescription("חזרה").performClick()
        assertEquals(before, compose.onNodeWithText(topic).getUnclippedBoundsInRoot().top)
    }

    /** Opened at a topic ("התאמה" on a skill's page), back leaves settings instead of showing the list. */
    @Test
    fun backFromATopicOpenedDirectly() {
        var left = 0
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true, version = "0.5.0"),
                actions = SettingsActions(),
                onBack = { left++ },
                initialTopic = SettingsTopic.DEFAULTS,
            )
        }
        compose.onNodeWithContentDescription("חזרה").performClick()
        assertEquals(1, left)
    }

    /** A search finds a setting by a word of its explanation, and opens its topic. */
    @Test
    fun settingsSearch() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true, version = "0.5.0"),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        compose.onNodeWithContentDescription("חיפוש בהגדרות").performTextInput("רטט")
        compose.captureRoot("settings_search")
        compose.onNodeWithText("רטט בהקשבה", substring = true).performClick()
        compose.onNodeWithText("תשובה בקול").assertExists()
    }

    /** "גישה מתקדמת": the adb command only here, left to right, with a button that copies it. */
    @Test
    fun settingsAdvanced() = compose.capture("settings_advanced") {
        SettingsScreen(
            state = SettingsUiState(
                loaded = true,
                isDefaultAssistant = true,
                micGranted = true,
                version = "0.5.0",
                grantCommand = "adb shell pm grant io.github.efrul.ozersheli android.permission.WRITE_SECURE_SETTINGS",
            ),
            actions = SettingsActions(),
            onBack = {},
            initialTopic = SettingsTopic.ADVANCED,
        )
    }

    /** With root there is no computer in it: a touch takes the permission, and no command is shown. */
    @Test
    fun settingsAdvancedWithRoot() {
        var taken = 0
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.5.0",
                    rootAvailable = true,
                    rootActions = true,
                    grantCommand = "adb shell pm grant",
                ),
                actions = SettingsActions(onTakeSecureSettings = { taken++ }),
                onBack = {},
                initialTopic = SettingsTopic.ADVANCED,
            )
        }
        compose.captureRoot("settings_advanced_root")
        compose.onNodeWithText("adb shell", substring = true).assertDoesNotExist()
        compose.onNodeWithText("הגדרות מאובטחות").performClick()
        assertEquals(1, taken)
    }

    /** "לוח שנה וזמנים": the dates shown and chosen by, what is on the calendar, and the alert of a new event. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun settingsCalendar() {
        var calendar by mutableStateOf(CalendarSettings())
        var style by mutableStateOf(AlertStyle.SOUND)
        var asked = 0
        var fullScreenAsked = 0
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    calendar = calendar,
                    alertStyle = style,
                    fullScreenAllowed = false,
                ),
                actions = SettingsActions(
                    onCalendar = { calendar = it },
                    onGrantCalendar = { asked++ },
                    onAlertStyle = { style = it },
                    onAllowFullScreen = { fullScreenAsked++ },
                ),
                onBack = {},
                initialTopic = SettingsTopic.CALENDAR,
            )
        }
        compose.captureRoot("settings_calendar")
        compose.onAllNodesWithText("עברי").onFirst().performClick()
        assertEquals(CalendarDates.HEBREW, calendar.dates)
        // The phone's own calendars are asked for when their events are turned on.
        compose.onNodeWithText("אירועים מיומן הטלפון").performClick()
        assertEquals(1, asked)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("התראה לאירוע חדש"))
        // From Android 14 the full screen needs a permission, which is asked for once it is chosen.
        compose.onNodeWithText("איך להתריע").performScrollTo().performClick()
        compose.onNodeWithText("במסך מלא, עם צלצול").performClick()
        assertEquals(AlertStyle.FULL, style)
        assertEquals(1, fullScreenAsked)
        compose.onNodeWithText("להרשות התראה במסך מלא").performScrollTo().performClick()
        assertEquals(2, fullScreenAsked)
        compose.onNodeWithText("התראה לאירוע חדש").performScrollTo().performClick()
        compose.captureScreen("settings_calendar_alert")
        compose.onNodeWithText("יום לפני").performClick()
        assertEquals(24 * 60, calendar.alert)
    }

    /** "ויקיפדיה בלי רשת": the page before a file was picked, and with one, after another that does not open was picked. */
    @Test
    fun settingsWiki() {
        var file by mutableStateOf<WikiFile>(WikiFile.None)
        var refused by mutableStateOf<WikiFile?>(null)
        val downloads = mutableListOf<WikiDownload>()
        var picked = 0
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    wiki = file,
                    wikiRefused = refused,
                ),
                actions = SettingsActions(
                    onPickWiki = { picked++ },
                    onForgetWiki = { file = WikiFile.None },
                    onDownloadWiki = downloads::add,
                ),
                onBack = {},
            )
        }
        compose.onNodeWithText("ויקיפדיה בלי רשת").performClick()
        compose.captureRoot("settings_wiki_none")
        compose.onNodeWithText("בחירת קובץ").performClick()
        assertEquals(1, picked)
        compose.onNodeWithText("כל הערכים, הפתיח בלבד").performClick()
        assertEquals(listOf(WikiDownload.OPENINGS), downloads)

        file = WikiFile.Ready("ויקיפדיה", LocalDate.of(2026, 7, 31), 819_746_791)
        refused = WikiFile.Damaged
        compose.captureRoot("settings_wiki")
        refused = null
        file = WikiFile.Gone
        compose.onNodeWithText("הקובץ לא נמצא").performClick()
        assertEquals(2, picked)
        // The list of topics says it too.
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("הקובץ לא נמצא").assertIsDisplayed()
        compose.onNodeWithText("ויקיפדיה בלי רשת").performClick()
        compose.onNodeWithText("להפסיק להשתמש בקובץ").performClick()
        compose.onNodeWithText("בחירת קובץ").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsWiki() = settingsWiki()

    /** The zmanim of "לוח שנה וזמנים": sunrise and sunset by the height of the city, which can be written, or of a plain. */
    @Test
    fun settingsZmanimHeight() {
        val haifa = ZmanimPlaces.find("haifa")!!
        var place by mutableStateOf(haifa)
        var here by mutableStateOf(false)
        val written = mutableListOf<Int?>()
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    zmanimCity = place,
                    zmanimHere = here,
                    zmanimHeightKnown = 101,
                ),
                actions = SettingsActions(
                    onZmanimByElevation = { place = place.copy(byElevation = it) },
                    onZmanimElevation = {
                        written += it
                        place = place.copy(elevation = it?.toDouble() ?: haifa.elevation)
                    },
                ),
                onBack = {},
                initialTopic = SettingsTopic.CALENDAR,
            )
        }
        compose.onNodeWithText("גובה המקום").performScrollTo()
        compose.captureRoot("settings_zmanim_height")
        compose.onNodeWithText("101 מ׳").performClick()
        compose.onNodeWithText("הגובה שידוע לעיר הזו: 101 מ׳").assertIsDisplayed()
        compose.captureScreen("settings_zmanim_height_dialog")
        compose.onNodeWithText("101").performTextReplacement("4000")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithText("4000").performTextReplacement("300")
        compose.onNodeWithText("אישור").performClick()
        // The height that the app knows is no height of the user's own.
        compose.onNodeWithText("300 מ׳").performClick()
        compose.onNodeWithText("300").performTextReplacement("101")
        compose.onNodeWithText("אישור").performClick()
        assertEquals(listOf(300, null), written)
        // Where the phone is, the height goes with it: it is only shown.
        compose.runOnIdle { here = true }
        compose.onNodeWithText("101 מ׳").performClick()
        compose.onNodeWithText("הגובה שידוע לעיר הזו: 101 מ׳").assertDoesNotExist()
        // A plain has none.
        compose.onNodeWithText("מישור").performClick()
        assertFalse(place.byElevation)
        compose.onNodeWithText("גובה המקום").assertDoesNotExist()
        compose.onNodeWithText("כמו במישור, בגובה פני הים").assertExists()
    }

    /** "מקומות": home, work and the places that were added, and one of them open. */
    @Test
    fun settingsPlace() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.3.0",
                    places = listOf(
                        SavedPlace(
                            SavedPlace.HOME,
                            address = "הרצל 10, ירושלים",
                            position = SavedPosition(31.78, 35.21),
                        ),
                        SavedPlace(SavedPlace.WORK),
                        SavedPlace("1", "סבא וסבתא", address = "הנביאים 5, חיפה"),
                        SavedPlace("2", "חדר כושר", position = SavedPosition(31.79, 35.20)),
                    ),
                ),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.DEFAULTS,
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("הוספת מקום"))
        compose.onNodeWithText("הרצל 10, ירושלים · המיקום שמור").assertExists()
        compose.captureRoot("settings_places")
        // A text field keeps a cursor ticking: the clock moves by hand from here on.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("חדר כושר").performClick()
        panelOpens()
        compose.captureScreen("settings_place")
    }

    /** "מקום חדש": a name, and where it is by address or by standing there. */
    @Test
    fun settingsPlaceNew() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true, version = "0.3.0"),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.DEFAULTS,
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("הוספת מקום"))
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("הוספת מקום").performClick()
        panelOpens()
        compose.captureScreen("settings_place_new")
    }

    /** With the clock moved by hand: the panel's window comes first, and then the panel rises in it. */
    private fun panelOpens() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
    }

    /** "פרטיות": private requests on a locked phone, off until the user lets them run, and the history under them. */
    @Test
    fun settingsPrivacy() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, isDefaultAssistant = true, micGranted = true, version = "0.4.0"),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.PRIVACY,
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("פרטיות"))
        compose.onNodeWithText("בקשות פרטיות בטלפון נעול").assertIsDisplayed()
        compose.captureRoot("settings_privacy")
    }

    /** "אודות ועדכונים": a version reads from left to right, and not "beta.1-0.4.0" (the use review, U14). */
    @Test
    fun settingsAbout() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.4.0-beta.1",
                ),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.ABOUT,
            )
        }
        compose.onNodeWithText("גרסה \u20660.4.0-beta.1\u2069").assertIsDisplayed()
        compose.onNodeWithText("רישיונות קוד פתוח").assertExists()
        compose.captureRoot("settings_about")
        compose.onNodeWithText("שחזור מקובץ").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("ביטול השחזור האחרון").assertDoesNotExist()
    }

    /** Before a restore: when the backup is from, and what is in it (docs/platform/backup.md). */
    @Test
    fun restoreAsksWithWhatIsInTheBackup() {
        val file = """{"format": "ozer-backup/1", "made": "2026-12-27T18:05:00Z", "database": 9,
            "tables": {"notes": [{}, {}, {}], "lists": [{}], "reminders": [{}, {}]}}"""
        val backup = (Backup.read(file) as Backup.Read.Ok).backup
        compose.setThemed { RestoreDialog(backup, ZoneId.of("Asia/Jerusalem"), onRestore = {}, onDismiss = {}) }
        compose.onNodeWithText("3 פתקים, רשימה אחת, 2 תזכורות", substring = true).assertIsDisplayed()
        compose.captureScreen("settings_restore")
    }

    /**
     * "כפתור האוזניות" when another app may answer it: with no default, what to choose in Android's question, and with
     * another app chosen, where to clear it (docs/platform/assistant.md §3.1).
     */
    @Test
    fun settingsHeadset() {
        val chosen = mutableListOf<HeadsetPress>()
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.4.0",
                    headset = mapOf(
                        HeadsetPress.BLUETOOTH to HeadsetAnswer.Asks,
                        HeadsetPress.WIRED to HeadsetAnswer.Other("com.example.voice", "חיפוש קולי"),
                    ),
                ),
                actions = SettingsActions(onHeadset = chosen::add),
                onBack = {},
                initialTopic = SettingsTopic.VOICE,
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("כפתור האוזניות"))
        compose.onNodeWithText("בלוטות׳: אין ברירת מחדל · חוטיות: חיפוש קולי").performClick()
        compose.captureScreen("settings_headset")
        // In the dialog, which is the last window: the card of the default assistant has a "שינוי" too.
        compose.onAllNodesWithText("בחירה").onLast().performClick()
        compose.onAllNodesWithText("שינוי").onLast().performClick()
        assertEquals(listOf(HeadsetPress.BLUETOOTH, HeadsetPress.WIRED), chosen)
    }

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettings() = settings()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsHeadset() = settingsHeadset()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsPlace() = settingsPlace()

    /**
     * The rest of "דיבור", which [settings] shows on a larger phone: listening after a question, the sound and the
     * vibration of listening (the use review, U9 and U10), and a headset's button that Android asks about at every press.
     */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsListening() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    loaded = true,
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.4.0",
                    headset = HeadsetPress.entries.associateWith { HeadsetAnswer.Asks },
                ),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.VOICE,
            )
        }
        // The first of them goes to the top of the list, and the others follow it.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("הקשבה אחרי שאלה"))
        compose.captureRoot("settings_listening")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsPrivacy() = settingsPrivacy()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsVoice() = settingsVoice()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsVoiceDevices() = settingsVoiceDevices()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsDefaults() = settingsDefaults()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsSearch() = settingsSearch()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsAdvanced() = settingsAdvanced()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsAbout() = settingsAbout()

    private companion object {
        val DEFAULT_APPS = listOf(
            DefaultAppChoice(
                DefaultAppKind.NAVIGATION,
                "core.navigation/nav_app",
                listOf(
                    DefaultAppOption("waze", "וויז"),
                    DefaultAppOption("gmaps", "גוגל מפות"),
                    DefaultAppOption("organic", "אורגניק מאפס"),
                    DefaultAppOption("osmand", "אוסמאנד"),
                ),
                defaultId = "waze",
                canAsk = true,
                chosen = "gmaps",
            ),
            DefaultAppChoice(
                DefaultAppKind.MUSIC,
                "core.music/music_player",
                listOf(DefaultAppOption("com.sec.android.app.music", "סמסונג")),
                defaultId = null,
                canAsk = false,
            ),
            DefaultAppChoice(
                DefaultAppKind.MESSAGES,
                "core.messages/msg_app",
                listOf(DefaultAppOption("sms", "הודעה"), DefaultAppOption("whatsapp", "וואטסאפ")),
                defaultId = "sms",
                canAsk = true,
                chosen = ChoiceStore.ASK,
            ),
            DefaultAppChoice(
                DefaultAppKind.CALENDAR,
                "core.calendar/cal_app",
                listOf(DefaultAppOption("own", "יומן העוזר"), DefaultAppOption("phone", "יומן הטלפון")),
                defaultId = "own",
                canAsk = false,
            ),
            DefaultAppChoice(
                DefaultAppKind.TIMER,
                "core.time.alarms/clock_app",
                listOf(DefaultAppOption("own", "העוזר"), DefaultAppOption("phone", "אפליקציית השעון")),
                defaultId = "own",
                canAsk = false,
            ),
        )

        const val SET_DEFAULT = "הגדרה כעוזר ברירת מחדל"

        val BUDS = VoiceReplies.bluetoothKey("00:00:5E:00:53:01")
        val CAR = VoiceReplies.bluetoothKey("00:00:5E:00:53:02")
    }
}
