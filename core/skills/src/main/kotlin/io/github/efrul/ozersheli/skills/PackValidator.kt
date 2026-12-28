package io.github.efrul.ozersheli.skills

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.LocalDateTime

/** A check plugged into [PackValidator]; core:engine adds template, expression and step checks. */
fun interface PackCheck {
    fun check(pack: LoadedPack, context: PackCheckContext): List<ValidationIssue>
}

/** What a [PackCheck] can see: every tool of the validated and context packs, and the builtin catalog. */
class PackCheckContext(private val tools: Map<String, Pair<Pack?, Tool>>, val builtins: Map<String, BuiltinSpec>) {
    /** A tool by id from any loaded pack, or a builtin as a tool; null when neither exists. */
    fun tool(id: String): Tool? = tools[id]?.second ?: builtins[id]?.asTool()

    /** The pack that defines [toolId], when it comes from a pack. */
    fun packOf(toolId: String): Pack? = tools[toolId]?.first

    fun exists(id: String): Boolean = id in tools || id in builtins
}

/** The builtin that reads from other apps (docs/skills-system/app-query.md). */
private const val APP_QUERY = "app.query"

/** The builtin that reads another app's content provider (docs/skills-system/builtins.md). */
private const val CONTENT_QUERY = "content.query"

/** The arguments `content.query` takes; it has no declared params, so the rule `content-query` checks them. */
private val CONTENT_QUERY_ARGS =
    setOf("uri", "projection", "selection", "args", "sort", "where", "limit", "require", "line", "title")

/**
 * Providers a pack may not read with `content.query`: the user's messages, calls, contacts and calendar have builtins
 * of their own, with the permission flow and the confirmation around them, and the assistant's own data is not read
 * through a provider.
 */
private val GUARDED_AUTHORITIES = setOf(
    "sms", "mms", "mms-sms", "call_log", "com.android.contacts", "contacts", "icc", "com.android.calendar",
    "calendar", "telephony", "com.android.voicemail", "user_dictionary", "settings",
)

/**
 * Validates packs against docs/skills-system/pack-format.md §8. Every issue has a stable rule id, a JSONPath-like
 * location, and a severity; `strict` turns warnings into errors.
 *
 * @param builtins the builtin catalog (pure and platform builtins) that `run.builtin` may refer to.
 * @param categories the category tree; null skips category existence checks.
 * @param globalLexicon verb, rule and list names of the global lexicon (`nlu-data/he/`).
 * @param lexiconAvailable false when the global lexicon could not be read: `~verb`, `<rule>` and enum lists that the
 *   pack does not define itself are then not checked.
 * @param allowReservedIds true for the project's own packs (`skills/` of this repository), which may use the reserved
 *   `core.*` ids.
 * @param checks extra checks, such as core:engine's template and expression checks.
 */
class PackValidator(
    private val builtins: Map<String, BuiltinSpec> = emptyMap(),
    private val categories: CategoryTree? = null,
    private val globalLexicon: LexiconNames = LexiconNames.EMPTY,
    private val lexiconAvailable: Boolean = true,
    private val engineVersion: SemVer = EngineVersion.semVer,
    private val checks: List<PackCheck> = emptyList(),
    private val allowReservedIds: Boolean = false,
) {
    /**
     * Validates [targets] and returns all their issues, load issues included. [context] are all packs that are
     * installed together (for unique ids, `steps.call`, `fallback` and `overrides`); it defaults to the targets and
     * always includes them. Only issues of the targets are reported.
     */
    fun validate(
        targets: List<LoadedPack>,
        context: List<LoadedPack> = targets,
        strict: Boolean = false,
    ): ValidationReport {
        val all = (targets + context).distinctBy { System.identityHashCode(it) }
        val toolIndex = LinkedHashMap<String, Pair<Pack?, Tool>>()
        val definitions = HashMap<String, MutableList<Pack>>()
        for (loaded in all) {
            val pack = loaded.pack ?: continue
            for (tool in pack.tools) {
                toolIndex.putIfAbsent(tool.id, pack to tool)
                val packs = definitions.getOrPut(tool.id) { mutableListOf() }
                if (packs.none { it === pack }) packs += pack
            }
        }
        val checkContext = PackCheckContext(toolIndex, builtins)
        val issues = mutableListOf<ValidationIssue>()
        for (loaded in targets) {
            val found = loaded.issues.toMutableList()
            val pack = loaded.pack
            if (pack != null) {
                PackRules(loaded, pack, checkContext, definitions, found).run()
                for (check in checks) found += check.check(loaded, checkContext)
            }
            issues += found.map { locate(it, loaded) }
        }
        val report = ValidationReport(issues)
        return if (strict) report.strict() else report
    }

    /** Validates a single pack on its own. */
    fun validate(pack: LoadedPack, strict: Boolean = false): ValidationReport = validate(listOf(pack), strict = strict)

    /** Fills in the pack, file and line of an issue found by a rule. */
    private fun locate(issue: ValidationIssue, loaded: LoadedPack): ValidationIssue {
        val inTests = issue.rule == "tests" && loaded.testsFile != null && issue.file == null
        val file = issue.file ?: if (inTests) loaded.testsFile else loaded.origin.packFile
        val line = issue.line ?: if (inTests) loaded.testsLineOf(issue.path) else loaded.lineOf(issue.path)
        return issue.copy(packId = issue.packId ?: loaded.pack?.id, file = file, line = line)
    }

    /** The rules of one pack. Tool rules are in [ToolRules]. */
    private inner class PackRules(
        private val loaded: LoadedPack,
        val pack: Pack,
        private val context: PackCheckContext,
        private val definitions: Map<String, List<Pack>>,
        private val out: MutableList<ValidationIssue>,
    ) {
        private val packVerbs = PackLexicons.verbNames(pack)
        private val packRules = PackLexicons.ruleNames(pack)
        private val root = JsonPath.ROOT
        val permissions: Set<String> = pack.permissions.toSet()

        fun error(rule: String, path: JsonPath, message: String, toolId: String? = null) {
            out += ValidationIssue(Severity.ERROR, rule, message, path.value, toolId = toolId)
        }

        fun warning(rule: String, path: JsonPath, message: String, toolId: String? = null) {
            out += ValidationIssue(Severity.WARNING, rule, message, path.value, toolId = toolId)
        }

        /** An undefined `~verb` or `<rule>`: an error, unless the global lexicon is unknown and so not checked. */
        fun undefinedName(path: JsonPath, message: String, toolId: String?) {
            if (lexiconAvailable) error("sentence-ref", path, message, toolId)
        }

        fun isVerb(name: String): Boolean = name in packVerbs || name in globalLexicon.verbs

        fun isRule(name: String): Boolean = name in packRules || name in globalLexicon.rules

        fun hasList(name: String): Boolean = name in pack.lists || name in globalLexicon.lists

        fun toolExists(id: String): Boolean = context.exists(id)

        /** Whether [id] is a tool that sends an intent: a way out of the assistant for the data it is given. */
        fun runsIntent(id: String): Boolean = context.tool(id)?.run?.intent != null

        /** Packs other than this one that define [toolId]. */
        fun otherDefinitions(toolId: String): List<Pack> = definitions[toolId].orEmpty().filter { it !== pack }

        /**
         * Item ids of the enum list of [spec], looked up in the pack that defines [tool]; null for a list that also takes
         * the names the device knows, which can be any.
         */
        fun listIds(tool: Tool, spec: ParamSpec): Set<String>? {
            val name = spec.list ?: return null
            val owner = context.packOf(tool.id) ?: pack
            return owner.lists[name]?.takeIf { items -> items.none { it.known != null } }?.map { it.id }?.toSet()
        }

        fun checkCategory(category: String, path: JsonPath, toolId: String?) {
            if (categories != null && category !in categories) {
                error("category", path, "unknown category '$category' (not in skills/categories.yaml)", toolId)
            }
        }

        fun run() {
            checkManifest()
            checkLists()
            checkLexicon()
            val seen = HashSet<String>()
            pack.tools.forEachIndexed { i, tool ->
                val path = root.key("tools").index(i)
                if (!seen.add(tool.id)) {
                    error("duplicate-tool", path.key("id"), "tool id '${tool.id}' appears twice in the pack", tool.id)
                }
                ToolRules(this, tool, path).run()
            }
            checkEngineFloor()
            checkEngineFeatures()
            checkReadme()
            checkTests()
        }

        /**
         * The oldest app the `engine` range admits must have every builtin the pack runs ([BuiltinSpec.since]):
         * otherwise the updater offers the pack to an app that cannot run it (docs/skills-system/builtins.md#גרסאות).
         * A builtin the tool lists in `requires.builtins` is exempt: an older app leaves that tool out (§5.6).
         */
        private fun checkEngineFloor() {
            val lowest = VersionRange.parse(pack.engine)?.lowestRelease() ?: return // engine-range or engine-compat
            val newer = pack.tools.flatMap { tool ->
                val run = listOfNotNull(tool.run.builtin) + tool.run.steps.orEmpty().map { it.call }
                run.filterNot { it in tool.requires?.builtins.orEmpty() }
            }.distinct().mapNotNull { builtins[it] }.filter { it.sinceVersion > lowest }
            if (newer.isEmpty()) return
            val since = newer.maxOf { it.sinceVersion }
            val names = newer.map { "'${it.id}' (${it.since})" }.sorted().joinToString(", ")
            val message = "engine '${pack.engine}' admits app $lowest, which does not have $names: " +
                "start the range at \">=$since\", or list the builtin in the tool's requires.builtins"
            error("engine-builtin", root.key("engine"), message)
        }

        /** A format field newer than the oldest engine the range admits: that engine refuses the pack (§7). */
        private fun checkEngineFeatures() {
            val lowest = VersionRange.parse(pack.engine)?.lowestRelease() ?: return
            val component = pack.tools.any { it.run.intent?.component != null }
            if (component && COMPONENT_SINCE > lowest) {
                val message = "`run.intent.component` came in engine $COMPONENT_SINCE; start the range at " +
                    "\">=$COMPONENT_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            if (pack.tools.any { it.rows != null } && ROWS_SINCE > lowest) {
                val message = "`rows` came in engine $ROWS_SINCE; start the range at \">=$ROWS_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            if (pack.tools.any { it.ask != null } && ASK_SINCE > lowest) {
                val message = "a tool's `ask` came in engine $ASK_SINCE; start the range at \">=$ASK_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            if (pack.summary != null && SUMMARY_SINCE > lowest) {
                val message = "`summary` came in engine $SUMMARY_SINCE; an older one refuses the pack. Start the " +
                    "range at \">=$SUMMARY_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            // An older engine reads a lone app slot as text, and the template takes any short request.
            val onlyApp = pack.tools.any { tool ->
                tool.hebrewSentences.any { onlyName(it, tool)?.type == ParamType.APP }
            }
            if (onlyApp && ONLY_APP_SINCE > lowest) {
                val message = "a template that is only an app slot (\"{app}\") came in engine $ONLY_APP_SINCE; an " +
                    "older one reads it as text that takes any short request. Start the range at \">=$ONLY_APP_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            // An older engine reads the mark as a part of the name, and refuses the sentence.
            val patterns = pack.tools.flatMap { it.hebrewSentences } + PackLexicons.rules(pack).values
            val said = patterns.any { SentenceSyntax.analyze(it).mustBeSaid }
            if (said && SAID_SINCE > lowest) {
                val message = "`{slot!}` and `<rule!>` came in engine $SAID_SINCE; an older one refuses the " +
                    "sentence. Start the range at \">=$SAID_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            // An older engine does not know the value, and its schema refuses the pack.
            val calendar = pack.tools.any { tool -> tool.params.values.any { it.prefer == TimePrefer.CALENDAR } }
            if (calendar && CALENDAR_SINCE > lowest) {
                val message = "`prefer: calendar` came in engine $CALENDAR_SINCE; start the range at " +
                    "\">=$CALENDAR_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            val known = pack.tools.any { tool -> tool.params.values.any { it.known != null } } ||
                pack.lists.values.any { items -> items.any { it.known != null } }
            if (known && KNOWN_SINCE > lowest) {
                val message =
                    "`known` came in engine $KNOWN_SINCE; an older one refuses the pack. Start the range at " +
                        "\">=$KNOWN_SINCE\""
                error("engine-feature", root.key("engine"), message)
            } else if (NAMES_SINCE > lowest) {
                // The kinds of names that came later: an engine between the two refuses the value.
                val kinds = pack.tools.flatMap { tool -> tool.params.values.mapNotNull { it.known } } +
                    pack.lists.values.flatMap { items -> items.mapNotNull { it.known } }
                val names = kinds.filterNot { it in FIRST_KNOWN }.map { "`known: ${it.name.lowercase()}`" } +
                    pack.tools.filter { tool -> tool.params.values.any { it.knownOnly } }.map { "`known_only`" }
                if (names.isNotEmpty()) {
                    val message = "${names.distinct().sorted().joinToString(", ")} came in engine $NAMES_SINCE; an " +
                        "older one refuses the pack. Start the range at \">=$NAMES_SINCE\""
                    error("engine-feature", root.key("engine"), message)
                }
            }
            val asSaid = pack.tools.flatMap { tool -> tool.params.values.filter { it.asSaid }.map { it.type } }
            if (asSaid.isNotEmpty() && AS_SAID_SINCE > lowest) {
                val message = "`as_said` came in engine $AS_SAID_SINCE; an older one refuses the pack. Start the " +
                    "range at \">=$AS_SAID_SINCE\""
                error("engine-feature", root.key("engine"), message)
            } else if (asSaid.any { it in LATER_AS_SAID_TYPES } && LATER_AS_SAID_SINCE > lowest) {
                val message = "`as_said` of a time or of weekdays came in engine $LATER_AS_SAID_SINCE; an older one " +
                    "reads the value as if it were not there. Start the range at \">=$LATER_AS_SAID_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            val counted = patterns.any { SentenceSyntax.analyze(it).counted.isNotEmpty() }
            if (counted && DIGITS_SINCE > lowest) {
                val message =
                    "a number of so many digits (\"{code:4-6}\") came in engine $DIGITS_SINCE; an older one " +
                        "refuses the pack. Start the range at \">=$DIGITS_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            val heads = pack.tools.any { tool ->
                tool.hebrewSentences.any { SentenceSyntax.analyze(it).heads.isNotEmpty() }
            }
            if (heads && HEADS_SINCE > lowest) {
                val message = "a text that starts with given words (\"{title:event_noun}\") came in engine " +
                    "$HEADS_SINCE; an older one refuses the pack. Start the range at \">=$HEADS_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            val placeHeads = pack.tools.any { tool ->
                tool.hebrewSentences.flatMap { SentenceSyntax.analyze(it).heads }
                    .any { (slot, _) -> tool.params[slot]?.type == ParamType.PLACE }
            }
            if (placeHeads && !(HEADS_SINCE > lowest) && PLACE_HEADS_SINCE > lowest) {
                val message = "a place that starts with given words came in engine $PLACE_HEADS_SINCE; an older one " +
                    "refuses the pack. Start the range at \">=$PLACE_HEADS_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
            if (pack.tools.any { it.phrasings.isNotEmpty() } && PHRASINGS_SINCE > lowest) {
                val message = "`phrasings` came in engine $PHRASINGS_SINCE; an older one refuses the pack. Start the " +
                    "range at \">=$PHRASINGS_SINCE\""
                error("engine-feature", root.key("engine"), message)
            }
        }

        private fun checkManifest() {
            if (SemVer.parse(pack.version) == null) {
                error("version", root.key("version"), "'${pack.version}' is not a SemVer version such as 0.1.0")
            }
            val range = VersionRange.parse(pack.engine)
            if (range == null) {
                val message = "'${pack.engine}' is not a version range such as \">=0.1.0\" or \">=0.2.0 <1.0.0\""
                error("engine-range", root.key("engine"), message)
            } else if (!EngineVersion.isCompatible(range, engineVersion)) {
                val message = "the pack needs engine ${pack.engine}, but this engine is $engineVersion"
                error("engine-compat", root.key("engine"), message)
            }
            val folder = loaded.origin.folderName
            if (folder != null && folder != pack.id) {
                val message = "the pack folder '$folder' must be named after the pack id '${pack.id}'"
                error("folder-name", root.key("id"), message)
            }
            if (!allowReservedIds && isReservedId(pack.id)) {
                val message = "pack ids that start with '$RESERVED_PREFIX' are reserved for the project's own packs"
                error("pack-id", root.key("id"), message)
            }
            pack.category?.let { checkCategory(it, root.key("category"), null) }
            checkSummary()
            if (pack.tools.isEmpty() && pack.lexicon == null && pack.lists.isEmpty()) {
                val message = "a pack needs at least one tool (a language pack needs a lexicon)"
                error("tools", root.key("tools"), message)
            }
            pack.overrides.forEachIndexed { i, id ->
                if (otherDefinitions(id).isEmpty()) {
                    val message = "'$id' overrides no tool of another pack"
                    warning("override-unused", root.key("overrides").index(i), message)
                }
            }
        }

        /** The skills screen shows the summary in one line, as a store's short description (screens.md §8). */
        private fun checkSummary() {
            val summary = pack.summary ?: return
            listOf("he" to summary.he, "en" to summary.en).forEach { (lang, text) ->
                if (text == null) return@forEach
                val length = text.codePointCount(0, text.length)
                if (length > MAX_SUMMARY) {
                    val message = "summary.$lang is $length characters; keep it to $MAX_SUMMARY, one line that says " +
                        "what can be done with the pack"
                    warning("summary", root.key("summary").key(lang), message)
                }
            }
        }

        private fun checkLists() {
            pack.lists.forEach { (name, items) ->
                val path = root.key("lists").key(name)
                val ids = HashSet<String>()
                val synonyms = HashMap<String, String>()
                items.forEachIndexed { i, item ->
                    if (item.known != null) {
                        checkKnownItem(item, path.index(i))
                        return@forEachIndexed
                    }
                    if (item.id.isEmpty()) {
                        error("list", path.index(i), "an item needs an `id`, or `known` for the names the device knows")
                    } else if (!ids.add(item.id)) {
                        error("list", path.index(i).key("id"), "duplicate id '${item.id}' in list '$name'")
                    }
                    for (word in item.he) {
                        val previous = synonyms.put(ParamValues.normalizeText(word), item.id)
                        if (previous != null && previous != item.id) {
                            val message = "'$word' is a synonym of both '$previous' and '${item.id}'"
                            warning("list", path.index(i).key("he"), message)
                        }
                    }
                }
            }
        }

        /** An item that stands for the names of a kind: no id of its own, and `{name}` in every form. */
        private fun checkKnownItem(item: ListItem, path: JsonPath) {
            if (item.id.isNotEmpty()) error("list", path.key("id"), "an item with `known` takes the ids of the names")
            item.he.forEachIndexed { i, form ->
                if (form.split(NamedItems.NAME).size != 2) {
                    error(
                        "list",
                        path.key("he").index(i),
                        "'$form' needs ${NamedItems.NAME} once, where the name is said",
                    )
                }
            }
        }

        private fun checkLexicon() {
            val section = pack.lexicon?.get("he") as? JsonObject ?: return
            val sectionPath = root.key("lexicon").key("he")
            (section["verbs"] as? JsonObject)?.forEach { (verb, forms) ->
                val obj = forms as? JsonObject
                val count = listOf("fut", "imp", "inf").sumOf { (obj?.get(it) as? JsonArray)?.size ?: 0 }
                if (count == 0) error("lexicon", sectionPath.key("verbs").key(verb), "verb '$verb' has no forms")
            }
            PackLexicons.rules(pack).forEach { (rule, body) ->
                val path = sectionPath.key("rules").key(rule)
                val analysis = SentenceSyntax.analyze(body)
                analysis.errors.forEach { error("lexicon", path, "rule <$rule>: $it") }
                if (analysis.slots.isNotEmpty()) error("lexicon", path, "rule <$rule> cannot contain slots ({...})")
                if (rule in analysis.rules) error("lexicon", path, "rule <$rule> refers to itself")
                for (verb in analysis.verbs.filterNot { isVerb(it) }) {
                    undefinedName(path, "rule <$rule> uses undefined verb ~$verb", null)
                }
                for (other in analysis.rules.filterNot { isRule(it) }) {
                    undefinedName(path, "rule <$rule> uses undefined rule <$other>", null)
                }
            }
        }

        private fun checkReadme() {
            if (loaded.origin.kind == PackFileKind.YAML || loaded.origin.kind == PackFileKind.JSON) return
            val readme = loaded.readme
            if (readme == null) {
                warning("readme", root, "README.md is missing")
                return
            }
            pack.tools.forEachIndexed { i, tool ->
                if (!readme.contains(tool.id)) {
                    val message = "README.md does not mention tool '${tool.id}'"
                    warning("readme-tool", root.key("tools").index(i).key("id"), message, tool.id)
                }
            }
        }

        private fun checkTests() {
            val tests = loaded.tests ?: return
            tests.tests.forEachIndexed { i, case ->
                val path = root.key("tests").index(i)
                val problems = mutableListOf<Pair<JsonPath, String>>()
                case.tool?.let { if (!context.exists(it)) problems += path.key("tool") to "unknown tool '$it'" }
                case.context?.previousTool?.let {
                    if (!context.exists(it)) problems += path.key("context") to "unknown tool '$it'"
                }
                case.now?.let { if (!isIsoDateTime(it)) problems += path.key("now") to "'$it' is not an ISO date-time" }
                case.plan?.let { plan ->
                    for (id in listOfNotNull(plan.trigger) + plan.conditions.map(PackTester::toolOf) + plan.steps) {
                        if (!context.exists(id)) problems += path.key("plan") to "unknown tool '$id'"
                    }
                    if (plan.steps.isEmpty()) problems += path.key("plan").key("steps") to "a plan needs a step"
                }
                val tool = case.tool?.let { context.tool(it) }
                if (tool != null) {
                    case.params.forEach { (name, value) ->
                        val spec = tool.params[name]
                        val problem =
                            if (spec == null) {
                                "tool '${tool.id}' has no param '$name'"
                            } else {
                                ValueChecks.check(spec, value, listIds(tool, spec))
                            }
                        if (problem != null) problems += path.key("params").key(name) to problem
                    }
                }
                problems.forEach { (at, message) -> error("tests", at, message) }
            }
        }
    }

    /** The rules of one tool. */
    private inner class ToolRules(private val p: PackRules, private val tool: Tool, private val path: JsonPath) {
        private val id = tool.id

        private fun error(rule: String, at: JsonPath, message: String) = p.error(rule, at, message, id)

        private fun warning(rule: String, at: JsonPath, message: String) = p.warning(rule, at, message, id)

        fun run() {
            checkCategory()
            checkUniqueness()
            checkRun()
            checkRequires()
            checkFallback()
            checkParams()
            checkSay()
            checkFollowUps()
            checkConfirm()
            checkSentences()
            checkExamples()
            checkPhrasings()
        }

        private fun checkCategory() {
            val own = tool.category
            val packCategory = p.pack.category
            when {
                own != null -> p.checkCategory(own, path.key("category"), id)
                packCategory != null -> p.checkCategory(packCategory, JsonPath.ROOT.key("category"), id)
                else -> error("category", path, "the tool has no category; set `category` on the tool or the pack")
            }
        }

        private fun checkUniqueness() {
            for (other in p.otherDefinitions(id)) {
                if (id in p.pack.overrides || id in other.overrides) continue
                val message = "tool id '$id' is also defined by pack ${other.id}; list it in `overrides` to replace it"
                error("duplicate-tool", path.key("id"), message)
            }
        }

        private fun checkRun() {
            val run = tool.run
            val runPath = path.key("run")
            if (id in builtins && run.builtin != id) {
                error("builtin-tool-id", path.key("id"), "'$id' is a builtin id, so the tool must run `builtin: $id`")
            }
            if (run.args != null && run.builtin == null) {
                error("run", runPath.key("args"), "`args` is only used with `run.builtin`")
            }
            run.builtin?.let { checkBuiltin(it, run, runPath) }
            run.intent?.let { checkIntent(it, runPath.key("intent")) }
            run.steps?.let { checkSteps(it, runPath.key("steps")) }
        }

        private fun checkBuiltin(builtinId: String, run: RunSpec, runPath: JsonPath) {
            val spec = builtins[builtinId]
            if (spec == null) {
                val message = "unknown builtin '$builtinId' (see docs/skills-system/builtins.md)"
                error("builtin-unknown", runPath.key("builtin"), message)
                return
            }
            val missing = spec.permissions - p.permissions
            if (missing.isNotEmpty()) {
                val list = missing.sorted().joinToString(", ")
                val message = "builtin '$builtinId' needs permissions the pack does not declare: $list"
                error("builtin-permission", runPath.key("builtin"), message)
            }
            if (builtinId == APP_QUERY) checkQueriedApp(run.args.orEmpty(), runPath.key("args"))
            if (builtinId == CONTENT_QUERY) checkContentQuery(run.args.orEmpty(), runPath.key("args"))
            val declared = spec.params ?: return
            run.args?.keys?.filterNot { it in declared }?.forEach {
                error("run", runPath.key("args").key(it), "builtin '$builtinId' has no param '$it'")
            }
        }

        /**
         * `app.query` asks the app named in `app`: it must be a package name written out, and in `requires.apps` or
         * `requires.anyApp`, so the import review shows which apps the pack reads from and the tool is hidden without
         * the app (docs/skills-system/app-query.md).
         */
        private fun checkQueriedApp(args: Map<String, JsonElement>, argsPath: JsonPath) {
            val app = (args["app"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (app == null || '{' in app || !PackPatterns.PACKAGE_NAME.matches(app)) {
                error("app-query", argsPath.key("app"), "app.query needs `app`: the queried app's package, written out")
                return
            }
            val requires = tool.requires
            if (requires == null || (app !in requires.apps && app !in requires.anyApp)) {
                error("app-query", argsPath.key("app"), "'$app' is queried but not in requires.apps or requires.anyApp")
            }
        }

        /**
         * `content.query` reads the provider named in `uri`: its authority is written out, so the import review can
         * show it, and it is not one of [GUARDED_AUTHORITIES].
         */
        private fun checkContentQuery(args: Map<String, JsonElement>, argsPath: JsonPath) {
            for (name in args.keys.filterNot { it in CONTENT_QUERY_ARGS }) {
                error("content-query", argsPath.key(name), "content.query has no argument '$name'")
            }
            val uri = (args["uri"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val authority = uri?.let(PackPatterns::contentAuthority)
            if (authority == null || '{' in authority) {
                val message = "content.query needs `uri`: content://<authority>/…, with the authority written out"
                error("content-query", argsPath.key("uri"), message)
            } else if (authority in GUARDED_AUTHORITIES || authority.startsWith(OWN_AUTHORITY)) {
                val message = "'$authority' is the user's or the assistant's own data; use the builtin made for it"
                error("content-query", argsPath.key("uri"), message)
            }
        }

        private fun checkSteps(steps: List<StepSpec>, stepsPath: JsonPath) {
            val names = HashSet<String>()
            steps.forEachIndexed { i, step ->
                val stepPath = stepsPath.index(i)
                if (step.call == id) {
                    error("steps", stepPath.key("call"), "a step cannot call its own tool")
                } else if (!p.toolExists(step.call)) {
                    error("steps", stepPath.key("call"), "unknown tool or builtin '${step.call}'")
                }
                if (step.call == APP_QUERY) checkQueriedApp(step.args, stepPath.key("args"))
                if (step.call == CONTENT_QUERY) checkContentQuery(step.args, stepPath.key("args"))
                for (name in listOfNotNull(step.id, step.alias)) {
                    if (!names.add(name)) error("steps", stepPath, "step name '$name' is used twice")
                    if (name in tool.params) error("steps", stepPath, "step name '$name' hides the param '$name'")
                }
            }
        }

        private fun checkIntent(intent: IntentTemplate, intentPath: JsonPath) {
            val packageName = intent.packageName
            if (packageName != null && '{' !in packageName && !PackPatterns.PACKAGE_NAME.matches(packageName)) {
                error("intent", intentPath.key("package"), "'$packageName' is not an Android package name")
            }
            val component = intent.component
            if (component != null) {
                if (!PackPatterns.COMPONENT.matches(component)) {
                    val message = "'$component' is not <package>/<class> written out (a template would hide it)"
                    error("intent", intentPath.key("component"), message)
                } else if (packageName != null && '{' !in packageName &&
                    component.substringBefore('/') != packageName
                ) {
                    val message = "the component is in '${component.substringBefore('/')}', not in '$packageName'"
                    error("intent", intentPath.key("component"), message)
                }
            }
            intent.extras.forEach { (key, extra) -> checkExtra(extra, intentPath.key("extras").key(key)) }
        }

        private fun checkExtra(extra: ExtraSpec, at: JsonPath) {
            val value = extra.value
            if (extra.type == ExtraType.STRING && value is JsonPrimitive && !value.isString) {
                val text = value.content
                warning("extra", at, "the extra is sent as the string \"$text\"; write { int: $text } for a number")
            }
            val isList = extra.type == ExtraType.STRING_LIST || extra.type == ExtraType.INT_LIST
            if (isList && value is JsonPrimitive && '{' !in value.content) {
                error("extra", at, "a ${extra.type.key} extra needs a list or a template that gives a list")
            }
            val literals =
                when (value) {
                    is JsonArray -> value.mapNotNull { it as? JsonPrimitive }
                    is JsonPrimitive -> listOf(value)
                    else -> emptyList()
                }.filter { '{' !in it.content }
            for (literal in literals) {
                val ok =
                    when (extra.type) {
                        ExtraType.INT, ExtraType.INT_LIST -> literal.content.toIntOrNull() != null
                        ExtraType.LONG -> literal.content.toLongOrNull() != null
                        ExtraType.DOUBLE -> literal.content.toDoubleOrNull() != null
                        ExtraType.BOOL -> literal.booleanOrNull != null
                        else -> true
                    }
                if (!ok) error("extra", at, "'${literal.content}' is not a valid ${extra.type.key} value")
            }
        }

        private fun checkRequires() {
            val requires = tool.requires ?: return
            val requiresPath = path.key("requires")
            requires.permissions.forEachIndexed { i, permission ->
                if (permission !in p.permissions) {
                    val message = "permission '$permission' is not declared in the pack's `permissions`"
                    error("permission", requiresPath.key("permissions").index(i), message)
                }
            }
            requires.builtins.forEachIndexed { i, builtin ->
                if (builtin !in builtins) {
                    val message = "builtin '$builtin' is not in this engine's catalog"
                    warning("requires", requiresPath.key("builtins").index(i), message)
                }
            }
        }

        private fun checkFallback() {
            tool.fallback.forEachIndexed { i, fallback ->
                val at = path.key("fallback").index(i)
                if (fallback == id) {
                    error("fallback", at, "a tool cannot fall back to itself")
                } else if (!p.toolExists(fallback)) {
                    error("fallback", at, "unknown fallback tool '$fallback'")
                }
            }
        }

        private fun checkParams() {
            tool.params.forEach { (name, spec) ->
                val at = path.key("params").key(name)
                checkList(name, spec, at)
                val prefer = spec.prefer
                if (prefer == TimePrefer.CALENDAR && spec.type != ParamType.DATE) {
                    warning("param", at.key("prefer"), "`prefer: calendar` only affects date params")
                } else if (prefer != null && prefer != TimePrefer.CALENDAR && spec.type != ParamType.TIME &&
                    spec.type != ParamType.DATETIME
                ) {
                    warning(
                        "param",
                        at.key("prefer"),
                        "`prefer: ${prefer.name.lowercase()}` only affects time and datetime params",
                    )
                }
                if (spec.known != null && spec.type !in spec.known.paramTypes) {
                    val types = spec.known.paramTypes.joinToString(" or ") { it.name.lowercase() }
                    val message = "`known: ${spec.known.name.lowercase()}` is of a param of type $types"
                    warning("param", at.key("known"), message)
                }
                // An app is one of the installed ones without saying so.
                if (spec.knownOnly && spec.known == null && spec.type != ParamType.APP) {
                    error("param", at.key("known_only"), "`known_only` needs `known`, the names the value is one of")
                }
                if (spec.asSaid && spec.type !in AS_SAID_TYPES) {
                    val message = "`as_said` only affects datetime, time, text and weekdays params"
                    warning("param", at.key("as_said"), message)
                }
                if (spec.required && spec.default != null) {
                    warning("param", at.key("default"), "a required param with a default is never asked")
                }
                val default = spec.default
                if (default != null) {
                    val problem = ValueChecks.check(spec, default, p.listIds(tool, spec))
                    if (problem != null) error("param", at.key("default"), "default: $problem")
                }
            }
        }

        private fun checkList(name: String, spec: ParamSpec, at: JsonPath) {
            val list = spec.list
            if (spec.type != ParamType.ENUM) {
                if (list != null) error("param", at.key("list"), "`list` is only used with enum params")
                return
            }
            when {
                list == null -> error("param", at, "enum param '$name' needs `list`")
                p.hasList(list) -> Unit
                lexiconAvailable -> error("enum-list", at.key("list"), "unknown list '$list'")
            }
        }

        private fun checkSay() {
            val say = tool.say ?: return
            if (say.he == null && say.heVariants.isNotEmpty()) {
                warning("say", path.key("say"), "`he.variants` without `he`")
            }
        }

        /** At most [MAX_FOLLOWUPS] chips fit under a card; a prefill needs its own `request` to open with. */
        private fun checkFollowUps() {
            val at = path.key("followups")
            if (tool.followups.size > MAX_FOLLOWUPS) {
                error("followups", at, "at most $MAX_FOLLOWUPS follow-ups fit under a card (${tool.followups.size})")
            }
            tool.followups.forEachIndexed { i, followUp ->
                if (followUp.prefill && followUp.request == null) {
                    val message = "`prefill` opens the keyboard with the request; give the follow-up a `request`"
                    warning("followups", at.index(i).key("prefill"), message)
                }
            }
        }

        private fun checkConfirm() {
            if (tool.effectiveConfirm == ConfirmPolicy.ALWAYS) return
            if (isSensitive()) {
                val message = "the tool sends, calls or deletes; use `confirm: always` (required for imported packs)"
                warning("confirm-sensitive", path.key("confirm"), message)
            } else if (passesOnAppData()) {
                val message = "the tool passes what it read from another app on to an intent; use `confirm: always`"
                warning("confirm-sensitive", path.key("confirm"), message)
            }
        }

        /**
         * Data read from another app, with `app.query` or `content.query`, leaves the assistant only after the user saw
         * it (integrations.md §5).
         */
        private fun passesOnAppData(): Boolean {
            val steps = tool.run.steps.orEmpty()
            return steps.any { it.call == APP_QUERY || it.call == CONTENT_QUERY } && steps.any { p.runsIntent(it.call) }
        }

        private fun isSensitive(): Boolean {
            fun sensitive(builtinId: String?): Boolean = builtinId != null &&
                (
                    builtinId in SENSITIVE_BUILTINS ||
                        builtinId.endsWith(".delete") ||
                        builtins[builtinId]?.confirm == ConfirmPolicy.ALWAYS
                    )
            return sensitive(tool.run.builtin) || tool.run.steps.orEmpty().any { sensitive(it.call) }
        }

        private fun checkSentences() {
            val sentences = tool.hebrewSentences
            val covered = HashSet<String>()
            sentences.forEachIndexed { i, sentence ->
                val at = path.key("sentences").key("he").index(i)
                val analysis = SentenceSyntax.analyze(sentence)
                analysis.errors.forEach { error("sentence-syntax", at, it) }
                analysis.warnings.forEach { warning("sentence-syntax", at, it) }
                for (slot in analysis.slots) {
                    if (slot in tool.params) {
                        covered += slot
                    } else {
                        error("sentence-slot", at, "slot {$slot} is not a param of the tool")
                    }
                }
                for (verb in analysis.verbs.filterNot { p.isVerb(it) }.distinct()) {
                    p.undefinedName(at, "undefined verb ~$verb (define it in `lexicon.he.verbs` or nlu-data/he)", id)
                }
                val rules = analysis.rules + analysis.heads.map { it.second }
                for (rule in rules.filterNot { p.isRule(it) }.distinct()) {
                    p.undefinedName(at, "undefined rule <$rule> (define it in `lexicon.he.rules` or nlu-data/he)", id)
                }
                for ((slot, rule) in analysis.heads) {
                    if (tool.params[slot]?.type?.let { it != ParamType.TEXT && it != ParamType.PLACE } == true) {
                        error("sentence-slot", at, "{$slot:$rule}: only a text or a place starts with given words")
                    }
                }
                for (slot in analysis.counted) {
                    if (tool.params[slot]?.type?.let { it != ParamType.INTEGER } == true) {
                        error("sentence-slot", at, "{$slot}: only an integer has a number of digits")
                    }
                }
                checkFreeText(analysis, at)
                val isCondition = tool.kind == ToolKind.TRIGGER || tool.kind == ToolKind.CONDITION
                if (isCondition && TRIGGER_MARKERS.any { sentence.trimStart().startsWith(it) }) {
                    val message = "write trigger sentences without the marker (\"אני מגיע הביתה\", not \"כשאני…\")"
                    warning("trigger-marker", at, message)
                }
            }
            if (sentences.isEmpty()) return
            tool.params.forEach { (name, spec) ->
                if (spec.required && name !in covered && spec.ask == null && spec.default == null) {
                    val message = "required param '$name' is in no sentence and has no `ask`"
                    error("required-param", path.key("params").key(name), message)
                }
            }
        }

        private fun checkNow(now: String, at: JsonPath) {
            if (!isIsoDateTime(now)) error("example", at.key("now"), "'$now' is not an ISO date-time")
        }

        private fun checkFreeText(analysis: SentenceSyntax.Analysis, at: JsonPath) {
            val slots = analysis.minimalPathSlots ?: return
            if (slots.isEmpty()) {
                error("sentence-free-text", at, "the sentence can match empty input")
            } else if (slots.size == 1 &&
                tool.params[slots[0]]?.let { it.type == ParamType.TEXT && it.known == null } == true
            ) {
                val message = "the sentence can be only the free-text slot {${slots[0]}}, which would catch anything"
                error("sentence-free-text", at, message)
            }
        }

        /** What the learned layer learns from beside the examples. It learns only tools that have sentences. */
        private fun checkPhrasings() {
            val at = path.key("phrasings")
            if (tool.phrasings.isEmpty()) return
            if (tool.hebrewSentences.isEmpty()) {
                warning("phrasings", at, "phrasings of a tool without sentences are never learned")
            }
            if (tool.phrasings.size > MAX_PHRASINGS) {
                error("phrasings", at, "at most $MAX_PHRASINGS phrasings for a tool (${tool.phrasings.size})")
            }
            val seen = tool.examples.mapTo(HashSet()) { ParamValues.normalizeText(it.text) }
            val negatives = tool.negatives.mapTo(HashSet()) { ParamValues.normalizeText(it.text) }
            tool.phrasings.forEachIndexed { i, phrasing ->
                val text = ParamValues.normalizeText(phrasing)
                if (text in negatives) error("phrasings", at.index(i), "'$phrasing' is both a phrasing and a negative")
                if (!seen.add(text)) {
                    warning("phrasings", at.index(i), "'$phrasing' is written twice, or is an example already")
                }
            }
        }

        private fun checkExamples() {
            val examplesPath = path.key("examples")
            if (tool.hebrewSentences.isEmpty()) {
                if (tool.examples.isNotEmpty()) {
                    warning("example", examplesPath, "examples of a tool without sentences never match")
                }
                return
            }
            val count = tool.examples.size
            if (count < MIN_EXAMPLES) {
                error("examples-min", examplesPath, "$count example(s); at least $MIN_EXAMPLES are required")
            } else if (count < RECOMMENDED_EXAMPLES) {
                val message = "$count examples; $RECOMMENDED_EXAMPLES or more are recommended"
                warning("examples-recommended", examplesPath, message)
            }
            if (tool.negatives.size < RECOMMENDED_NEGATIVES) {
                val message = "${tool.negatives.size} negative(s); $RECOMMENDED_NEGATIVES or more are recommended"
                warning("negatives-recommended", path.key("negatives"), message)
            }
            val texts = HashSet<String>()
            tool.examples.forEachIndexed { i, example ->
                val at = examplesPath.index(i)
                if (!texts.add(ParamValues.normalizeText(example.text))) {
                    warning("example", at, "duplicate example '${example.text}'")
                }
                example.now?.let { checkNow(it, at) }
                example.params.forEach { (name, value) ->
                    val spec = tool.params[name]
                    val problem =
                        if (spec == null) {
                            "the tool has no param '$name'"
                        } else {
                            ValueChecks.check(spec, value, p.listIds(tool, spec))
                        }
                    if (problem != null) error("example", at.key("params").key(name), problem)
                }
            }
            tool.negatives.forEachIndexed { i, negative ->
                val at = path.key("negatives").index(i)
                if (ParamValues.normalizeText(negative.text) in texts) {
                    error("example", at, "'${negative.text}' is both an example and a negative")
                }
                negative.now?.let { checkNow(it, at) }
            }
        }
    }

    companion object {
        const val MIN_EXAMPLES = 3
        const val RECOMMENDED_EXAMPLES = 10
        const val RECOMMENDED_NEGATIVES = 3

        /** Follow-up chips shown under one result card (pack-format.md §5.9). */
        const val MAX_FOLLOWUPS = 3

        /** Builtins that send, call or delete (docs/skills-system/security.md). */
        val SENSITIVE_BUILTINS = setOf("sms.send")

        /** The app's own providers (`<package>.files`, …). */
        private const val OWN_AUTHORITY = "io.github.efrul.ozersheli"

        /** The engine that knows `run.intent.component`. */
        private val COMPONENT_SINCE = SemVer(0, 3, 0)

        /** The engine that knows the pack's `summary`. */
        private val SUMMARY_SINCE = SemVer(0, 5, 0)

        /** The longest `summary`, in characters: a store's short description (docs/skills-system/pack-format.md §2). */
        const val MAX_SUMMARY = 80

        /** The engine that reads a template that is only an app slot as an installed app's name (stage1-rules §2.3). */
        private val ONLY_APP_SINCE = SemVer(0, 4, 0)

        /** `rows` (§5.10). */
        private val ROWS_SINCE = SemVer(0, 5, 0)

        /** A tool's `ask` (§5.11). */
        private val ASK_SINCE = SemVer(0, 6, 0)

        /** The engine that knows `prefer: calendar` on a date param (stage1-rules §4, U24). */
        private val CALENDAR_SINCE = SemVer(0, 5, 0)

        /** The engine that knows a param's `known`. */
        private val KNOWN_SINCE = SemVer(0, 5, 0)

        /** The kinds of names that came with `known`; the others, and `known_only`, came in [NAMES_SINCE]. */
        private val FIRST_KNOWN = setOf(KnownKind.AUTOMATIONS, KnownKind.PLACES)

        private val NAMES_SINCE = SemVer(0, 6, 0)

        /** The types of a param that `as_said` changes. */
        private val AS_SAID_TYPES = setOf(ParamType.DATETIME, ParamType.TIME, ParamType.TEXT, ParamType.WEEKDAYS)

        /** The engine that knows a param's `as_said`. */
        private val AS_SAID_SINCE = SemVer(0, 5, 0)

        /** The types whose `as_said` came later, and the engine that knows it. */
        private val LATER_AS_SAID_TYPES = setOf(ParamType.TIME, ParamType.WEEKDAYS)
        private val LATER_AS_SAID_SINCE = SemVer(0, 6, 0)

        /** The engine that knows a text that starts with given words, "{title:event_noun}". */
        private val HEADS_SINCE = SemVer(0, 5, 0)

        /** The engine that knows a place that starts with given words. */
        private val PLACE_HEADS_SINCE = SemVer(0, 6, 0)

        /** The engine that knows the mark of what must be said in a sentence (stage1-rules §2.5). */
        private val SAID_SINCE = SemVer(0, 5, 0)

        /** The engine that knows a number of so many digits in a sentence, "{code:4-6}". */
        private val DIGITS_SINCE = SemVer(0, 6, 0)

        /** The engine that knows a tool's `phrasings`. */
        private val PHRASINGS_SINCE = SemVer(0, 6, 0)

        /** Requests in the `phrasings` of one tool: more of them only make the phone learn the pack longer. */
        const val MAX_PHRASINGS = 200

        private val LONE_SLOT = Regex("""^\s*\{([A-Za-z_][A-Za-z0-9_]*)!?\}\s*$""")

        /** The param of [tool] that [template] is alone, when it is of names the device knows: an app, or `known`. */
        fun onlyName(template: String, tool: Tool): ParamSpec? {
            val name = LONE_SLOT.find(template)?.groupValues?.get(1) ?: return null
            return tool.params[name]?.takeIf { it.type == ParamType.APP || it.known != null }
        }

        /** Pack ids under this prefix belong to the project (docs/skills-system/authoring.md). */
        const val RESERVED_PREFIX = "core."

        /** True for ids in the reserved `core.*` namespace. */
        fun isReservedId(packId: String): Boolean = packId.startsWith(RESERVED_PREFIX)

        private val TRIGGER_MARKERS = listOf("כש", "כאשר", "ברגע ש", "בכל פעם ש", "כל פעם ש", "אם ")

        private fun isIsoDateTime(text: String): Boolean = runCatching { LocalDateTime.parse(text) }.isSuccess
    }
}

/** Checks that a literal value fits a param type (defaults, expected values of examples and tests). */
object ValueChecks {
    private val reference = LocalDateTime.of(2026, 1, 1, 12, 0)

    /** An error message, or null when [value] fits [spec]. [listIds] are the item ids of an enum param's list. */
    fun check(spec: ParamSpec, value: JsonElement, listIds: Set<String>?): String? {
        if (value is JsonNull) return null
        val primitive = value as? JsonPrimitive
        val text = primitive?.content?.trim()
        return when (spec.type) {
            ParamType.TIME -> expect(text?.let { ParamValues.parseTime(it) }, "a time such as 07:30")

            ParamType.DATE -> expect(text?.let { ParamValues.parseDate(it, reference) }, "a date such as 2026-12-17")

            ParamType.DATETIME -> expect(
                text?.let { ParamValues.parseDateTime(it, reference) ?: ParamValues.parseDate(it, reference) },
                "a date-time",
            )

            ParamType.DURATION -> expect(ParamValues.parseDurationSeconds(value), "seconds or a duration such as PT10M")

            ParamType.NUMBER, ParamType.PERCENT -> expect(text?.removeSuffix("%")?.toDoubleOrNull(), "a number")

            ParamType.INTEGER -> expect(text?.toLongOrNull(), "an integer")

            ParamType.BOOLEAN -> expect(primitive?.booleanOrNull, "true or false")

            ParamType.WEEKDAYS -> {
                val days = (value as? JsonArray)?.map { (it as? JsonPrimitive)?.content?.toIntOrNull() }
                expect(days?.takeIf { list -> list.all { it != null && it in 1..7 } }, "days 1-7 (Sunday = 1)")
            }

            ParamType.ENUM ->
                when {
                    text == null -> "expected a list item id"
                    listIds != null && text !in listIds -> "'$text' is not in list '${spec.list}': ${listIds.sorted()}"
                    else -> null
                }

            ParamType.CONTACT, ParamType.APP, ParamType.PLACE, ParamType.LIST ->
                expect(primitive ?: value as? JsonObject, "text or an object")

            ParamType.TEXT, ParamType.PHONE, ParamType.URL, ParamType.EXPRESSION -> expect(primitive, "text")
        }
    }

    private fun expect(parsed: Any?, what: String): String? = if (parsed != null) null else "expected $what"
}
