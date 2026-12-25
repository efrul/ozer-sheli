package io.github.efrul.ozersheli.ui.icons

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlaces
import io.github.efrul.ozersheli.automations.AutomationShortcuts
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.executors.AutomationNames
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.DictationShortcuts
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.surfaces.PhoneIcon
import io.github.efrul.ozersheli.surfaces.dictationPlaces
import io.github.efrul.ozersheli.surfaces.pinShortcut
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** An action or an automation of the user's that can have an icon on the phone's home screen, and the icon it has. */
@Immutable
sealed interface OwnIcon {
    val label: String
    val icon: ShortcutIcon

    data class OfAction(val action: Action, override val icon: ShortcutIcon) : OwnIcon {
        override val label: String get() = action.label
    }

    data class OfAutomation(val automation: SavedAutomation, override val icon: ShortcutIcon) : OwnIcon {
        override val label: String get() = AutomationNames.label(automation)
    }
}

/** What the user made, each with the icon it was given, or one that fits its name. */
fun AppGraph.ownIcons(): Flow<List<OwnIcon>> = combine(personalActions.actions, automations.automations) { own, all ->
    own.map { OwnIcon.OfAction(it, IconGuess.of(it)) } +
        all.map { OwnIcon.OfAutomation(it, IconGuess.of(AutomationNames.label(it)) ?: ShortcutIcon.AUTOMATION) }
}

/** The shortcut of [own] with the icon it has. */
fun OwnIcon.shortcut(context: Context): ShortcutInfoCompat = when (this) {
    is OwnIcon.OfAction -> ActionPlaces.shortcut(context, action)
    is OwnIcon.OfAutomation -> AutomationShortcuts.shortcut(context, automation, icon)
}

@Immutable
data class PhoneIconsUiState(
    val own: List<OwnIcon> = emptyList(),
    /** The lists and the notes that an icon can dictate into. */
    val places: List<DictationPlace> = emptyList(),
    /** Whether the launcher takes icons and widgets from apps; most do. */
    val canPin: Boolean = true,
    val canPinWidgets: Boolean = true,
    val loading: Boolean = true,
)

/** "ווידג'טים ואייקונים" in the settings: puts an icon or a widget of the app on the phone's home screen. */
class PhoneIconsViewModel(private val graph: AppGraph) : ViewModel() {
    private val context get() = graph.context

    val state: StateFlow<PhoneIconsUiState> = combine(graph.ownIcons(), graph.dictationPlaces()) { own, places ->
        PhoneIconsUiState(
            own = own,
            places = places,
            canPin = ShortcutManagerCompat.isRequestPinShortcutSupported(context),
            canPinWidgets = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true,
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PhoneIconsUiState())

    private val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The launcher would not ask whether to add it. */
    val failed: SharedFlow<Unit> = failures.asSharedFlow()

    fun pin(icon: PhoneIcon) = pin(icon.shortcut(context))

    fun pin(place: DictationPlace) = pin(DictationShortcuts.shortcut(context, place))

    /** Gives [own] the icon [icon] and puts it on the home screen. An action keeps it, wherever it is shown. */
    fun pin(own: OwnIcon, icon: ShortcutIcon) {
        viewModelScope.launch {
            val chosen = when (own) {
                is OwnIcon.OfAction -> OwnIcon.OfAction(own.action.copy(icon = icon.id), icon).also {
                    if (icon != own.icon) {
                        graph.personalActions.save(it.action, graph.personalActions.showWhenOf(it.action.id))
                    }
                }

                is OwnIcon.OfAutomation -> own.copy(icon = icon)
            }
            pin(chosen.shortcut(context))
        }
    }

    private fun pin(shortcut: ShortcutInfoCompat) {
        if (!context.pinShortcut(shortcut)) failures.tryEmit(Unit)
    }

    fun pin(widget: WidgetKind) {
        val asked = runCatching {
            AppWidgetManager.getInstance(context).requestPinAppWidget(widget.component(context), null, null)
        }
        if (asked.getOrDefault(false) != true) failures.tryEmit(Unit)
    }
}
