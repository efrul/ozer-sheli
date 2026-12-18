package io.github.efrul.ozersheli.skills

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class PackLoaderTest {
    @Test
    fun `loads a pack directory with README and tests`() {
        val loaded = TestEnv.notesPack()
        assertEquals(emptyList<ValidationIssue>(), loaded.issues)
        val pack = loaded.pack!!
        assertEquals("test.notes", pack.id)
        assertEquals("1.2.0", pack.version)
        assertEquals("פתקים לבדיקה", pack.name.he)
        assertEquals(2, pack.tools.size)
        assertEquals("test.notes", loaded.origin.folderName)
        assertTrue(loaded.readme!!.contains("test.notes.create"))
        assertEquals(2, loaded.tests!!.tests.size)
        assertEquals("test.notes.create", loaded.tests!!.tests[0].context!!.previousTool)
        assertTrue(loaded.files.containsAll(listOf("pack.yaml", "README.md", "tests.yaml")))
    }

    @Test
    fun `reads flexible shapes`() {
        val pack = TestEnv.notesPack().pack!!
        val create = pack.tool("test.notes.create")!!
        assertEquals(ConfirmPolicy.NEVER, create.effectiveConfirm)
        assertEquals("מה לרשום?", create.params.getValue("text").ask!!.he)
        assertEquals(JsonPrimitive("blue"), create.params.getValue("color").default)
        // Examples: plain strings and objects with params.
        assertEquals("תרשום פתק לקנות חלב", create.examples[0].text)
        assertEquals(JsonPrimitive("להתקשר לסבתא"), create.examples[1].params["text"])
        assertEquals("תמחק את הפתק", create.negatives[2].text)
        assertEquals("לא הצלחתי לרשום את הפתק.", create.say!!.heFail)
        val count = pack.tool("test.notes.count")!!
        assertEquals(ToolKind.QUERY, count.kind)
        assertEquals(ConfirmPolicy.NEVER, count.effectiveConfirm)
        assertEquals(listOf("מצאתי {result.count} פתקים"), count.say!!.heVariants)
        assertEquals(ValueType.INTEGER, count.returns.getValue("count").type)
        assertEquals(RunKind.BUILTIN, count.run.kind)
        // Lexicon stays raw in the model.
        assertNotNull(pack.lexicon!!["he"]!!.jsonObject["verbs"])
        assertEquals(listOf("red", "blue"), pack.lists.getValue("color").map { it.id })
    }

    @Test
    fun `default confirm depends on kind`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.c
            version: 1.0.0
            engine: ">=0.1.0"
            name: { he: "א" }
            tools:
              - { id: test.c.a, name: { he: "א" }, run: { builtin: test.echo } }
              - { id: test.c.q, kind: query, name: { he: "ב" }, run: { builtin: test.echo } }
              - { id: test.c.x, name: { he: "ג" }, run: { builtin: test.echo }, confirm: always }
            """.trimIndent()
        val pack = TestEnv.parse(yaml).pack!!
        assertEquals(ConfirmPolicy.AMBIGUOUS, pack.tools[0].effectiveConfirm)
        assertEquals(ConfirmPolicy.NEVER, pack.tools[1].effectiveConfirm)
        assertEquals(ConfirmPolicy.ALWAYS, pack.tools[2].effectiveConfirm)
    }

    @Test
    fun `follow-ups read their label, request, prefill and condition`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.f
            version: 1.0.0
            engine: ">=0.3.0"
            name: { he: "א" }
            tools:
              - id: test.f.add
                name: { he: "הוספה" }
                params: { list: { type: text, default: "קניות" } }
                run: { builtin: test.echo }
                followups:
                  - label: { he: "עוד משהו לרשימה" }
                    request: { he: "להוסיף לרשימת {list}" }
                    prefill: true
                  - label: { he: "מה ברשימת {list}" }
                    if: "list"
            """.trimIndent()
        val followups = TestEnv.parse(yaml).pack!!.tools.single().followups
        assertEquals(
            listOf(
                FollowUpSpec(LocalizedText("עוד משהו לרשימה"), LocalizedText("להוסיף לרשימת {list}"), prefill = true),
                FollowUpSpec(LocalizedText("מה ברשימת {list}"), condition = "list"),
            ),
            followups,
        )
    }

    @Test
    fun `typed and plain intent extras`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.i
            version: 1.0.0
            engine: ">=0.1.0"
            name: { he: "א" }
            tools:
              - id: test.i.alarm
                name: { he: "שעון" }
                run:
                  intent:
                    action: android.intent.action.SET_ALARM
                    type: null
                    extras:
                      android.intent.extra.alarm.HOUR: { int: "{time.hour}" }
                      android.intent.extra.alarm.MESSAGE: "{label}"
                      android.intent.extra.alarm.SKIP_UI: { bool: "true" }
                      android.intent.extra.alarm.DAYS: { intList: [1, 2, 3] }
                    flags: [NEW_TASK]
            """.trimIndent()
        val loaded = TestEnv.parse(yaml)
        assertEquals(emptyList<ValidationIssue>(), loaded.issues)
        val intent = loaded.pack!!.tools[0].run.intent!!
        assertNull(intent.type)
        assertEquals(
            ExtraSpec(ExtraType.INT, JsonPrimitive("{time.hour}")),
            intent.extras["android.intent.extra.alarm.HOUR"],
        )
        assertEquals(ExtraType.STRING, intent.extras.getValue("android.intent.extra.alarm.MESSAGE").type)
        assertEquals(ExtraType.BOOL, intent.extras.getValue("android.intent.extra.alarm.SKIP_UI").type)
        assertEquals(ExtraType.INT_LIST, intent.extras.getValue("android.intent.extra.alarm.DAYS").type)
        assertEquals(IntentTargetKind.ACTIVITY, intent.target)
        // The canonical form keeps a plain string extra as a string.
        val json = Json.parseToJsonElement(loaded.canonicalJson!!).jsonObject
        val tool = (json["tools"] as JsonArray)[0].jsonObject
        val extras = tool["run"]!!.jsonObject["intent"]!!.jsonObject["extras"]!!.jsonObject
        assertEquals(JsonPrimitive("{label}"), extras["android.intent.extra.alarm.MESSAGE"])
    }

    @Test
    fun `schema errors carry path and line`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.s
            version: 1.0.0
            engine: ">=0.1.0"
            name: { he: "א" }
            tools:
              - id: test.s.a
                name: { he: "א" }
                titel: { he: "שגיאה" }
                run: { builtin: test.echo }
            """.trimIndent()
        val loaded = TestEnv.parse(yaml)
        assertNull(loaded.pack)
        val issue = loaded.issues.single()
        assertEquals("schema", issue.rule)
        assertEquals("$.tools[0].titel", issue.path)
        assertEquals(9, issue.line)
        assertTrue(issue.message.contains("unknown key 'titel'"), issue.message)
        val typo = TestEnv.parse(yaml.replace("titel:", "descripton:")).issues.single()
        assertTrue(typo.message.contains("did you mean 'description'"), typo.message)
    }

    @Test
    fun `reports every schema problem at once`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.s
            version: 1.0.0
            name: { en: "no hebrew" }
            tools:
              - id: test.s.a
                name: { he: "א" }
                run: { builtin: test.echo, steps: [ { call: test.echo } ] }
                kind: actoin
            """.trimIndent()
        val issues = TestEnv.parse(yaml).issues
        val found = issues.map { it.path to it.message }
        assertEquals(4, issues.size, found.toString())
        assertTrue(found.any { it.first == "$" && it.second.contains("engine") }, found.toString())
        assertTrue(found.any { it.first == "$.name" && it.second.contains("he") }, found.toString())
        assertTrue(
            found.any {
                it.first == "$.tools[0].run" &&
                    it.second.contains("exactly one of builtin, intent, steps")
            },
            found.toString(),
        )
        assertTrue(found.any { it.first == "$.tools[0].kind" && it.second.contains("action") }, found.toString())
    }

    @Test
    fun `quoted yaml scalars stay strings`() {
        val yaml =
            """
            format: ozer-pack/1
            id: test.q
            version: "1.0.0"
            engine: ">=0.1.0"
            name: { he: "א" }
            tools:
              - id: test.q.a
                name: { he: "א" }
                params:
                  n: { type: number, default: 7 }
                  s: { type: text, default: "7" }
                  t: { type: time, default: 07:30 }
                  b: { type: boolean, default: true }
                  z: { type: text, default: "true" }
                  o: { type: text, default: 007 }
                run: { builtin: test.echo }
            """.trimIndent()
        val params = TestEnv.parse(yaml).pack!!.tools[0].params
        assertEquals(JsonPrimitive(7), params.getValue("n").default)
        assertEquals(JsonPrimitive("7"), params.getValue("s").default)
        assertEquals(JsonPrimitive("07:30"), params.getValue("t").default)
        assertEquals(JsonPrimitive(true), params.getValue("b").default)
        assertEquals(JsonPrimitive("true"), params.getValue("z").default)
        assertEquals(JsonPrimitive("007"), params.getValue("o").default)
    }

    @Test
    fun `x keys are kept in pack json but not in the model`() {
        val loaded = TestEnv.notesPack()
        val json = Json.parseToJsonElement(loaded.canonicalJson!!).jsonObject
        assertEquals(JsonPrimitive("fixture"), json["x-origin"])
    }

    @Test
    fun `yaml and json give the same pack`() {
        val fromYaml = TestEnv.notesPack()
        val fromJson = PackLoader.parsePack(fromYaml.canonicalJson!!, "pack.json")
        assertEquals(emptyList<ValidationIssue>(), fromJson.issues)
        assertEquals(fromYaml.pack, fromJson.pack)
        assertEquals(fromYaml.canonicalJson, fromJson.canonicalJson)
    }

    @Test
    fun `canonical json is stable`() {
        val canonical = TestEnv.notesPack().canonicalJson!!
        assertTrue(CanonicalJson.isCanonical(canonical))
        assertEquals(canonical, CanonicalJson.canonicalize(canonical))
        assertFalse(canonical.contains("\n"))
        // Keys sorted at every level, UTF-8 text unescaped.
        assertTrue(
            canonical.startsWith("{\"author\":\"ozer-sheli\",\"category\":\"productivity/notes\""),
            canonical.take(80),
        )
        assertTrue(canonical.contains("\"he\":\"פתקים לבדיקה\""))
        val pretty = Json {
            prettyPrint = true
        }.encodeToString(JsonObject.serializer(), Json.parseToJsonElement(canonical).jsonObject)
        assertFalse(CanonicalJson.isCanonical(pretty))
        assertEquals(canonical, CanonicalJson.canonicalize(pretty))
    }

    @Test
    fun `canonical json escapes only what it must`() {
        val element = Json.parseToJsonElement(
            """{"b":"line\nbreak \"q\" \\ é","a":[1,2.5,true,null],"c":{"z":1,"y":2}}""",
        )
        assertEquals(
            """{"a":[1,2.5,true,null],"b":"line\nbreak \"q\" \\ é","c":{"y":2,"z":1}}""",
            CanonicalJson.encode(element),
        )
    }

    @Test
    fun `loads single manifest files`(@TempDir dir: Path) {
        val yamlFile = dir.resolve("pack.yaml")
        Files.copy(TestEnv.resource("packs/test.notes/pack.yaml"), yamlFile)
        val fromYaml = PackLoader.load(yamlFile)
        assertEquals(PackFileKind.YAML, fromYaml.origin.kind)
        assertNull(fromYaml.readme)
        val jsonFile = dir.resolve("pack.json")
        Files.writeString(jsonFile, fromYaml.canonicalJson!!)
        val fromJson = PackLoader.load(jsonFile)
        assertEquals(PackFileKind.JSON, fromJson.origin.kind)
        assertEquals(fromYaml.pack, fromJson.pack)
    }

    @Test
    fun `invalid yaml is reported with a line`() {
        val loaded = TestEnv.parse("format: ozer-pack/1\nid: [unclosed\n")
        assertNull(loaded.pack)
        assertEquals("schema", loaded.issues.single().rule)
        assertNotNull(loaded.issues.single().line)
    }

    @Test
    fun `tests yaml errors`() {
        val parsed = PackLoader.parseTests("tests:\n  - text: \"שלום\"\n    tol: x.y\n")
        val rules = parsed.issues.map { it.rule }.toSet()
        assertEquals(setOf("tests"), rules)
        assertTrue(parsed.issues.any { it.path == "$.tests[0].tol" })
        assertTrue(parsed.issues.any { it.message.contains("tool") })
    }

    @Test
    fun `discovers pack directories`() {
        val found = PackLoader.discover(TestEnv.resource("validator-dirs")).map { it.fileName.toString() }
        assertEquals(listOf("test.badtests", "test.noreadme", "test.packjson", "test.readmetool", "wrong-name"), found)
        assertEquals(
            listOf(TestEnv.resource("packs/test.notes")),
            PackLoader.discover(TestEnv.resource("packs/test.notes")),
        )
    }
}
