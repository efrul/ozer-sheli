package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.skills.CategoryTree
import io.github.efrul.ozersheli.skills.Example
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.LoadedPack
import io.github.efrul.ozersheli.skills.Pack
import io.github.efrul.ozersheli.skills.PackFileKind
import io.github.efrul.ozersheli.skills.PackOrigin
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.Tool
import io.github.efrul.ozersheli.skills.ToolKind

/** Where a skill comes from (docs/design/screens.md §8): inside the app, signed by the project, or imported. */
enum class SkillOrigin { BUILTIN, OFFICIAL, IMPORTED }

/** What trying a sentence does (docs/design/screens.md §8, "מה יקרה"). */
enum class SentenceEffect {
    /** It only reads: it runs at once, and its answer is written under it when it can be worked out here. */
    ANSWER,

    /** It changes something: it runs only after a confirmation. */
    CHANGE,
}

/**
 * A sentence a skill shows under "אפשר לומר": one of a tool's `examples`, in the plural ([PluralSentences]), that passed
 * the pack's own test as `ozer test` runs it, so that no example that does not work is shown. [answer] is the answer
 * itself, for a tool that only reads and can be asked here without touching the phone ([SkillsIndex.withAnswers]); null
 * otherwise.
 */
data class SkillSentence(
    val text: String,
    val toolId: String,
    val toolName: String,
    val effect: SentenceEffect,
    val answer: String? = null,
)

/**
 * One skill: a pack in use, as the skills screen shows it. [summary] is the pack's one line (`summary`), or its
 * description when it has none. [icon] is a category icon name; what is drawn is [skillIcon].
 */
data class Skill(
    val id: String,
    val name: String,
    val summary: String,
    val icon: String?,
    val topic: String?,
    val origin: SkillOrigin,
    val version: String,
    val permissions: List<String>,
    val tools: List<String>,
    val sentences: List<SkillSentence>,
    /**
     * Every tool's sentence, also past the [SkillsCatalog.SENTENCES_PER_SKILL] that [sentences] shows: "אפשר גם לומר"
     * ([SkillsCatalog.sentenceFor]) can name any tool of the pack.
     */
    val allSentences: List<SkillSentence> = sentences,
    /** Whether any of its tools can do something on this phone ([SkillsIndex.here]). */
    val runsHere: Boolean = true,
) {
    /** What the user has to allow for it, in the pack's order; install-time permissions are not among them. */
    val access: List<Access> = Access.of(permissions)

    /** The words a search looks in: name, summary, tools and sentences. */
    internal val searchText: String = (listOf(name, summary) + tools + sentences.map { it.text })
        .joinToString(" ")
        .let(::normalizeForSearch)
}

/** Whether the skill's name, line, tools or sentences have every word of [query]; a blank query matches every skill. */
fun Skill.matches(query: String): Boolean =
    normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }.all { it in searchText }

/** A top-level category of `skills/categories.yaml` that has skills ("לפי נושא"). */
data class SkillTopic(val id: String, val name: String, val icon: String?, val skills: List<String>)

/**
 * Everything "מה אפשר לבקש" and the packs show (docs/design/screens.md §8), built from the packs in use by
 * [build]. Skills are in the order of their topics, then by name.
 */
class SkillsCatalog(val skills: List<Skill>, val topics: List<SkillTopic>) {
    private val byId = skills.associateBy { it.id }

    fun skill(id: String): Skill? = byId[id]

    /**
     * The sentence of the tool [toolId], one that passes its pack's tests ("אפשר גם לומר"), also for a tool past the
     * sentences its skill shows; null when none does.
     */
    fun sentenceFor(toolId: String): SkillSentence? =
        skills.firstNotNullOfOrNull { skill -> skill.allSentences.firstOrNull { it.toolId == toolId } }

    fun inTopic(id: String): List<Skill> = topics.firstOrNull { it.id == id }?.skills.orEmpty().mapNotNull(byId::get)

    /** The catalog with every skill as [change] makes it, without those that are left with nothing to ask. */
    internal suspend fun fitted(change: suspend (Skill) -> Skill): SkillsCatalog {
        val left = skills.map { change(it) }.filter { it.sentences.isNotEmpty() }
        val ids = left.mapTo(HashSet()) { it.id }
        return SkillsCatalog(
            left,
            topics.map { it.copy(skills = it.skills.filter(ids::contains)) }.filter { it.skills.isNotEmpty() },
        )
    }

    /** The skills that match [query] ([matches]); all skills for a blank query. */
    fun search(query: String): List<Skill> = skills.filter { it.matches(query) }

    companion object {
        /** Examples tried per tool: the first one that passes, in the plural if it can, is the tool's sentence. */
        const val EXAMPLES_PER_TOOL = 3

        /** Sentences a skill shows, one per tool, in the pack's order. */
        const val SENTENCES_PER_SKILL = 6

        /**
         * The catalog of [packs] (the packs in use, as the engine loads them). A tool's sentence is its first example, in
         * the plural by [plural]. In a pack that came with the app it was tested before the app was built, and is shown as
         * it is. In any other pack it is the first of [EXAMPLES_PER_TOOL] that [tester] passes without a "did you mean",
         * in the plural or else as written; a tool with none has no sentence, and without a [tester] none has one yet.
         */
        fun build(
            packs: List<InstalledPack>,
            categories: CategoryTree,
            tester: PackTester?,
            plural: PluralSentences? = null,
        ): SkillsCatalog {
            val skills = packs
                .filter { it.pack.tools.any { tool -> tool.hebrewSentences.isNotEmpty() } }
                .map { installed ->
                    val sentences = when {
                        installed.source == PackSource.BUNDLED && plural != null -> written(installed.pack, plural)
                        tester != null -> verified(installed.pack, tester, plural)
                        else -> emptyMap()
                    }
                    skillOf(installed, categories, sentences)
                }
                .sortedWith(compareBy({ categories.order(it.topic ?: "") }, { it.name }))
            val topics = categories.roots.mapNotNull { root ->
                val ids = skills.filter { it.topic == root.id }.map { it.id }
                ids.takeIf { it.isNotEmpty() }?.let { SkillTopic(root.id, root.he, root.icon, it) }
            }
            return SkillsCatalog(skills, topics)
        }

        /** The text of each tool's first example, in the plural, by tool id. */
        internal fun written(pack: Pack, plural: PluralSentences): Map<String, String> =
            askable(pack).associate { it.id to plural.of(it.examples.first().text) }

        /** The text of each tool's first passing example, by tool id. The plural forms are tried before the others. */
        internal fun verified(pack: Pack, tester: PackTester, plural: PluralSentences?): Map<String, String> =
            askable(pack).mapNotNull { tool ->
                val first = tool.examples.take(EXAMPLES_PER_TOOL)
                val plurals = plural?.let { forms -> first.map { it.copy(text = forms.of(it.text)) } }.orEmpty()
                (plurals + first).distinctBy { it.text }
                    .firstOrNull { passes(pack, tool, it, tester) }
                    ?.let { tool.id to it.text }
            }.toMap()

        /** The tools with a sentence to say. The examples of a trigger or a condition are parts of an automation. */
        private fun askable(pack: Pack): List<Tool> = pack.tools.filter {
            (it.kind == ToolKind.ACTION || it.kind == ToolKind.QUERY) &&
                it.hebrewSentences.isNotEmpty() &&
                it.examples.isNotEmpty()
        }

        private fun passes(pack: Pack, tool: Tool, example: Example, tester: PackTester): Boolean {
            val only = pack.copy(tools = listOf(tool.copy(examples = listOf(example), negatives = emptyList())))
            val loaded = LoadedPack(PackOrigin(pack.id, PackFileKind.YAML, "pack.yaml"), only, null, emptyList())
            return tester.test(loaded).results.single().let { it.passed && !it.weak }
        }

        private fun skillOf(
            installed: InstalledPack,
            categories: CategoryTree,
            sentences: Map<String, String>,
        ): Skill {
            val pack = installed.pack
            val category = pack.category ?: pack.tools.firstNotNullOfOrNull { it.category }
            val lineage = category?.let(categories::lineage).orEmpty()
            val all = pack.tools.mapNotNull { tool ->
                sentences[tool.id]?.let { SkillSentence(it, tool.id, tool.name.text, effectOf(tool)) }
            }
            return Skill(
                id = pack.id,
                name = pack.name.text,
                summary = (pack.summary ?: pack.description)?.text.orEmpty(),
                icon = lineage.firstNotNullOfOrNull { it.icon },
                topic = lineage.lastOrNull()?.id,
                origin = when (installed.source) {
                    PackSource.BUNDLED -> SkillOrigin.BUILTIN
                    PackSource.OFFICIAL -> SkillOrigin.OFFICIAL
                    PackSource.IMPORTED -> SkillOrigin.IMPORTED
                },
                version = pack.version,
                permissions = pack.permissions,
                tools = pack.tools.filter { it.hebrewSentences.isNotEmpty() }.map { it.name.text },
                sentences = all.take(SENTENCES_PER_SKILL),
                allSentences = all,
            )
        }

        private fun effectOf(tool: Tool): SentenceEffect =
            if (tool.kind == ToolKind.QUERY) SentenceEffect.ANSWER else SentenceEffect.CHANGE
    }
}

/**
 * Lower case, without niqqud, geresh or punctuation, single spaces, and final letters as the others: what search
 * compares, so that "תכוון" finds "תכוונו".
 */
fun normalizeForSearch(text: String): String = text
    .lowercase()
    .replace(NIQQUD, "")
    .map { FINAL_LETTERS[it] ?: it }
    .joinToString("")
    .replace(NOT_A_WORD, " ")
    .trim()

private val NIQQUD = Regex("[\\u0591-\\u05C7]")
private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}]+")
private val FINAL_LETTERS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')
