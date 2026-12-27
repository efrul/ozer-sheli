package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName

/**
 * A phone that has what the first examples of the packs name, as `nlu-data/he/known.yaml` is for `ozer test`: the
 * examples of a tool that takes only a name that there is are read only there.
 */
internal object NamesOfTheExamples {
    val shuls: Map<KnownKind, List<KnownName>> =
        mapOf(KnownKind.SHULS to listOf("אוהל משה", "המניין המרכזי").map { KnownName(it, it) })

    val known: Map<String, InstalledApps> = mapOf(
        Known.NOTES to InstalledApps(listOf("רעיונות", "קוד לבניין")),
        Known.ARTISTS to InstalledApps(listOf("שלמה ארצי", "נעמי שמר", "כוורת", "אריק איינשטיין")),
    )
}
