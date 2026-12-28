package io.github.efrul.ozersheli.skills

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension

/**
 * One fixture per rule: `src/test/resources/validator/<rule>.yaml` (single manifests) and
 * `validator-dirs/<pack>/` (rules about pack directories). Each fixture lists the issues it must produce in
 * `# expect: <severity>:<rule>` lines; any other error fails the test.
 */
class PackValidatorTest {
    private val validator = TestEnv.validator()

    private fun expectations(text: String): Set<Pair<Severity, String>> = text
        .lines()
        .filter { it.startsWith("# expect:") }
        .map { it.removePrefix("# expect:").trim() }
        .filter { it != "none" }
        .map { entry ->
            val (severity, rule) = entry.split(':', limit = 2)
            Severity.valueOf(severity.uppercase()) to rule
        }.toSet()

    private fun check(name: String, loaded: LoadedPack, expected: Set<Pair<Severity, String>>) {
        val report = validator.validate(loaded)
        val found = report.issues.map { it.severity to it.rule }.toSet()
        val describe = report.issues.joinToString("\n") { it.format() }
        for (e in expected) assertTrue(e in found, "$name: expected ${e.first} ${e.second}, got:\n$describe")
        val unexpected = report.errors.filter { (it.severity to it.rule) !in expected }
        assertTrue(unexpected.isEmpty(), "$name: unexpected errors:\n${unexpected.joinToString("\n") { it.format() }}")
    }

    @TestFactory
    fun `manifest rules`(): List<DynamicTest> {
        val dir = TestEnv.resource("validator")
        val files = Files.list(dir).use { s -> s.filter { it.extension == "yaml" }.sorted().toList() }
        assertTrue(files.size >= 40, "fixtures: ${files.size}")
        return files.map { file ->
            DynamicTest.dynamicTest(file.nameWithoutExtension) {
                val text = Files.readString(file)
                check(file.name, PackLoader.load(file), expectations(text))
            }
        }
    }

    @TestFactory
    fun `directory rules`(): List<DynamicTest> {
        val dir = TestEnv.resource("validator-dirs")
        val dirs = Files.list(dir).use { s -> s.filter { it.isDirectory() }.sorted().toList() }
        return dirs.map { packDir: Path ->
            DynamicTest.dynamicTest(packDir.name) {
                check(
                    packDir.name,
                    PackLoader.load(packDir),
                    expectations(Files.readString(packDir.resolve("expect.txt"))),
                )
            }
        }
    }

    @Test
    fun `the fixture pack is valid`() {
        val report = validator.validate(TestEnv.notesPack())
        assertEquals(emptyList<ValidationIssue>(), report.errors)
        // Only the recommendation for test.notes.count (3 examples).
        assertEquals(listOf("examples-recommended"), report.warnings.map { it.rule })
    }

    @Test
    fun `issues carry file, line, pack and tool`() {
        val file = TestEnv.resource("validator/sentence-slot.yaml")
        val issue = validator.validate(PackLoader.load(file)).errors.single()
        assertEquals("sentence-slot", issue.rule)
        assertEquals("test.v", issue.packId)
        assertEquals("test.v.say", issue.toolId)
        assertEquals("$.tools[0].sentences.he[1]", issue.path)
        assertEquals(file.toString(), issue.file)
        assertEquals(13, issue.line)
        assertTrue(
            issue.format().startsWith("$file:13: error [sentence-slot] $.tools[0].sentences.he[1] (tool test.v.say): "),
            issue.format(),
        )
    }

    @Test
    fun `strict turns warnings into errors`() {
        val loaded = PackLoader.load(TestEnv.resource("validator/valid.yaml"))
        assertTrue(validator.validate(loaded).isValid)
        val strict = validator.validate(loaded, strict = true)
        assertFalse(strict.isValid)
        assertEquals(setOf("examples-recommended", "negatives-recommended"), strict.errors.map { it.rule }.toSet())
    }

    @Test
    fun `tool ids are unique across packs unless overridden`() {
        val a = TestEnv.parse(packWithTool("test.a", "test.shared.say"))
        val b = TestEnv.parse(packWithTool("test.b", "test.shared.say"))
        val report = validator.validate(listOf(a, b))
        assertEquals(
            2,
            report.errors.count {
                it.rule == "duplicate-tool"
            },
            report.issues.joinToString("\n") { it.format() },
        )

        val overriding = TestEnv.parse(packWithTool("test.b", "test.shared.say", overrides = "test.shared.say"))
        val ok = validator.validate(listOf(a, overriding))
        assertTrue(ok.errors.none { it.rule == "duplicate-tool" }, ok.issues.joinToString("\n") { it.format() })
        assertTrue(ok.warnings.none { it.rule == "override-unused" })
    }

    @Test
    fun `context packs resolve steps and fallbacks without being reported`() {
        val target =
            TestEnv.parse(
                packWithTool(
                    "test.a",
                    "test.a.call",
                    run = "{ steps: [ { call: test.b.lookup, as: c }, { call: test.echo } ] }",
                ) +
                    "    fallback: [test.b.lookup]\n",
            )
        val context = TestEnv.parse(packWithTool("test.b", "test.b.lookup", category = "nowhere"))
        val report = validator.validate(listOf(target), context = listOf(context))
        assertEquals(emptyList<ValidationIssue>(), report.errors, report.issues.joinToString("\n") { it.format() })
        assertTrue(validator.validate(listOf(target)).errors.any { it.rule == "steps" })
    }

    @Test
    fun `lexicon names are not checked when the global lexicon is missing`() {
        val lenient = PackValidator(TestEnv.builtins, TestEnv.categories, LexiconNames.EMPTY, lexiconAvailable = false)
        for (name in listOf("sentence-ref", "enum-list")) {
            val report = lenient.validate(PackLoader.load(TestEnv.resource("validator/$name.yaml")))
            assertEquals(emptyList<ValidationIssue>(), report.errors, report.issues.joinToString("\n") { it.format() })
            assertTrue(report.warnings.none { it.rule == name })
        }
    }

    @Test
    fun `core ids are reserved for the project's packs`() {
        val core = TestEnv.parse(packWithTool("core.fake", "core.fake.say"))
        val issue = TestEnv.validator().validate(core).errors.single()
        assertEquals("pack-id", issue.rule)
        assertEquals("$.id", issue.path)
        val project =
            PackValidator(TestEnv.builtins, TestEnv.categories, TestEnv.globalLexicon, allowReservedIds = true)
        assertEquals(emptyList<ValidationIssue>(), project.validate(core).errors)
    }

    @Test
    fun `the engine range starts where the pack's builtins exist`() {
        fun issues(engine: String, run: String, extra: String = "") = validator
            .validate(TestEnv.parse(packWithTool("test.a", "test.a.go", run = run, engine = engine) + extra))
            .errors.filter { it.rule == "engine-builtin" }

        // test.quiet came in app 0.2 (TestEnv): a range that admits app 0.1 offers the pack to apps without it.
        val quiet = "{ builtin: test.quiet }"
        val issue = issues(">=0.1.0", quiet).single()
        assertEquals("$.engine", issue.path)
        assertTrue("'test.quiet' (0.2)" in issue.message && "\">=0.2.0\"" in issue.message, issue.message)
        assertEquals(1, issues(">=0.1.0", "{ steps: [ { call: test.echo }, { call: test.quiet } ] }").size)
        assertEquals(1, issues("*", quiet).size)
        assertEquals(1, issues(">0.1.9", quiet).size, "0.1.10 is still an app without it")
        assertTrue(issues(">=0.2.0", quiet).isEmpty())
        assertTrue(issues(">=0.2.0-beta.1", quiet).isEmpty(), "0.2.0-beta.1 is app 0.2.0")
        assertTrue(issues(">=0.1.0", "{ builtin: test.echo }").isEmpty(), "test.echo is a 0.1 builtin")
        // An older app leaves out a tool whose requires.builtins it lacks (pack-format.md §5.6).
        assertTrue(issues(">=0.1.0", quiet, "    requires: { builtins: [test.quiet] }\n").isEmpty())
    }

    @Test
    fun `app query asks an app the tool requires`() {
        fun issues(run: String, requires: String = "") = validator
            .validate(TestEnv.parse(packWithTool("test.a", "test.a.ask", run = run) + requires))
            .errors.filter { it.rule == "app-query" }

        val ask = "{ builtin: app.query, args: { app: com.example.data, type: info } }"
        assertTrue(issues(ask, "    requires: { apps: [com.example.data] }\n").isEmpty())
        assertTrue(issues(ask, "    requires: { anyApp: [com.example.other, com.example.data] }\n").isEmpty())
        val missing = issues(ask).single()
        assertEquals("$.tools[0].run.args.app", missing.path)
        assertTrue("'com.example.data'" in missing.message, missing.message)
        assertEquals(1, issues(ask, "    requires: { apps: [com.example.other] }\n").size)
        // The app is written out: a template would let the request choose which app is read from.
        val chosen = "{ builtin: app.query, args: { app: \"{which}\", type: info } }"
        assertEquals(1, issues(chosen, "    requires: { apps: [com.example.data] }\n").size)
        assertEquals(1, issues("{ builtin: app.query, args: { type: info } }").size)
        // A step that asks is held to the same rule.
        val step = "{ steps: [ { call: app.query, args: { app: com.example.data, type: info } } ] }"
        assertEquals("$.tools[0].run.steps[0].args.app", issues(step).single().path)
        assertTrue(issues(step, "    requires: { apps: [com.example.data] }\n").isEmpty())
    }

    @Test
    fun `content query reads a provider written out, and not the user's messages`() {
        fun issues(run: String) = validator
            .validate(TestEnv.parse(packWithTool("test.a", "test.a.read", run = run)))
            .errors.filter { it.rule == "content-query" }
        fun read(args: String) = issues("{ builtin: content.query, args: $args }")

        assertTrue(read("{ uri: \"content://com.example.steps/step\", where: { date: x }, limit: 1 }").isEmpty())
        assertTrue(read("{ uri: \"content://com.example.steps/step/{day}\" }").isEmpty(), "the path may hold a value")
        assertEquals("$.tools[0].run.args.uri", read("{ uri: \"content://{which}/step\" }").single().path)
        assertEquals(1, read("{ uri: \"https://example.com\" }").size)
        assertEquals(1, read("{ projection: [a] }").size)
        assertTrue("'sms'" in read("{ uri: \"content://sms/inbox\" }").single().message)
        assertEquals(1, read("{ uri: \"content://io.github.efrul.ozersheli.files/x\" }").size)
        val typo = read("{ uri: \"content://com.example.steps/step\", columns: [a] }").single()
        assertEquals("$.tools[0].run.args.columns", typo.path)
        val step = "{ steps: [ { call: content.query, args: { uri: \"content://call_log/calls\" } } ] }"
        assertEquals("$.tools[0].run.steps[0].args.uri", issues(step).single().path)
    }

    @Test
    fun `a component is written out, in the intent's package, and needs engine 0_3`() {
        fun errors(intent: String, engine: String = ">=0.3.0") = validator
            .validate(
                TestEnv.parse(packWithTool("test.a", "test.a.open", run = "{ intent: $intent }", engine = engine)),
            )
            .errors.map { it.rule to it.path }

        val ok = "{ action: com.example.minyan.action.NEXT, component: com.example.minyan/.MainActivity }"
        assertEquals(emptyList<Pair<String, String>>(), errors(ok))
        val full = "{ action: a.b.C, package: org.example.app, component: org.example.app/org.example.ui.Search }"
        assertEquals(emptyList<Pair<String, String>>(), errors(full))
        val path = "$.tools[0].run.intent.component"
        assertEquals(listOf("intent" to path), errors("{ action: a.b.C, component: \"{which}/.Main\" }"))
        assertEquals(listOf("intent" to path), errors("{ action: a.b.C, component: com.example.minyan }"))
        val elsewhere = "{ action: a.b.C, package: com.example.other, component: com.example.minyan/.Main }"
        assertEquals(listOf("intent" to path), errors(elsewhere))
        // Engine 0.2 does not know the field, and would refuse the pack.
        assertEquals(listOf("engine-feature" to "$.engine"), errors(ok, engine = ">=0.2.0"))
    }

    @Test
    fun `a summary is one line, and needs engine 0_5`() {
        fun issues(summary: String, engine: String = ">=0.5.0") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.summary
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    summary: { he: "$summary" }
                    category: tools
                    tools:
                      - id: test.summary.run
                        name: { he: "כלי" }
                        run: { builtin: test.echo }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule == "summary" || it.rule == "engine-feature" }.map { it.severity to it.path }

        val line = "לשאול מתי השקיעה, כמה ימים עד חג, ומה הדף היומי"
        assertEquals(emptyList<Pair<Severity, String>>(), issues(line))
        assertEquals(emptyList<Pair<Severity, String>>(), issues("א".repeat(PackValidator.MAX_SUMMARY)))
        assertEquals(
            listOf(Severity.WARNING to "$.summary.he"),
            issues("א".repeat(PackValidator.MAX_SUMMARY + 1)),
        )
        // Engine 0.4 does not know the field, and would refuse the pack.
        assertEquals(listOf(Severity.ERROR to "$.engine"), issues(line, engine = ">=0.4.0"))
    }

    @Test
    fun `prefer calendar needs engine 0_5 and a date param`() {
        fun issues(engine: String, type: String = "date") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.dates
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.dates.until
                        name: { he: "כלי" }
                        params:
                          date: { type: $type, required: true, prefer: calendar }
                        run: { builtin: test.echo }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule == "engine-feature" || it.rule == "param" }.map { it.rule }

        assertEquals(emptyList<String>(), issues(">=0.5.0"))
        // Engine 0.4 does not know the value, and would refuse the pack.
        assertEquals(listOf("engine-feature"), issues(">=0.4.0"))
        // On a time param it does nothing.
        assertEquals(listOf("param"), issues(">=0.5.0", type = "time"))
    }

    @Test
    fun `known names need engine 0_5 and a text param`() {
        fun issues(engine: String, type: String = "text", known: String = "known: automations") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.known
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.known.run
                        name: { he: "כלי" }
                        params:
                          name: { type: $type, required: true, $known }
                        run: { builtin: test.echo }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule == "engine-feature" || it.rule == "param" }.map { it.rule }

        assertEquals(emptyList<String>(), issues(">=0.5.0"))
        // Engine 0.4 does not know the field, and would refuse the pack.
        assertEquals(listOf("engine-feature"), issues(">=0.4.0"))
        // On a number param it does nothing.
        assertEquals(listOf("param"), issues(">=0.5.0", type = "number"))
        // 0.5.0-beta.2 has only the automations: it refuses the other names, and the field that says "only these".
        for (later in listOf("known: contacts", "known: automations, known_only: true")) {
            assertEquals(listOf("engine-feature"), issues(">=0.5.0", known = later), later)
            assertEquals(emptyList<String>(), issues(">=0.6.0", known = later), later)
        }
    }

    @Test
    fun `an item of a list may stand for the names the device knows`() {
        fun issues(item: String, engine: String = ">=0.5.0"): List<String> {
            val loaded = TestEnv.parse(
                """
                format: ozer-pack/1
                id: test.places
                version: 1.0.0
                engine: "$engine"
                name: { he: "א" }
                category: tools
                lists:
                  place:
                    - { id: home, he: [הביתה] }
                    - $item
                tools:
                  - id: test.places.go
                    name: { he: "כלי" }
                    params:
                      place: { type: enum, list: place, required: true }
                    run: { builtin: test.echo }
                    examples:
                      - { text: "לסבתא", params: { place: סבתא } }
                """.trimIndent(),
            )
            return (loaded.issues + (loaded.pack?.let { validator.validate(loaded).issues }.orEmpty()))
                .filter { it.rule in setOf("engine-feature", "list", "schema") || "is not in list" in it.message }
                .map { it.rule }.distinct()
        }

        assertEquals(emptyList<String>(), issues("""{ known: places, he: ["ל{name}", "אל {name}"] }"""))
        // Engine 0.4 does not know the field, and would refuse the pack.
        val old = issues("""{ known: places, he: ["ל{name}"] }""", engine = ">=0.4.0")
        assertEquals(listOf("engine-feature"), old)
        // 0.5.0-beta.2 has the places alone.
        val shuls = """{ known: shuls, he: ["ב{name}"] }"""
        assertEquals(listOf("engine-feature"), issues(shuls))
        assertEquals(emptyList<String>(), issues(shuls, engine = ">=0.6.0"))
        // Where the name is said is written once in every form, and the names bring their own ids.
        assertEquals(listOf("list"), issues("""{ known: places, he: ["ל{name}", סבתא] }"""))
        assertEquals(listOf("list"), issues("""{ id: other, known: places, he: ["ל{name}"] }"""))
        assertEquals(listOf("list"), issues("{ he: [סבתא] }"))
        // Automations are names of a text param, not of a list.
        assertEquals(listOf("schema"), issues("""{ known: automations, he: ["{name}"] }"""))
    }

    @Test
    fun `a value as it was said needs engine 0_5 and a datetime or a text param`() {
        fun issues(engine: String, type: String = "datetime") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.said
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.said.run
                        name: { he: "כלי" }
                        params:
                          when: { type: $type, required: true, as_said: true }
                        run: { builtin: test.echo }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule == "engine-feature" || it.rule == "param" }.map { it.rule }

        assertEquals(emptyList<String>(), issues(">=0.5.0"))
        assertEquals(emptyList<String>(), issues(">=0.5.0", type = "text"))
        assertEquals(listOf("engine-feature"), issues(">=0.4.0"))
        assertEquals(listOf("param"), issues(">=0.5.0", type = "date"))
        // Of an hour and of weekdays it came later.
        for (type in listOf("time", "weekdays")) {
            assertEquals(listOf("engine-feature"), issues(">=0.5.0", type), type)
            assertEquals(emptyList<String>(), issues(">=0.6.0", type), type)
        }
    }

    @Test
    fun `known_only needs the names it is one of`() {
        fun issues(param: String, type: String = "text") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.names
                    version: 1.0.0
                    engine: ">=0.5.0"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.names.run
                        name: { he: "כלי" }
                        params:
                          name: { type: $type, required: true, $param }
                        run: { builtin: test.echo }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule == "param" }.map { it.rule }

        assertEquals(emptyList<String>(), issues("known: artists, known_only: true"))
        assertEquals(listOf("param"), issues("known_only: true"))
        assertEquals(emptyList<String>(), issues("known_only: true", type = "app"), "the installed apps")
    }

    @Test
    fun `a text that starts with given words needs engine 0_5, a rule and a text param`() {
        fun issues(engine: String, type: String = "text", rule: String = "noun") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.head
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    lexicon: { he: { rules: { noun: "(פגישה|ישיבה)" } } }
                    tools:
                      - id: test.head.run
                        name: { he: "כלי" }
                        params:
                          title: { type: $type, required: true }
                        run: { builtin: test.echo }
                        sentences: { he: ["{title:$rule}"] }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.severity == Severity.ERROR && it.rule != "examples-min" }.map { it.rule }

        // Its word is one of the sentence's: "{title:noun}" alone does not catch anything, as "{title}" would.
        assertEquals(emptyList<String>(), issues(">=0.5.0"))
        assertEquals(listOf("engine-feature"), issues(">=0.4.0"))
        assertEquals(listOf("sentence-slot"), issues(">=0.5.0", type = "contact"))
        // A place that starts with given words came later.
        assertEquals(listOf("engine-feature"), issues(">=0.5.0", type = "place"))
        assertEquals(emptyList<String>(), issues(">=0.6.0", type = "place"))
        assertEquals(1, issues(">=0.5.0", rule = "nope").size)
    }

    @Test
    fun `a number of digits and a slot of names alone need engine 0_6 and the right type`() {
        fun issues(sentence: String, param: String, engine: String = ">=0.6.0") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.digits
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.digits.run
                        name: { he: "כלי" }
                        params:
                          it: { type: $param, required: true }
                        run: { builtin: test.echo }
                        sentences: { he: ["$sentence"] }
                    """.trimIndent(),
                ),
            )
            .issues.filter { it.rule != "examples-min" && it.rule != "negatives-recommended" }.map { it.rule }

        assertEquals(emptyList<String>(), issues("{it:4-6!}", "integer"))
        assertEquals(listOf("engine-feature"), issues("{it:4-6}", "integer", engine = ">=0.4.0"))
        assertEquals(listOf("sentence-slot"), issues("תחנה {it:4}", "text"))
        assertEquals(1, issues("{it:6-4}", "integer").size)
        assertEquals(emptyList<String>(), issues("{it}", "contact, known: contacts"))
        assertEquals(emptyList<String>(), issues("{it}", "text, known: notes"))
        assertEquals(listOf("sentence-free-text"), issues("{it}", "text"))
        assertEquals(listOf("param"), issues("אל {it}", "integer, known: stops"))
    }

    @Test
    fun `phrasings need engine 0_6 and a tool with sentences, and there are at most 200`() {
        fun issues(engine: String, phrasings: Int = 1, sentences: String = """sentences: { he: ["תגיד שלום"] }""") =
            validator
                .validate(
                    TestEnv.parse(
                        """
                        format: ozer-pack/1
                        id: test.phrasings
                        version: 1.0.0
                        engine: "$engine"
                        name: { he: "א" }
                        category: tools
                        tools:
                          - id: test.phrasings.say
                            name: { he: "כלי" }
                            run: { builtin: test.echo }
                            $sentences
                            phrasings: [${List(phrasings) { "\"בא לי שלום $it\"" }.joinToString()}]
                        """.trimIndent(),
                    ),
                )
                .issues.filter { it.rule == "engine-feature" || it.rule == "phrasings" }.map { it.severity to it.rule }

        assertEquals(emptyList<Any>(), issues(">=0.6.0"))
        assertEquals(emptyList<Any>(), issues(">=0.6.0", phrasings = 200))
        assertEquals(listOf(Severity.ERROR to "phrasings"), issues(">=0.6.0", phrasings = 201))
        // Engine 0.5 does not know the field, and would refuse the pack.
        assertEquals(listOf(Severity.ERROR to "engine-feature"), issues(">=0.5.0"))
        // Nobody asks for a tool that has no sentences.
        assertEquals(listOf(Severity.WARNING to "phrasings"), issues(">=0.6.0", sentences = "tags: [say]"))
    }

    @Test
    fun `a template that is only an app slot needs engine 0_4`() {
        fun errors(engine: String, template: String = "{app}", type: String = "app") = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.apps
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.apps.open
                        name: { he: "כלי" }
                        params:
                          app: { type: $type, required: true }
                        run: { builtin: test.echo }
                        sentences:
                          he: ["~open {app}", "$template"]
                    """.trimIndent(),
                ),
            )
            .errors.filter { it.rule == "engine-feature" }.map { it.path }

        assertEquals(emptyList<String>(), errors(">=0.4.0"))
        // Engine 0.3 reads it as text, which takes any short request.
        assertEquals(listOf("$.engine"), errors(">=0.3.0"))
        assertEquals(listOf("$.engine"), errors(">=0.3.0", template = " {app} "))
        // A lone slot of another type, or an app slot with words, was always read the same way.
        assertEquals(emptyList<String>(), errors(">=0.3.0", type = "text"))
        assertEquals(emptyList<String>(), errors(">=0.3.0", template = "~open את {app}"))
    }

    @Test
    fun `the mark of what must be said needs engine 0_5`() {
        fun errors(engine: String, sentence: String) = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.apps
                    version: 1.0.0
                    engine: "$engine"
                    name: { he: "א" }
                    category: tools
                    lexicon: { he: { rules: { library: "(ספרייה|פרדס)" } } }
                    tools:
                      - id: test.apps.open
                        name: { he: "כלי" }
                        params:
                          text: { type: text, required: true }
                        run: { builtin: test.echo }
                        sentences:
                          he: ["$sentence"]
                    """.trimIndent(),
                ),
            )
            .errors.filter { it.rule in setOf("engine-feature", "sentence-slot", "sentence-syntax") }.map { it.path }

        assertEquals(emptyList<String>(), errors(">=0.5.0", "~open {text!} ב <library!>"))
        assertEquals(emptyList<String>(), errors(">=0.4.0", "~open {text} ב <library>"))
        // An older engine takes "text!" for the name.
        assertEquals(listOf("$.engine"), errors(">=0.4.0", "~open {text!} ב <library>"))
        assertEquals(listOf("$.engine"), errors(">=0.4.0", "~open {text} ב <library!>"))
    }

    @Test
    fun `what an app answered goes on to an intent only after confirmation`() {
        fun warnings(
            confirm: String,
            query: String = "{ call: app.query, as: q, args: { app: com.example.data, type: info } }",
        ) = validator
            .validate(
                TestEnv.parse(
                    """
                    format: ozer-pack/1
                    id: test.a
                    version: 1.0.0
                    engine: ">=0.1.0"
                    name: { he: "א" }
                    category: tools
                    tools:
                      - id: test.a.share
                        name: { he: "שיתוף" }
                        params: { text: { type: text } }
                        run: { intent: { action: android.intent.action.SEND, type: text/plain } }
                      - id: test.a.pass
                        name: { he: "העברה" }
                        requires: { apps: [com.example.data] }
                        run:
                          steps:
                            - $query
                            - { call: test.a.share, args: { text: "{q.name}" } }
                        confirm: $confirm
                    """.trimIndent(),
                ),
            ).warnings.filter { it.rule == "confirm-sensitive" }

        val issue = warnings("ambiguous").single()
        assertEquals("$.tools[1].confirm", issue.path)
        assertTrue("another app" in issue.message, issue.message)
        assertTrue(warnings("always").isEmpty())
        val rows = "{ call: content.query, as: q, args: { uri: \"content://com.example.data/x\" } }"
        assertEquals(1, warnings("never", query = rows).size)
    }

    @Test
    fun `categories are skipped without a category file`() {
        val loaded = PackLoader.load(TestEnv.resource("validator/category.yaml"))
        val report = PackValidator(
            TestEnv.builtins,
            categories = null,
            globalLexicon = TestEnv.globalLexicon,
        ).validate(loaded)
        assertTrue(report.errors.none { it.rule == "category" })
    }

    @Test
    fun `pack checks are plugged in`() {
        val check =
            PackCheck { loaded, context ->
                listOf(
                    ValidationIssue(
                        Severity.ERROR,
                        "custom",
                        "seen ${loaded.pack!!.tools.size} tools; echo=${context.exists("test.echo")}",
                    ),
                )
            }
        val report = PackValidator(
            TestEnv.builtins,
            TestEnv.categories,
            TestEnv.globalLexicon,
            checks = listOf(check),
        ).validate(TestEnv.notesPack())
        val issue = report.errors.single()
        assertEquals("seen 2 tools; echo=true", issue.message)
        assertEquals("test.notes", issue.packId)
    }

    private fun packWithTool(
        packId: String,
        toolId: String,
        run: String = "{ builtin: test.echo }",
        overrides: String? = null,
        category: String = "tools",
        engine: String = ">=0.1.0",
    ): String = buildString {
        append("format: ozer-pack/1\n")
        append("id: $packId\nversion: 1.0.0\nengine: \"$engine\"\nname: { he: \"א\" }\ncategory: $category\n")
        if (overrides != null) append("overrides: [$overrides]\n")
        append("tools:\n")
        append("  - id: $toolId\n")
        append("    name: { he: \"כלי\" }\n")
        append("    run: $run\n")
    }
}
