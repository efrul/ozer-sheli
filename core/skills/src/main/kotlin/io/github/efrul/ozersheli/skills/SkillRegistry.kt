package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.TimePreference
import java.nio.file.Path
import kotlin.io.path.isRegularFile

/**
 * Trust level of a pack (docs/skills-system/security.md). [priority] becomes `IntentSpec.priority`, so on equal
 * scores bundled and official tools win over imported ones.
 */
enum class PackSource(val priority: Int) {
    BUNDLED(2),
    OFFICIAL(1),
    IMPORTED(0),
}

data class InstalledPack(val pack: Pack, val source: PackSource = PackSource.BUNDLED)

/**
 * A tool the registry knows: a pack tool, or a builtin that is callable by id because no pack tool has its id.
 *
 * @property builtin the builtin the tool runs (`run.builtin`), or that it is.
 */
data class RegisteredTool(val tool: Tool, val pack: Pack?, val source: PackSource?, val builtin: BuiltinSpec?) {
    val id: String get() = tool.id

    /** The tool's category, else its pack's. */
    val category: String? get() = tool.category ?: pack?.category

    /** A builtin exposed as a tool (no pack, no sentences). */
    val isImplicitBuiltin: Boolean get() = pack == null

    val priority: Int get() = source?.priority ?: 0
}

/**
 * All tools of the installed packs plus the builtins, with categories and the merged lexicon. Immutable; build a new
 * one when packs change.
 */
class SkillRegistry private constructor(
    val tools: List<RegisteredTool>,
    val packs: List<InstalledPack>,
    val categories: CategoryTree,
    private val mergedLexicon: Lexicon,
    val builtins: Map<String, BuiltinSpec>,
    /** Conflicts found while building (duplicate tool ids, conflicting rules). */
    val issues: List<ValidationIssue>,
) {
    private val byId = tools.associateBy { it.id }

    fun tool(id: String): RegisteredTool? = byId[id]

    operator fun contains(toolId: String): Boolean = toolId in byId

    fun pack(id: String): InstalledPack? = packs.firstOrNull { it.pack.id == id }

    /** Tools in [category], and by default in its subcategories, in category display order. */
    fun toolsInCategory(category: String, includeSubcategories: Boolean = true): List<RegisteredTool> = tools
        .filter { t ->
            val c = t.category ?: return@filter false
            if (includeSubcategories) categories.isWithin(c, category) else c == category
        }.sortedBy { categories.order(it.category!!) }

    fun toolsWithTag(tag: String): List<RegisteredTool> = tools.filter { tag in it.tool.tags }

    /** Pack tools with Hebrew sentences, as the recognizer sees them. Enum lists are qualified (`<packId>/<name>`). */
    fun intentSpecs(): List<IntentSpec> = tools
        .filter { !it.isImplicitBuiltin && it.tool.hebrewSentences.isNotEmpty() }
        .map { registered ->
            val tool = registered.tool
            IntentSpec(
                toolId = tool.id,
                kind = tool.kind.intentKind,
                sentences = tool.hebrewSentences,
                slots =
                tool.params.mapValues { (_, p) ->
                    SlotSpec(
                        type = p.type.slotType,
                        required = p.required,
                        list = p.list?.let { listKey(registered.pack, it) },
                        prefer = p.prefer?.preference ?: TimePreference.FUTURE,
                    )
                },
                priority = registered.priority,
            )
        }

    /** The global lexicon merged with every pack's `lexicon:` section and enum lists. */
    fun lexicon(): Lexicon = mergedLexicon

    /** Lexicon key of an enum list referenced from [pack]: qualified when the pack defines it, else as written. */
    fun listKey(pack: Pack?, name: String): String =
        if (pack != null && name in pack.lists) PackLexicons.listKey(pack.id, name) else name

    /** Entries of the enum list of [param] of [toolId], when it is an enum param. */
    fun listEntries(toolId: String, param: String): List<ListEntry>? {
        val registered = tool(toolId) ?: return null
        val name = registered.tool.params[param]?.list ?: return null
        return mergedLexicon.lists[listKey(registered.pack, name)]
    }

    companion object {
        /**
         * Builds a registry. Tools with the same id: a pack that lists the id in `overrides` wins; otherwise the
         * higher [PackSource] wins (the first on a tie) and the conflict is reported in [issues].
         *
         * @param lexiconParser reads each pack's `lexicon.he` section (core:nlu's parser, or [MinimalLexiconParser]).
         */
        fun build(
            packs: List<InstalledPack>,
            categories: CategoryTree = CategoryTree.EMPTY,
            globalLexicon: Lexicon = Lexicon(),
            builtins: Map<String, BuiltinSpec> = emptyMap(),
            lexiconParser: LexiconParser = MinimalLexiconParser,
        ): SkillRegistry {
            val issues = mutableListOf<ValidationIssue>()
            val candidates = LinkedHashMap<String, MutableList<RegisteredTool>>()
            for (installed in packs) {
                for (tool in installed.pack.tools) {
                    val builtin = tool.run.builtin?.let { builtins[it] }
                    candidates.getOrPut(tool.id) { mutableListOf() } +=
                        RegisteredTool(tool, installed.pack, installed.source, builtin)
                }
            }
            val chosen = ArrayList<RegisteredTool>()
            for ((id, list) in candidates) {
                if (list.size == 1) {
                    chosen += list[0]
                    continue
                }
                val overriding = list.filter { id in it.pack!!.overrides }
                val pool = overriding.ifEmpty { list }
                // Highest source priority wins; on a tie, the pack listed first.
                val winner = pool.maxWith(
                    compareBy<RegisteredTool> {
                        it.priority
                    }.thenByDescending { list.indexOf(it) },
                )
                chosen += winner
                val losers = list.filter { it !== winner && (overriding.isEmpty() || it in overriding) }
                if (losers.isNotEmpty()) {
                    val winnerId = winner.pack!!.id
                    val names = (listOf(winner) + losers).joinToString(", ") { it.pack!!.id }
                    val message = "tool '$id' is defined by several packs ($names); using $winnerId"
                    issues +=
                        ValidationIssue(Severity.WARNING, "duplicate-tool", message, packId = winnerId, toolId = id)
                }
            }
            for ((id, spec) in builtins) {
                if (candidates[id] == null) chosen += RegisteredTool(spec.asTool(), null, null, spec)
            }
            var lexicon = globalLexicon
            val ruleOwners = HashMap<String, String>()
            for (installed in packs) {
                val pack = installed.pack
                val packLexicon = PackLexicons.lexiconOf(pack, lexiconParser)
                for ((rule, body) in packLexicon.rules) {
                    val existing = lexicon.rules[rule]
                    if (existing != null && existing != body) {
                        val owner = ruleOwners[rule] ?: "the global lexicon"
                        issues +=
                            ValidationIssue(
                                Severity.WARNING,
                                "lexicon",
                                "rule <$rule> of ${pack.id} replaces a different definition from $owner",
                                packId = pack.id,
                            )
                    }
                    ruleOwners[rule] = pack.id
                }
                lexicon = lexicon.merge(packLexicon)
            }
            return SkillRegistry(chosen, packs, categories, lexicon, builtins, issues)
        }

        /**
         * Loads every pack under [skillsDir] (see [PackLoader.discover]) and builds a registry from the ones that
         * loaded. Load problems are returned with the registry; validation is separate ([PackValidator]).
         */
        fun fromDirectory(
            skillsDir: Path,
            globalLexicon: Lexicon = Lexicon(),
            builtins: Map<String, BuiltinSpec> = emptyMap(),
            source: PackSource = PackSource.BUNDLED,
            categoriesFile: Path? = skillsDir.resolve("categories.yaml"),
            lexiconParser: LexiconParser = MinimalLexiconParser,
        ): RegistryLoad {
            val loaded = PackLoader.discover(skillsDir).map { PackLoader.load(it) }
            val categories = categoriesFile?.takeIf { it.isRegularFile() }?.let { CategoriesLoader.load(it) }
            val registry =
                build(
                    packs = loaded.mapNotNull { it.pack?.let { pack -> InstalledPack(pack, source) } },
                    categories = categories?.tree ?: CategoryTree.EMPTY,
                    globalLexicon = globalLexicon,
                    builtins = builtins,
                    lexiconParser = lexiconParser,
                )
            return RegistryLoad(registry, loaded, categories?.issues.orEmpty() + loaded.flatMap { it.issues })
        }
    }
}

/** A registry built from a directory, with the loaded packs and their load problems. */
data class RegistryLoad(val registry: SkillRegistry, val packs: List<LoadedPack>, val issues: List<ValidationIssue>)
