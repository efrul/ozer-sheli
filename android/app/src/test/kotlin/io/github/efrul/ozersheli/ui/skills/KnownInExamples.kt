package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.lexicon.AppAliases
import io.github.efrul.ozersheli.nlu.lexicon.KnownNames
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import java.io.File
import java.nio.file.Path

/** The names that the packs' examples are written for, from `nlu-data/he/known.yaml`, as `ozer test` has them. */
internal object KnownInExamples {
    private val names: Map<String, List<String>> by lazy { KnownNames.load(data("known.yaml")) }

    /** Every app of `apps.yaml`, as if the phone had them all: "תפעילו וייז" is of an app that is installed. */
    val apps: InstalledApps by lazy { InstalledApps(AppAliases.load(data("apps.yaml")).flatMap { it.names }) }

    private fun data(name: String): Path =
        generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "nlu-data/he/$name") }
            .first { it.isFile }.toPath()

    /** For a request: the names by their kind, and [more] of each. */
    fun known(more: Map<String, List<String>> = emptyMap()): Map<String, InstalledApps> =
        (names.keys + more.keys).associateWith { InstalledApps(names[it].orEmpty() + more[it].orEmpty()) }

    /** For the lists of the packs that take the user's own things. */
    fun things(more: Map<KnownKind, List<String>> = emptyMap()): Map<KnownKind, List<KnownName>> =
        listOf(KnownKind.PLACES, KnownKind.SHULS).associateWith { kind ->
            (names[kind.key].orEmpty() + more[kind].orEmpty()).map { KnownName(it, it) }
        }
}
