package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PackValidator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class EngineChecksTest {
    @TempDir
    lateinit var dir: Path

    private val builtins = mapOf(
        "notes.create" to BuiltinSpec("notes.create"),
        "contacts.find" to BuiltinSpec("contacts.find"),
    )

    private fun issues(tools: String): List<Pair<String, String>> {
        val yaml = "format: ozer-pack/1\nid: test.checks\nversion: 1.0.0\nengine: \">=0.1.0\"\n" +
            "name: { he: \"בדיקה\" }\ntools:\n" + tools.trimIndent().prependIndent("  ")
        val loaded = PackLoader.loadFile(Files.writeString(dir.resolve("pack.yaml"), yaml))
        // core:builtins adds `hebdate`; without it the filter is unknown.
        val filters = TemplateFilters.STANDARD.withHebrewDates { date, _ -> "$date" }
        val validator =
            PackValidator(builtins = builtins, lexiconAvailable = false, checks = listOf(EngineChecks(filters)))
        return validator.validate(listOf(loaded)).issues
            .filter { it.rule == "template" || it.rule == "expression" }
            .map { it.rule to it.path!! }
    }

    @Test
    fun `good templates and conditions pass, including an if-else over params`() {
        val found = issues(
            """
            - id: route.go
              name: { he: "מסלול" }
              params:
                destination: { type: place, required: true }
                when: { type: datetime }
              run:
                steps:
                  - call: contacts.find
                    args: { query: "{destination.query}" }
                    as: c
                  - call: notes.create
                    args: { text: "{c.name|default:-} {destination.lat} {when|hm} {now.date|hebdate}" }
                    if: "destination.saved && c.found"
                  - call: notes.create
                    args: { text: "{destination|url}" }
                    if: "!destination.saved || not(c.found)"
              say: { he: "{destination} {c.phone} {result.text}", he.fail: "{destination}" }
              followups:
                - label: { he: "להתקשר ל-{c.name}" }
                  request: { he: "תתקשר ל{c.name} {when|day}" }
                  if: "c.found && when.hour < 17"
            """,
        )
        assertEquals(emptyList<Pair<String, String>>(), found)
    }

    @Test
    fun `follow-ups are checked like say`() {
        val found = issues(
            """
            - id: notes.create
              name: { he: "פתק" }
              params:
                text: { type: text, required: true }
              run: { builtin: notes.create }
              say: { he: "רשמתי: {text}" }
              followups:
                - label: { he: "עוד פתק על {topic}" }
                - label: { he: "לשתף" }
                  request: { he: "לשתף את {text|shout}" }
                  if: "result.ok &&"
            """,
        )
        val followUps = "$.tools[0].followups"
        assertEquals(
            listOf(
                "template" to "$followUps[0].label.he",
                "template" to "$followUps[1].request.he",
                "expression" to "$followUps[1].if",
            ),
            found,
        )
    }

    @Test
    fun `rows are checked like say, with the item of their list`() {
        val found = issues(
            """
            - id: calls.with
              name: { he: "שיחות" }
              params:
                contact: { type: contact, required: true }
              run: { builtin: calllog.find }
              say: { he: "{result.text}" }
              rows:
                each: items
                title: { he: "{item.name} {contact}" }
                detail: { he: "{row.detail}" }
                request: { he: "להתקשר {item.callTo|shout}" }
            """,
        )
        val rows = "$.tools[0].rows"
        assertEquals(
            listOf("template" to "$rows.each", "template" to "$rows.detail.he", "template" to "$rows.request.he"),
            found,
        )
    }

    @Test
    fun `bad templates, unknown names and broken conditions are reported where they are`() {
        val found = issues(
            """
            - id: route.go
              name: { he: "מסלול" }
              params:
                destination: { type: place, required: true }
              run:
                steps:
                  - call: notes.create
                    args: { text: "{later.name}" }
                    if: "later.found"
                  - call: contacts.find
                    args: { query: "{destination|shout}" }
                    as: later
                  - call: notes.create
                    args: { text: "{destination" }
                    if: "destination.saved &&"
              say: { he: "{nobody}" }
            """,
        )
        val steps = "$.tools[0].run.steps"
        assertEquals(
            listOf(
                "expression" to "$steps[0].if",
                "template" to "$steps[0].args.text",
                "template" to "$steps[1].args.query",
                "expression" to "$steps[2].if",
                "template" to "$steps[2].args.text",
                "template" to "$.tools[0].say.he",
            ),
            found,
        )
    }
}
