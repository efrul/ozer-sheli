package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.skills.CategoryTree
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.LoadedPack
import io.github.efrul.ozersheli.skills.Pack
import io.github.efrul.ozersheli.skills.PackFileKind
import io.github.efrul.ozersheli.skills.PackOrigin
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.TestCaseKind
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
 * the pack's own test as `ozer test` runs it, so that no example that does not work is shown. [answer] is the answer itself, for a tool that only reads
 * and can be asked here without touching the phone ([SkillsIndex.answer]); null otherwise.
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
 * description when it has none. [icon] is a category icon name ([io.github.efrul.ozersheli.designsystem.icon.OzerIcons.byName]).
 * [tried] is true once history has a request that one of its tools answered.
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
    val tried: Boolean = false,
    /** Every tool id of the pack, for [tried]. */
    val toolIds: List<String> = sentences.map { it.toolId },
    /**
     * Every tool's sentence, also past the [SkillsCatalog.SENTENCES_PER_SKILL] that [sentences] shows: "אפשר גם לומר"
     * ([SkillsCatalog.sentenceFor]) can name any tool of the pack.
     */
    val allSentences: List<SkillSentence> = sentences,
) {
    /** The words a search looks in: name, summary, tools and sentences. */
    internal val searchText: String = (listOf(name, summary) + tools + sentences.map { it.text })
        .joinToString(" ")
        .let(::normalizeForSearch)
}

/** A top-level category of `skills/categories.yaml` that has skills ("לפי נושא"). */
data class SkillTopic(val id: String, val name: String, val icon: String?, val skills: List<String>)

/** A sentence to try, with the skill it belongs to ("שווה לנסות"). */
data class FeaturedSentence(val skill: Skill, val sentence: SkillSentence)

/**
 * Everything the skills screen shows (docs/design/screens.md §8, "מסך שמלמד"), built from the packs in use by
 * [build]. Skills are in the order of their topics, then by name.
 */
class SkillsCatalog(val skills: List<Skill>, val topics: List<SkillTopic>) {
    private val byId = skills.associateBy { it.id }

    fun skill(id: String): Skill? = byId[id]

    /**
     * "שווה לנסות": the first sentence that only reads of each skill, those not tried yet first. Trying one runs it at
     * once, so a sentence that changes something is not offered here.
     */
    val featured: List<FeaturedSentence> = skills
        .mapNotNull { skill ->
            skill.sentences.firstOrNull { it.effect == SentenceEffect.ANSWER }?.let { FeaturedSentence(skill, it) }
        }
        .sortedBy { it.skill.tried }

    /** "עוד לא נוסו": skills with a sentence to say, that no request in history used. */
    val untried: List<Skill> = skills.filter { !it.tried && it.sentences.isNotEmpty() }

    /**
     * The sentence of the tool [toolId], one that passes its pack's tests ("אפשר גם לומר"), also for a tool past the
     * sentences its skill shows; null when none does.
     */
    fun sentenceFor(toolId: String): SkillSentence? =
        skills.firstNotNullOfOrNull { skill -> skill.allSentences.firstOrNull { it.toolId == toolId } }

    fun inTopic(id: String): List<Skill> = topics.firstOrNull { it.id == id }?.skills.orEmpty().mapNotNull(byId::get)

    /** Skills whose name, line, tools or sentences have every word of [query]; all skills for a blank query. */
    fun search(query: String): List<Skill> {
        val words = normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return skills
        return skills.filter { skill -> words.all { it in skill.searchText } }
    }

    /** The same skills, with [Skill.tried] worked out again from the tool ids of history's requests. */
    fun withHistory(usedTools: Set<String>): SkillsCatalog = SkillsCatalog(
        skills.map { skill -> skill.copy(tried = skill.toolIds.any { it in usedTools }) },
        topics,
    )

    companion object {
        /** Examples tried per tool: the first one that passes, in the plural if it can, is the tool's sentence. */
        const val EXAMPLES_PER_TOOL = 3

        /** Sentences a skill shows, one per tool, in the pack's order. */
        const val SENTENCES_PER_SKILL = 6

        /**
         * The catalog of [packs] (the packs in use, as the engine loads them). Each tool's sentence is the first of
         * its first [EXAMPLES_PER_TOOL] examples that [tester] passes without a "did you mean", put in the plural by
         * [plural]; only when none passes so is it the first that passes as written. A tool with none has no sentence,
         * and so does a trigger or a condition, whose examples are parts of an automation and not requests.
         * [usedTools] are the tool ids of history's requests.
         */
        fun build(
            packs: List<InstalledPack>,
            categories: CategoryTree,
            tester: PackTester,
            plural: PluralSentences? = null,
            usedTools: Set<String> = emptySet(),
        ): SkillsCatalog {
            val skills = packs
                .filter { it.pack.tools.any { tool -> tool.hebrewSentences.isNotEmpty() } }
                .map { installed -> skillOf(installed, categories, verified(installed.pack, tester, plural)) }
                .sortedWith(compareBy({ categories.order(it.topic ?: "") }, { it.name }))
            val topics = categories.roots.mapNotNull { root ->
                val ids = skills.filter { it.topic == root.id }.map { it.id }
                ids.takeIf { it.isNotEmpty() }?.let { SkillTopic(root.id, root.he, root.icon, it) }
            }
            return SkillsCatalog(skills, topics).withHistory(usedTools)
        }

        /** The text of each tool's first passing example, by tool id. */
        internal fun verified(pack: Pack, tester: PackTester, plural: PluralSentences?): Map<String, String> {
            // Only the first examples of each tool, and no negatives: what is shown, and not the whole suite. The plural
            // forms go first, so that the first one to pass wins over the examples as written.
            val trimmed = pack.copy(
                tools = pack.tools.filter { it.kind == ToolKind.ACTION || it.kind == ToolKind.QUERY }.map { tool ->
                    val first = tool.examples.take(EXAMPLES_PER_TOOL)
                    val plurals = plural?.let { forms -> first.map { it.copy(text = forms.of(it.text)) } }.orEmpty()
                    tool.copy(examples = (plurals + first).distinctBy { it.text }, negatives = emptyList())
                },
            )
            val loaded = LoadedPack(PackOrigin(pack.id, PackFileKind.YAML, "pack.yaml"), trimmed, null, emptyList())
            return tester.test(loaded).results
                .filter { it.kind == TestCaseKind.EXAMPLE && it.passed && !it.weak && it.toolId != null }
                .groupBy { it.toolId!! }
                .mapValues { (_, results) -> results.first().text }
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
                toolIds = pack.tools.map(Tool::id),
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
    .replace(Regex("[\\u0591-\\u05C7]"), "")
    .map { FINAL_LETTERS[it] ?: it }
    .joinToString("")
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
    .trim()

private val FINAL_LETTERS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')
