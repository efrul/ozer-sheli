package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.lexicon.KnownNames
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import java.io.File

/** The names that the packs' examples are written for, from `nlu-data/he/known.yaml`, as `ozer test` has them. */
internal object KnownInExamples {
    private val names: Map<String, List<String>> by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "nlu-data/he/known.yaml") }
            .first { it.isFile }.let { KnownNames.load(it.toPath()) }
    }

    /** For a request: the names by their kind, and [more] of each. */
    fun known(more: Map<String, List<String>> = emptyMap()): Map<String, InstalledApps> =
        (names.keys + more.keys).associateWith { InstalledApps(names[it].orEmpty() + more[it].orEmpty()) }

    /** For the lists of the packs that take the user's own things. */
    fun things(more: Map<KnownKind, List<String>> = emptyMap()): Map<KnownKind, List<KnownName>> =
        listOf(KnownKind.PLACES, KnownKind.SHULS).associateWith { kind ->
            (names[kind.key].orEmpty() + more[kind].orEmpty()).map { KnownName(it, it) }
        }
}
