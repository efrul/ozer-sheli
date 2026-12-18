package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class ActionLabelsTest {
    private val labels: ActionLabels by lazy {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "nlu-data/he") }
            .first { it.isDirectory }
        ActionLabels(LexiconYaml.loadDir(dir.toPath()))
    }

    @Test
    fun `a learned request gets a neutral name`() {
        // The design review (D3): the tile said "תתקשר לאמא" and "טיימר לעשר דקות", as they were said.
        assertEquals("להתקשר לאמא", labels.of("תתקשר לאמא"))
        assertEquals("להתקשר לאמא", labels.of("תתקשרי לאמא בבקשה"))
        assertEquals("טיימר ל-10 דקות", labels.of("טיימר לעשר דקות"))
        assertEquals("לנווט הביתה", labels.of("נווט הביתה"))
        assertEquals("להדליק את הפנס", labels.of("אממ תדליק את הפנס!"))
        assertEquals("טיימר ל-15 דקות", labels.of("טיימר לחמש עשרה דקות"))
        // Already neutral, or nothing to change: the request stays.
        assertEquals("להתקשר לאמא", labels.of("להתקשר לאמא"))
        assertEquals("זמני שבת", labels.of("זמני שבת?"))
        assertEquals("פעם אחת", labels.of("פעם אחת"))
        assertEquals("טיימר 10 דקות", labels.of("טיימר 10 דקות"))
    }
}
