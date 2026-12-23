package io.github.efrul.ozersheli.ui.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.LocalOwnersProvider

/**
 * The dashboard ([content]), drawn below the screens of NavHost and not as one of them. Once it was shown it stays
 * composed while they cover it: composing it again took the first frame of every "back" 85 to 170 ms on a phone of 2016,
 * and up to half a second until Android had compiled the app (docs/architecture.md §6).
 *
 * While it is covered it is not measured, drawn, touched or read out, and the lifecycle of its entry in [nav] stops what
 * it collects. The ripple of the touch that opened the screen stops too: until Android 9 it would go on for most of a
 * second behind that screen, a frame of the whole window each time. The dashboard comes and goes with the transitions that
 * [DashboardPlace] sees, as the other screens do.
 *
 * It does not stay when, as it is covered, something in it has the focus or [stays] is false; nor when [look] changes,
 * which would compose all of it again behind the screen where the look is chosen. Then it is composed when it is shown
 * again, as the other screens are.
 */
@Composable
fun KeptDashboard(
    nav: NavController,
    fade: DashboardFade,
    look: Any,
    stays: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val entries by nav.visibleEntries.collectAsState()
    val entry = entries.lastOrNull { it.destination.hasRoute<HomeRoute>() }
    val saved = rememberSaveableStateHolder()
    val kept = remember(nav) { Kept() }
    // As NavHost has it: from when it is the last one, and until its transition to another is over. Under the screen of a
    // link that started the app it is only in the list, and was never shown.
    val shown = entry != null && (kept.shown || entry == entries.last())
    if (shown) {
        kept.entry = entry
        kept.look = look
    } else if (kept.look != look || kept.hasFocus || !stays()) {
        kept.entry = null
    }
    kept.shown = shown
    kept.entry?.LocalOwnersProvider(saved) {
        CompositionLocalProvider(LocalRippleConfiguration provides LocalRippleConfiguration.current.takeIf { shown }) {
            Layout(
                content = content,
                modifier = Modifier
                    .onFocusChanged { kept.hasFocus = it.hasFocus }
                    .then(if (shown) Modifier else Modifier.clearAndSetSemantics { }),
            ) { measurables, constraints ->
                val placeables = if (shown) measurables.map { it.measure(constraints) } else emptyList()
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeables.forEach { it.placeWithLayer(0, 0) { alpha = fade.value } }
                }
            }
        }
    }
}

/** What is known of the dashboard from one composition to the next. */
private class Kept {
    var entry: NavBackStackEntry? = null
    var shown = false
    var look: Any? = null
    var hasFocus = false
}

/** How much of the dashboard is seen in the transition between it and another screen: 1 is all of it. */
class DashboardFade {
    internal var running: State<Float>? by mutableStateOf(null)

    val value: Float get() = running?.value ?: 0f
}

/**
 * The dashboard's place among the screens of NavHost, which has nothing in it: [KeptDashboard] is what is drawn there,
 * as [fade] says. [spec] is how the screens fade, in (true) and out.
 */
@Composable
fun AnimatedContentScope.DashboardPlace(fade: DashboardFade, spec: (visible: Boolean) -> FiniteAnimationSpec<Float>) {
    val alpha = transition.animateFloat({ spec(targetState == EnterExitState.Visible) }, label = "dashboard") {
        if (it == EnterExitState.Visible) 1f else 0f
    }
    SideEffect { fade.running = alpha }
    // As large as the dashboard: NavHost has the size of the screen that it shows, and would cut the other one.
    Box(Modifier.fillMaxSize())
}
