package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.lexicon.KnownNames
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import java.io.File

/** The names that the packs' examples say, as `ozer test` knows them: `nlu-data/he/known.yaml`. */
internal object NamesOfExamples {
    private val names by lazy { KnownNames.parse(File("../../nlu-data/he/known.yaml").readText()) }

    /** What the phone knows by kind, with one more name of some kinds. */
    fun known(also: Map<String, String> = emptyMap()): Map<String, InstalledApps> =
        (names.keys + also.keys).associateWith { InstalledApps(names[it].orEmpty() + listOfNotNull(also[it])) }

    /** The same for the lists of the packs. */
    fun lists(): Map<KnownKind, List<KnownName>> =
        KnownKind.entries.associateWith { kind -> names[kind.key].orEmpty().map { KnownName(it, it) } }
}
