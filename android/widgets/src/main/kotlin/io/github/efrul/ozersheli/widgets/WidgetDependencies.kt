package io.github.efrul.ozersheli.widgets

import android.content.Context
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository

/**
 * What the widgets need from the app. The app's dependency graph implements it, and the `Application` implements
 * [WidgetDependenciesProvider], so this module never depends on `:android:app`.
 */
interface WidgetDependencies {
    val lists: ListsRepository

    /** The app's settings; widgets in the "app style" read the appearance from here. */
    val settings: SettingsRepository
}

interface WidgetDependenciesProvider {
    val widgetDependencies: WidgetDependencies
}

internal fun Context.widgetDependencies(): WidgetDependencies =
    (applicationContext as WidgetDependenciesProvider).widgetDependencies
