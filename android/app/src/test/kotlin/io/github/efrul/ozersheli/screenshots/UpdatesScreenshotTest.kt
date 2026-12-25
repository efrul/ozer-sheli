package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.updates.UpdatesActions
import io.github.efrul.ozersheli.ui.updates.UpdatesScreen
import io.github.efrul.ozersheli.ui.updates.UpdatesUiState
import io.github.efrul.ozersheli.updates.AppUpdate
import io.github.efrul.ozersheli.updates.AppUpdateStatus
import io.github.efrul.ozersheli.updates.CheckError
import io.github.efrul.ozersheli.updates.CheckErrorKind
import io.github.efrul.ozersheli.updates.PackUpdateItem
import io.github.efrul.ozersheli.updates.UpdateOwner
import io.github.efrul.ozersheli.updates.UpdatesState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Updates (docs/design/screens.md §12, docs/platform/updates.md): a new version, pack updates, a private repository. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class UpdatesScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val checkedAt = SampleData.now.minusMinutes(5).atZone(SampleData.zone).toInstant().toEpochMilli()

    private val release = AppUpdate(
        version = "0.2.0-beta.1",
        versionCode = 20031,
        size = 14_567_890,
        notesUrl = "https://github.com/efrul/ozer-sheli/releases/tag/v0.2.0-beta.1",
        status = AppUpdateStatus.Ready,
    )

    @Test
    fun available() = compose.capture("updates") {
        UpdatesScreen(
            state = UpdatesUiState(
                loaded = true,
                version = "0.1.0",
                settings = UpdateSettings(channel = UpdateChannel.BETA),
                updates = UpdatesState(
                    lastCheckAt = checkedAt,
                    owner = UpdateOwner.InApp(ownInstaller = true),
                    app = release,
                    packs = listOf(
                        PackUpdateItem("core.notes", "פתקים", "0.1.0", "0.2.0", signed = true, builtin = true),
                        PackUpdateItem(
                            id = "core.time.alarms",
                            title = "שעונים מעוררים וטיימרים",
                            installedVersion = "0.1.0",
                            version = "0.1.1",
                            signed = false,
                            builtin = true,
                        ),
                    ),
                ),
                zone = SampleData.zone,
            ),
            actions = UpdatesActions(),
            onBack = {},
        )
    }

    @Test
    fun noFeedInChannel() = compose.capture("updates_no_feed") {
        UpdatesScreen(
            state = UpdatesUiState(
                loaded = true,
                version = "0.1.0",
                updates = UpdatesState(
                    lastCheckAt = checkedAt,
                    error = CheckError(CheckErrorKind.PRIVATE_REPOSITORY, 404),
                ),
                zone = SampleData.zone,
            ),
            actions = UpdatesActions(),
            onBack = {},
        )
    }

    @Test
    fun obtainiumDark() = compose.capture("updates_obtainium_dark", StylePresets.Calm, dark = true) {
        UpdatesScreen(
            state = UpdatesUiState(
                loaded = true,
                version = "0.1.0",
                settings = UpdateSettings(mode = UpdateMode.ASK),
                updates = UpdatesState(
                    lastCheckAt = checkedAt,
                    owner = UpdateOwner.Obtainium,
                    app = release.copy(status = AppUpdateStatus.Available),
                ),
                zone = SampleData.zone,
            ),
            actions = UpdatesActions(),
            onBack = {},
        )
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAvailable() = available()
}
