package io.github.efrul.ozersheli.ui.onboarding

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.customize.PresetCard

/** The steps of the onboarding (docs/design/screens.md §11), in order. Every one can be skipped. */
enum class OnboardingStep(@DrawableRes val icon: Int, @StringRes val title: Int, @StringRes val body: Int) {
    WELCOME(OzerIcons.Golem, R.string.onboarding_welcome_title, R.string.onboarding_welcome_body),
    ASSISTANT(OzerIcons.Sparkle, R.string.onboarding_assistant_title, R.string.onboarding_assistant_body),
    ACCESS(OzerIcons.Mic, R.string.onboarding_access_title, R.string.onboarding_access_body),
    MORE(OzerIcons.Person, R.string.onboarding_more_title, R.string.onboarding_more_body),
    STYLE(OzerIcons.Palette, R.string.onboarding_style_title, R.string.onboarding_style_body),
    FINISH(OzerIcons.CheckCircle, R.string.onboarding_finish_title, R.string.onboarding_finish_body),
    ;

    val number: Int get() = ordinal + 1

    fun next(): OnboardingStep? = entries.getOrNull(ordinal + 1)

    fun previous(): OnboardingStep? = entries.getOrNull(ordinal - 1)
}

/** What is already set, read on resume: the step rows show it instead of a button. */
@Immutable
data class OnboardingUiState(
    val isDefaultAssistant: Boolean = false,
    val micGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val batteryExempt: Boolean = false,
    /**
     * Whether this phone needs the battery exemption for reminders to come on time: its maker stops apps in the
     * background, or it already stopped this one ([OnboardingGrants.needsBatteryExemption]). Without it the row is not
     * shown (docs/design/screens.md §11, U30).
     */
    val batteryNeeded: Boolean = true,
    /** Whether the phone has Unihertz's "App blocker", which stops the app until it is excluded there. */
    val appBlocker: Boolean = false,
    val preset: PresetId = PresetId.DYNAMIC,
    val dark: Boolean = false,
    /** Wallpaper colors in the style previews; off in screenshot tests. */
    val dynamicColor: Boolean = true,
)

class OnboardingActions(
    val onSetDefaultAssistant: () -> Unit = {},
    val onGrantMic: () -> Unit = {},
    val onGrantNotifications: () -> Unit = {},
    val onGrantContacts: () -> Unit = {},
    val onBattery: () -> Unit = {},
    val onAppBlocker: () -> Unit = {},
    val onPreset: (PresetId) -> Unit = {},
    val onStep: (OnboardingStep) -> Unit = {},
    /** Finished or skipped to the end: back to the dashboard, and the welcome card goes away. */
    val onFinish: () -> Unit = {},
)

/**
 * The onboarding (docs/design/screens.md §11): one step per screen, with what it is for, a button that does it (or
 * "מוכן" when it is already done), and "הבא" or "דילוג". Nothing here is required: the assistant works from the app,
 * the widgets and the tile without the role or any permission.
 */
@Composable
fun OnboardingScreen(
    step: OnboardingStep,
    state: OnboardingUiState,
    actions: OnboardingActions,
    modifier: Modifier = Modifier,
) {
    val spacing = OzerTheme.spacing
    val total = OnboardingStep.entries.size
    // A low screen, in text lines: the illustration gives its place to the rows and buttons (U30).
    val compact = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale < COMPACT_HEIGHT
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = spacing.screen, vertical = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_step, step.number, total),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            WavyProgress(progress = { step.number / total.toFloat() }, modifier = Modifier.fillMaxWidth())
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = if (compact) 20.dp else 40.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val title = stringResource(step.title)
                if (compact) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        IconContainer(
                            icon = step.icon,
                            size = 48.dp,
                            iconSize = 24.dp,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(title, style = MaterialTheme.typography.headlineMediumEmphasized)
                    }
                } else {
                    OnboardingIllustration(step)
                    Text(title, style = MaterialTheme.typography.headlineMediumEmphasized)
                }
                val body = when {
                    step == OnboardingStep.MORE && state.appBlocker -> R.string.onboarding_more_body_blocker
                    step == OnboardingStep.MORE && !state.batteryNeeded -> R.string.onboarding_more_body_contacts
                    else -> step.body
                }
                Text(
                    addressedString(body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StepContent(step, state, actions)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                step.previous()?.let { previous ->
                    TextButton(onClick = {
                        actions.onStep(previous)
                    }) { Text(stringResource(R.string.onboarding_back)) }
                }
                Spacer(Modifier.weight(1f))
                val next = step.next()
                if (next == null) {
                    Button(onClick = actions.onFinish) { Text(stringResource(R.string.onboarding_done)) }
                } else {
                    if (step != OnboardingStep.WELCOME) {
                        TextButton(onClick = actions.onFinish) { Text(stringResource(R.string.onboarding_skip)) }
                    }
                    Button(onClick = { actions.onStep(next) }) {
                        Text(
                            stringResource(
                                if (step ==
                                    OnboardingStep.WELCOME
                                ) {
                                    R.string.welcome_action
                                } else {
                                    R.string.onboarding_next
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepContent(step: OnboardingStep, state: OnboardingUiState, actions: OnboardingActions) {
    when (step) {
        OnboardingStep.WELCOME -> Unit

        OnboardingStep.ASSISTANT -> GrantRow(
            icon = OzerIcons.Sparkle,
            label = R.string.onboarding_assistant_title,
            done = state.isDefaultAssistant,
            action = R.string.onboarding_assistant_action,
            onClick = actions.onSetDefaultAssistant,
        )

        OnboardingStep.ACCESS -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GrantRow(OzerIcons.Mic, R.string.onboarding_mic, state.micGranted, onClick = actions.onGrantMic)
            GrantRow(
                OzerIcons.Notifications,
                R.string.onboarding_notifications,
                state.notificationsGranted,
                onClick = actions.onGrantNotifications,
            )
        }

        OnboardingStep.MORE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GrantRow(
                OzerIcons.Person,
                R.string.onboarding_contacts,
                state.contactsGranted,
                onClick = actions.onGrantContacts,
            )
            // Whether the app is excluded there is not something the phone tells: the row only opens it.
            if (state.appBlocker) {
                GrantRow(
                    OzerIcons.Battery,
                    R.string.onboarding_blocker,
                    done = false,
                    action = R.string.action_open,
                    onClick = actions.onAppBlocker,
                )
            } else if (state.batteryNeeded) {
                GrantRow(
                    OzerIcons.Battery,
                    R.string.onboarding_battery,
                    state.batteryExempt,
                    onClick = actions.onBattery,
                )
            }
        }

        OnboardingStep.STYLE -> LazyRow(
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(StylePresets.all, key = { it.id.name }) { preset ->
                PresetCard(
                    preset = preset,
                    selected = preset.id == state.preset,
                    dark = state.dark,
                    dynamicColor = state.dynamicColor,
                    onClick = { actions.onPreset(preset.id) },
                )
            }
        }

        OnboardingStep.FINISH -> Surface(
            shape = OzerTheme.shapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.onboarding_finish_examples),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

/** One thing to allow: its name, and a button, or "מוכן" with a check when it is already allowed. */
@Composable
private fun GrantRow(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    done: Boolean,
    @StringRes action: Int = R.string.onboarding_allow,
    onClick: () -> Unit,
) {
    Surface(
        shape = OzerTheme.shapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (done) {
                Icon(
                    painterResource(OzerIcons.CheckCircle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    stringResource(R.string.onboarding_granted),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                FilledTonalButton(onClick = onClick) { Text(stringResource(action)) }
            }
        }
    }
}

/** Below this height in text lines (dp divided by the font size), the onboarding has no room for its illustration. */
private const val COMPACT_HEIGHT = 600f
