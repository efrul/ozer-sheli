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
 * All tools of the installed packs plus the builtins, with categories and lexicons. Immutable; build a new one when
 * packs change.
 *
 * Lexicon scope (docs/skills-system/pack-format.md §3): a pack's `lexicon:` and `lists:` apply only to that pack's own
 * sentences. Each [IntentSpec] carries its pack's lexicon ([IntentSpec.lexicon]), which the recognizer overlays on the
 * global lexicon ([Lexicon.overlay]); pack lexicons are never merged into the global one, so two packs may define the
 * same rule or list name.
 */
class SkillRegistry private constructor(
    val tools: List<RegisteredTool>,
    val packs: List<InstalledPack>,
    val categories: CategoryTree,
    /** The global lexicon (`nlu-data/he`), as given to [build]. Pack lexicons are not in it. */
    val globalLexicon: Lexicon,
    private val packLexicons: Map<String, Lexicon>,
    val builtins: Map<String, BuiltinSpec>,
    /** Conflicts found while building (duplicate tool ids, imported packs with reserved ids). */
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

    /**
     * Pack tools with Hebrew sentences, as the recognizer sees them. Every tool of a pack gets the same [Lexicon]
     * instance of that pack ([packLexicon]); enum lists keep the names written in the pack.
     */
    fun intentSpecs(): List<IntentSpec> = tools
        .filter { !it.isImplicitBuiltin && it.tool.hebrewSentences.isNotEmpty() }
        .map { registered ->
            val tool = registered.tool
            IntentSpec(
                toolId = tool.id,
                kind = tool.kind.intentKind,
                sentences = tool.hebrewSentences,
                slots = tool.params.mapValues { (_, p) ->
                    SlotSpec(
                        type = p.type.slotType,
                        required = p.required,
                        list = p.list,
                        prefer = p.prefer?.preference ?: TimePreference.FUTURE,
                        known = p.known?.key,
                        knownOnly = p.knownOnly,
                        asSaid = p.asSaid,
                        asked = p.ask != null || p.default != null,
                        which = !p.required && p.ask != null && p.default == null && p.type == ParamType.TEXT,
                    )
                },
                priority = registered.priority,
                lexicon = packLexicon(registered.pack!!.id),
                names = listOfNotNull(tool.name.he),
                asksFirst = tool.confirm == ConfirmPolicy.ALWAYS,
                restorable = tool.run.builtin?.let { builtins[it] }?.restorable == true,
            )
        }

    /** The pack's own lexicon: its `lexicon.he` section and its `lists`, or an empty lexicon. */
    fun packLexicon(packId: String): Lexicon = packLexicons[packId] ?: EMPTY_LEXICON

    /** The lexicon that the sentences of pack [packId] are matched with: the global one overlaid with the pack's. */
    fun lexiconFor(packId: String): Lexicon = globalLexicon.overlay(packLexicon(packId))

    /** [lexiconFor] the pack of [toolId]; the global lexicon for implicit builtins and unknown ids. */
    fun lexiconForTool(toolId: String): Lexicon = tool(toolId)?.pack?.let { lexiconFor(it.id) } ?: globalLexicon

    /** Entries of the enum list of [param] of [toolId], as the tool's pack sees them. */
    fun listEntries(toolId: String, param: String): List<ListEntry>? {
        val name = tool(toolId)?.tool?.params?.get(param)?.list ?: return null
        return lexiconForTool(toolId).lists[name]
    }

    companion object {
        /**
         * Builds a registry. Tools with the same id: a pack that lists the id in `overrides` wins; otherwise the
         * higher [PackSource] wins (the first on a tie) and the conflict is reported in [issues]. Imported packs with
         * reserved ids (`core.*`) are left out.
         *
         * @param globalLexicon the lexicon of `nlu-data/he`.
         * @param lexiconParser reads each pack's `lexicon.he` section (core:nlu's parser, or [MinimalLexiconParser]).
         * @param names the names the device knows, for the items of lists that stand for them ([ListItem.known]).
         */
        fun build(
            packs: List<InstalledPack>,
            categories: CategoryTree = CategoryTree.EMPTY,
            globalLexicon: Lexicon = Lexicon(),
            builtins: Map<String, BuiltinSpec> = emptyMap(),
            lexiconParser: LexiconParser = MinimalLexiconParser,
            names: Map<KnownKind, List<KnownName>> = emptyMap(),
        ): SkillRegistry {
            val issues = mutableListOf<ValidationIssue>()
            val kept = packs.filter { installed ->
                val reserved = installed.source == PackSource.IMPORTED && PackValidator.isReservedId(installed.pack.id)
                if (reserved) {
                    val message = "imported pack '${installed.pack.id}' uses a reserved id; it was not loaded"
                    issues += ValidationIssue(Severity.ERROR, "pack-id", message, packId = installed.pack.id)
                }
                !reserved
            }.map { it.copy(pack = NamedItems.fill(it.pack, names)) }
            val candidates = LinkedHashMap<String, MutableList<RegisteredTool>>()
            for (installed in kept) {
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
            val packLexicons = kept.associate { it.pack.id to PackLexicons.lexiconOf(it.pack, lexiconParser) }
            val lexicon = NamedItems.known(globalLexicon, names)
            return SkillRegistry(chosen, kept, categories, lexicon, packLexicons, builtins, issues)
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
            names: Map<KnownKind, List<KnownName>> = emptyMap(),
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
                    names = names,
                )
            return RegistryLoad(registry, loaded, categories?.issues.orEmpty() + loaded.flatMap { it.issues })
        }
    }
}

private val EMPTY_LEXICON = Lexicon()

/** A registry built from a directory, with the loaded packs and their load problems. */
data class RegistryLoad(val registry: SkillRegistry, val packs: List<LoadedPack>, val issues: List<ValidationIssue>)
