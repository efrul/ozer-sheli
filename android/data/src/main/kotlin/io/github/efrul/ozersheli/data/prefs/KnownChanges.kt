package io.github.efrul.ozersheli.data.prefs

/**
 * What the user may know of the app's changelog ("מה חדש", docs/design/screens.md §12): the changes of the version that
 * was installed at [update], [now], and those of the one it replaced, [before], by their ids. What is in the first and
 * not in the second came with the update. [read]: its notice on the dashboard was opened or put away.
 */
data class KnownChanges(val update: Long, val before: Set<String>, val now: Set<String>, val read: Boolean)
