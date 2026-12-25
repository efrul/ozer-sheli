package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.AnswerParts
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.PhoneThings
import io.github.efrul.ozersheli.assist.ThingsHere
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.DefaultAssistantEngine
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ValueFields
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.skills.Example
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * The skills screen's view of the packs in use (docs/design/screens.md §8): the catalog, and the answers of sentences
 * that only read. The packs are those the engine loaded ([EngineFactory.loadRegistry]), and again when the imported
 * packs change. The sentences of the packs that came with the app were tested when it was built, so they are there at
 * once; those of other packs are tested here, with the engine's recognizer, which takes a phone a while. Nothing here
 * touches the phone: the answers come from an engine of its own, with only the pure builtins (calculations, dates,
 * zmanim) and no intents, in a dry run.
 */
class SkillsIndex(
    private val graph: AppGraph,
    private val config: NluConfig = NluConfig(),
    private val things: PhoneThings = ThingsHere(graph),
) {
    private val mutex = Mutex()
    private var loaded: Loaded? = null

    /** What [here] gave last, and the revision of the packs it was of. */
    @Volatile
    private var shown: Pair<Int, SkillsCatalog>? = null

    /** The packs as they are read, without the sentences that wait for a test ([catalog]). */
    suspend fun outline(): SkillsCatalog = load().outline

    /** The packs with every sentence that passes its test. */
    suspend fun catalog(): SkillsCatalog = load().let { withContext(Dispatchers.Default) { it.catalog } }

    /**
     * What can be asked on this phone as it is now ([SentencesHere]): what it was the last time, at once, and then as it
     * is. The first time it is the packs whose sentences are known, and then again when those of the other packs were
     * tested.
     */
    fun here(): Flow<SkillsCatalog> = flow {
        val loaded = load()
        val last = shown?.takeIf { (revision, _) -> revision == loaded.revision }?.second
        if (last != null) emit(last)
        if (last == null && !loaded.tested) emit(loaded.here(loaded.outline))
        emit(loaded.here(loaded.catalog).also { shown = loaded.revision to it })
    }.flowOn(Dispatchers.Default)

    /** [skill] with only the sentences that can be asked on this phone, and whether it can do anything here at all. */
    suspend fun here(skill: Skill): Skill = withContext(Dispatchers.Default) { load().let { it.here(skill, it.fit()) } }

    /** The sentence for "אפשר גם לומר" of the tool [toolId]; null when none passes its tests, or can be asked here. */
    suspend fun sentenceFor(toolId: String): String? = withContext(Dispatchers.Default) {
        val loaded = load()
        loaded.catalog.sentenceFor(toolId)?.let { loaded.fit().of(toolId, loaded.examplesOf(it)) }
    }

    /** [skill] with the answers of its sentences that only read, where they can be worked out here. */
    suspend fun withAnswers(skill: Skill): Skill = withContext(Dispatchers.Default) {
        val answers = load().answers
        val all = skill.allSentences.map { it.copy(answer = answers.of(it)) }
        skill.copy(sentences = all.take(skill.sentences.size), allSentences = all)
    }

    private suspend fun load(): Loaded = mutex.withLock {
        val revision = graph.packStore.revision.value
        // It may wait here for the engine, which reads the same packs: on a thread that is there to wait.
        loaded?.takeIf { it.revision == revision } ?: withContext(Dispatchers.IO) {
            Loaded(revision, graph.engineFactory.loadRegistry())
        }.also { loaded = it }
    }

    private inner class Loaded(val revision: Int, private val packs: EngineFactory.Loaded) {
        private val registry = packs.registry
        private val plural = PluralSentences(registry)

        /** Whether [outline] has every sentence: those of the packs in the app were tested before it was built. */
        val tested = registry.packs.all { it.source == PackSource.BUNDLED }

        val outline = SkillsCatalog.build(registry.packs, registry.categories, tester = null, plural)

        val catalog by lazy {
            if (tested) {
                outline
            } else {
                val tester = PackTester(packs.recognizer, config, toolLookup = { registry.tool(it)?.tool })
                SkillsCatalog.build(registry.packs, registry.categories, tester, plural)
            }
        }

        val answers by lazy { Answers(graph, registry, packs.recognizer, config) }

        /** Which tools run here, by the apps that were installed when it was asked: asking of all of them is slow. */
        private var runs: Pair<InstalledApps, ConcurrentHashMap<String, Boolean>>? = null

        /** What can be asked now. It asks the phone, so not on the main thread. */
        suspend fun fit(): SentencesHere {
            val apps = graph.appIndex.installedApps()
            val known = runs?.takeIf { it.first === apps }?.second ?: ConcurrentHashMap<String, Boolean>().also {
                runs = apps to it
            }
            val availability = graph.availability()
            return SentencesHere(registry, availability, things.asNow(), graph.settings.keptAnswers.first()) { tool ->
                known.getOrPut(tool) { availability.runs(tool) }
            }
        }

        suspend fun here(catalog: SkillsCatalog): SkillsCatalog = fit().let { fit -> catalog.fitted { here(it, fit) } }

        suspend fun here(skill: Skill, fit: SentencesHere): Skill {
            val fitting = skill.allSentences.mapNotNull { said ->
                fit.of(said.toolId, examplesOf(said))?.let { said.copy(text = it) }
            }
            return skill.copy(
                sentences = fitting.take(SkillsCatalog.SENTENCES_PER_SKILL),
                allSentences = fitting,
                runsHere = registry.pack(skill.id)?.pack?.tools.orEmpty().any { fit.runs(it.id) },
            )
        }

        /**
         * The examples that [sentence] may be chosen from: the first ones of a tool of the app, and of any other only the
         * one that passed its test.
         */
        fun examplesOf(sentence: SkillSentence): List<Example> {
            val tool = registry.tool(sentence.toolId) ?: return emptyList()
            val first = tool.tool.examples.take(SkillsCatalog.EXAMPLES_PER_TOOL)
            if (tool.source == PackSource.BUNDLED) return first.map { it.copy(text = plural.of(it.text)) }
            return first.filter { it.text == sentence.text || plural.of(it.text) == sentence.text }.take(1)
                .map { it.copy(text = sentence.text) }
        }
    }

    /**
     * Answers of sentences whose tool only reads and runs a pure builtin: "מתי השקיעה?" → "שקיעה ב-16:37". The first
     * part of the answer only, as the card's title.
     */
    private class Answers(
        graph: AppGraph,
        private val registry: SkillRegistry,
        recognizer: Recognizer,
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
                place = graph.zmanimPlace,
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
