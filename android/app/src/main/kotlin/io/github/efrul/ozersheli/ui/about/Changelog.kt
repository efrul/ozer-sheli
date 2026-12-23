package io.github.efrul.ozersheli.ui.about

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** Something that changed in a version: a few words that [name] it, when it has them, and what there is to say of it. */
@Immutable
data class Change(val name: String?, val text: String) {
    /** The same change is the same number in every build: what was read already is kept by it ([WhatsNew]). */
    val id: String get() = (name.orEmpty() + "\n" + text).hashCode().toString(Character.MAX_RADIX)
}

/** The changes of one kind: "נוסף", "שונה", "תוקן". */
@Immutable
data class ChangeGroup(val title: String, val changes: List<Change>)

/**
 * A version and what changed in it, with a few words on all of it when it has them. Without a [version] it is one that
 * is not out yet, which a trial build has.
 */
@Immutable
data class Release(
    val version: String?,
    val date: LocalDate?,
    val groups: List<ChangeGroup>,
    val intro: String? = null,
) {
    val changes: List<Change> get() = groups.flatMap { it.changes }
}

/**
 * What CHANGELOG.md says of each version, the last one first. The app has the file itself (`assets/changelog.md`), so
 * what a reader of the repository sees and what "מה חדש" shows are one (docs/dev/documentation.md).
 */
object Changelog {
    const val ASSET = "changelog.md"

    /** A group for those who work on the app; it is not shown in it. */
    private const val FOR_DEVELOPERS = "למפתחים"

    fun parse(markdown: String): List<Release> {
        val releases = mutableListOf<Release>()
        var group: String? = null
        val entry = StringBuilder()

        /** The change or the paragraph that was read up to here gets its place. */
        fun endEntry() {
            val text = entry.toString().trim()
            entry.clear()
            val release = releases.lastOrNull() ?: return
            val title = group
            if (text.isEmpty() || title == FOR_DEVELOPERS) return
            if (title == null) {
                releases[releases.lastIndex] = release.copy(
                    intro = listOfNotNull(release.intro, plain(text)).joinToString("\n\n"),
                )
                return
            }
            val change = change(text)
            val last = release.groups.lastOrNull()
            val groups = if (last?.title == title) {
                release.groups.dropLast(1) + last.copy(changes = last.changes + change)
            } else {
                release.groups + ChangeGroup(title, listOf(change))
            }
            releases[releases.lastIndex] = release.copy(groups = groups)
        }

        for (line in markdown.lineSequence()) {
            val release = RELEASE.matchEntire(line.trim())
            when {
                release != null -> {
                    endEntry()
                    group = null
                    val (name, date) = release.destructured
                    releases += Release(
                        version = name.takeIf { it != UNRELEASED },
                        date = date.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                        groups = emptyList(),
                    )
                }

                line.startsWith("### ") -> {
                    endEntry()
                    group = line.removePrefix("### ").trim()
                }

                line.startsWith("- ") -> {
                    endEntry()
                    entry.append(line.removePrefix("- "))
                }

                line.isBlank() -> endEntry()

                else -> entry.append(' ').append(line.trim())
            }
        }
        endEntry()
        return releases.filter { it.groups.isNotEmpty() || it.intro != null }
    }

    /** "**שם:** מה שיש לומר עליו", or only what there is to say. */
    private fun change(text: String): Change {
        val named = NAMED.matchEntire(text) ?: return Change(null, plain(text))
        val (name, rest) = named.destructured
        val said = plain(rest)
        // "**נוסף דבר** שעושה משהו": the bold words are the beginning of a sentence, and not its name.
        val isName = name.last() in ":.," || said.isEmpty() || said.first() in ":."
        if (!isName) return Change(null, plain(text))
        return Change(plain(name).trimEnd(':', '.', ',', ' '), said.trimStart(':', '.', ' '))
    }

    /** The words without the marks of Markdown. */
    private fun plain(text: String): String = text
        .replace(LINK, "$1")
        .replace("**", "")
        .replace("`", "")
        .replace(SPACES, " ")
        .trim()

    private const val UNRELEASED = "Unreleased"
    private val RELEASE = Regex("""## \[([^]]+)](?:\([^)]*\))?(?:\s*-\s*(\S+))?""")
    private val NAMED = Regex("""\*\*(.+?)\*\*(.*)""")
    private val LINK = Regex("""\[([^]]+)]\([^)]*\)""")
    private val SPACES = Regex("""\s+""")
}
