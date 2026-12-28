package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The project's own packs with the real recognizer: a dialog as the phone has it, with nothing run but [builtins].
 * [restorable] are the ids of the builtins whose change can be put back.
 */
internal class PacksFixture(
    vararg packs: String,
    known: Map<String, List<String>> = emptyMap(),
    restorable: List<String> = emptyList(),
    builtins: List<Builtin> = emptyList(),
    automations: AutomationSink? = null,
) {
    private val lexicon = LexiconYaml.loadDir(Path.of("../../nlu-data/he"))
    private val registry = SkillRegistry.build(
        packs.map { InstalledPack(PackLoader.load(Path.of("../../skills", it)).pack!!) },
        globalLexicon = lexicon,
        builtins = restorable.associateWith { BuiltinSpec(it, restorable = true) },
        lexiconParser = LexiconYaml::parse,
    )
    private val names = known.mapValues { InstalledApps(it.value) }

    private val recognizer = RuleRecognizer(registry.intentSpecs(), lexicon, NluConfig())

    val engine = DefaultAssistantEngine(
        recognizer,
        registry,
        builtins,
        RecordingLauncher(),
        clock = Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()),
        options = EngineOptions(known = { names }, automations = automations),
    )

    /** The parts of [text], as they are read before the engine asks or runs anything. */
    fun parts(text: String): CompoundInterpretation? = recognizer.recognizeCompound(text, RecognitionContext(now = NOW))

    suspend fun say(text: String): Response = engine.handle(Request(text, now = NOW))

    /** The tool that the last request was read as. */
    val tool: String? get() = engine.lastUnderstood()?.toolId

    /** What the last request was read as, in words. */
    val read: String? get() = engine.lastUnderstood()?.summary

    companion object {
        val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 16, 14, 0)
    }
}
