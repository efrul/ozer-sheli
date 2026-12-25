package io.github.efrul.ozersheli.ui.about

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** CHANGELOG.md as "מה חדש" reads it (docs/design/screens.md §12). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ChangelogTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `a version has its changes by their kinds, without the marks of Markdown`() {
        val releases = Changelog.parse(
            """
            # יומן שינויים

            כל שינוי משמעותי מתועד כאן. הפורמט מבוסס על [Keep a Changelog](https://keepachangelog.com),
            והגרסאות לפי SemVer.

            ## [Unreleased]

            ### נוסף
            - **ארכיון בפתקים:** מה שלא צריך עכשיו
              יוצא מהרשימה.
            - "נווט ליבנה" מבין גם `יבנה`.

            ### למפתחים
            - `ozer bench` כותב קובץ.

            ## [0.5.0-beta.1] - 2026-12-21

            גרסת הבטא
            הראשונה.

            אפשר לבדוק אותה.

            ### תוקן
            - פתיחת ספר ב[פרדס](https://example.org) **לפי השם**.
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                Release(
                    version = null,
                    date = null,
                    groups = listOf(
                        ChangeGroup(
                            "נוסף",
                            listOf(
                                Change("ארכיון בפתקים", "מה שלא צריך עכשיו יוצא מהרשימה."),
                                Change(null, "\"נווט ליבנה\" מבין גם יבנה."),
                            ),
                        ),
                    ),
                ),
                Release(
                    version = "0.5.0-beta.1",
                    date = LocalDate.of(2026, 12, 21),
                    groups = listOf(ChangeGroup("תוקן", listOf(Change(null, "פתיחת ספר בפרדס לפי השם.")))),
                    intro = "גרסת הבטא הראשונה.\n\nאפשר לבדוק אותה.",
                ),
            ),
            releases,
        )
    }

    @Test
    fun `bold words are a name only when a sentence does not go on from them`() {
        fun change(text: String) = Changelog.parse("## [1.0.0]\n### נוסף\n- $text").single().changes.single()

        assertEquals(Change("שם", "מה שיש לומר."), change("**שם:** מה שיש לומר."))
        assertEquals(Change("שם", "מה שיש לומר."), change("**שם**: מה שיש לומר."))
        assertEquals(Change("שם", "מה שיש לומר."), change("**שם.** מה שיש לומר."))
        assertEquals(Change("רק שם", ""), change("**רק שם**"))
        assertEquals(Change(null, "כפתור חדש שעושה משהו."), change("**כפתור חדש** שעושה משהו."))
    }

    /** The app has the changelog of the repository, and all that is read of it can be read: nothing is left as Markdown. */
    @Test
    fun `the changelog of the app is that of the repository`() {
        val text = context.assets.open(Changelog.ASSET).bufferedReader().use { it.readText() }
        assertEquals(File("../../CHANGELOG.md").readText(), text)

        val releases = Changelog.parse(text)
        val headings = text.lines().filter { it.startsWith("## [") }
        assertEquals(headings.count { "Unreleased" !in it }, releases.count { it.version != null })
        for (release in releases) {
            assertEquals("${release.version}", release.version == null, release.date == null)
            assertTrue("${release.version}", release.groups.map { it.title }.all { it in KINDS })
            assertEquals("${release.version}", release.groups.size, release.groups.distinctBy { it.title }.size)
        }
        val changes = releases.flatMap { it.changes }
        assertTrue(changes.size > 400)
        for (said in changes.map { it.name.orEmpty() + it.text } + releases.mapNotNull { it.intro }) {
            assertFalse(said, "**" in said || "](" in said || '`' in said || "  " in said)
        }
        assertEquals("ids", changes.size, changes.distinctBy { it.id }.size)
        // What is not out yet comes first. Right after a version there is none, and the version does.
        val waiting = text.substringAfter("## [Unreleased]", "").substringBefore("\n## [").lines()
            .any { it.startsWith("- ") }
        assertEquals("not out yet", waiting, releases.first().version == null)
    }

    private companion object {
        val KINDS = setOf("נוסף", "שונה", "תוקן", "הוסר", "אבטחה")
    }
}
