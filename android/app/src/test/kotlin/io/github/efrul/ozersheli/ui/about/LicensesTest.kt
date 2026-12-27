package io.github.efrul.ozersheli.ui.about

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** What the app says about the components in it (docs/design/screens.md §12): all of them, each with its license. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LicensesTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val components = COMPONENTS.flatMap { it.second }

    /** A new dependency gets a row in the notices (AGENTS.md, rule 10). Here it gets its place in the app too. */
    @Test
    fun `the components are those of the notices`() {
        val inApp = File("../../THIRD_PARTY_NOTICES.md").readText()
            .substringAfter("## בתוך האפליקציה").substringBefore("\n## ")
        val rows = inApp.lines().filter { it.startsWith("| ") }.map { it.removePrefix("| ").substringBefore(" |") }
        assertEquals(rows.drop(1).sorted(), components.map { it.name }.sorted())
    }

    @Test
    fun `each has the full text of its own license`() {
        for (component in components) {
            val words = when (component.license) {
                "Apache License 2.0" -> listOf("Apache License", "END OF TERMS AND CONDITIONS")

                "GNU LGPL 2.1" -> listOf("GNU LESSER GENERAL PUBLIC LICENSE", "END OF TERMS AND CONDITIONS")

                "MIT" -> listOf(component.by.replace("©", "(c)"), "Permission is hereby granted")

                "BSD 2-Clause", "BSD 3-Clause" -> listOf(
                    component.by,
                    "Redistribution and use in source and binary forms",
                )

                "BSD Zero Clause" -> listOf(component.by, "with or without fee is hereby granted")

                "SIL Open Font License 1.1" -> listOf(component.by, "SIL OPEN FONT LICENSE", "TERMINATION")

                "CC BY 4.0" -> listOf(component.name, "creativecommons.org/licenses/by/4.0", "changed")

                else -> error("${component.name}: what does the text of ${component.license} have?")
            }
            val text = licenseText(context, component)
            words.forEach { assertTrue("${component.name}: $it", it in text) }
        }
    }

    @Test
    fun `lines are broken by the screen, and not by the file`() {
        val text = """
            -----------------------------------------------------------
            SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
            -----------------------------------------------------------

            PREAMBLE
            The goals of the Open Font License (OFL) are to stimulate worldwide
            development of collaborative font projects.


            a) The second.
        """.trimIndent()
        assertEquals(
            listOf(
                "SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007",
                "PREAMBLE\nThe goals of the Open Font License (OFL) are to stimulate worldwide development of " +
                    "collaborative font projects.",
                "a) The second.",
            ),
            paragraphs(text),
        )
    }
}
