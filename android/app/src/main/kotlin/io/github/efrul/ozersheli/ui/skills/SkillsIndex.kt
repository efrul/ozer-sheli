package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.AnswerParts
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.DefaultAssistantEngine
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ValueFields
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * The skills screen's view of the packs in use (docs/design/screens.md §8): the catalog, and the answers of sentences
 * that only read. It loads the packs as the engine does ([EngineFactory.loadRegistry]), tests their examples with the
 * same recognizer, and builds it again when the imported packs change. Nothing here touches the phone: the answers come
 * from an engine of its own, with only the pure builtins (calculations, dates, zmanim) and no intents, in a dry run.
 */
class SkillsIndex(private val graph: AppGraph, private val config: NluConfig = NluConfig()) {
    private class Loaded(
        val revision: Int,
        val registry: SkillRegistry,
        val catalog: SkillsCatalog,
        val answers: Answers,
    )

    private val mutex = Mutex()
    private var loaded: Loaded? = null

    /** The catalog, with [Skill.tried] from history as it is now. */
    suspend fun catalog(): SkillsCatalog {
        val base = load().catalog
        val used = withContext(Dispatchers.IO) { graph.history.all().mapNotNull { it.toolId }.toSet() }
        return base.withHistory(used)
    }

    /** The sentence for "אפשר גם לומר" of the tool [toolId], without the history; null when none passes its tests. */
    suspend fun sentenceFor(toolId: String): String? = load().catalog.sentenceFor(toolId)?.text

    /** [skill] with the answers of its sentences that only read, where they can be worked out here. */
    suspend fun withAnswers(skill: Skill): Skill {
        val answers = load().answers
        return skill.copy(sentences = skill.sentences.map { it.copy(answer = answers.of(it)) })
    }

    private suspend fun load(): Loaded = mutex.withLock {
        val revision = graph.packStore.revision.value
        loaded?.takeIf { it.revision == revision }?.let { return it }
        withContext(Dispatchers.Default) {
            val registry = EngineFactory(graph.context.assets, graph.packStore, config).loadRegistry().registry
            val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, config, strict = false)
            val tester = PackTester(recognizer, config, toolLookup = { registry.tool(it)?.tool })
            val plural = PluralSentences(registry.globalLexicon)
            val catalog = SkillsCatalog.build(registry.packs, registry.categories, tester, plural)
            Loaded(revision, registry, catalog, Answers(graph, registry, recognizer, config))
        }.also { loaded = it }
    }

    /**
     * Answers of sentences whose tool only reads and runs a pure builtin: "מתי השקיעה?" → "שקיעה ב-16:37". The first
     * part of the answer only, as the card's title.
     */
    private class Answers(
        graph: AppGraph,
        private val registry: SkillRegistry,
        recognizer: RuleRecognizer,
        config: NluConfig,
    ) {
        private val pure = PureBuiltins.specs.map { it.id }.toSet()
        private val clock = graph.clock
        private val engine = DefaultAssistantEngine(
            recognizer = recognizer,
            registry = registry,
            builtins = PureBuiltins.all(numbers = HebrewNumbers::parse, place = graph.zmanimPlace),
            launcher = NoIntents,
            clock = clock,
            config = config,
            options = PureBuiltins.engineOptions(
                EngineOptions(
                    fields = ValueFields(zone = {
                        clock.zone
                    }),
                    dryRun = true,
                ),
            ),
        )
        private val cache = HashMap<String, String?>()

        suspend fun of(sentence: SkillSentence): String? {
            if (sentence.effect != SentenceEffect.ANSWER) return null
            if (registry.tool(sentence.toolId)?.tool?.run?.builtin !in pure) return null
            cache[sentence.text]?.let { return it }
            val response = runCatching {
                withContext(Dispatchers.Default) {
                    engine.handle(Request(sentence.text, now = LocalDateTime.now(clock)))
                }
            }.getOrNull()
            // As a card's title: the first part, without its closing period.
            val answer = (response as? Response.Done)?.say?.let { AnswerParts.of(it).first().trimEnd('.') }
            return answer.also { cache[sentence.text] = it }
        }
    }

    private object NoIntents : IntentLauncher {
        override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.NoHandler
    }
}
