package io.github.efrul.ozersheli.widgets

import android.content.Context
import io.github.efrul.ozersheli.data.repo.ListsRepository

/**
 * What the widgets need from the app. The app's dependency graph implements it, and the `Application` implements
 * [WidgetDependenciesProvider], so this module never depends on `:android:app`.
 */
interface WidgetDependencies {
    val lists: ListsRepository
}

interface WidgetDependenciesProvider {
    val widgetDependencies: WidgetDependencies
}

internal fun Context.widgetDependencies(): WidgetDependencies =
    (applicationContext as WidgetDependenciesProvider).widgetDependencies
