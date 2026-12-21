package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.lexicon.AppAliases
import io.github.efrul.ozersheli.nlu.lexicon.KnownNames
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.skills.LexiconParser
import java.nio.file.Path

/** Builds the recognizer for the tools of the loaded packs. */
fun interface RecognizerFactory {
    /**
     * [intents] carry their pack's own lexicon ([IntentSpec.lexicon]); [lexicon] is the global one from `nlu-data/he`.
     * The two are never merged: a pack's verbs, rules and fillers apply only to that pack's templates.
     * Throws [RecognizerUnavailableException] when no recognizer can be built.
     */
    fun create(intents: List<IntentSpec>, lexicon: Lexicon, config: NluConfig): Recognizer
}

/** No recognizer is available to this build of the CLI. */
class RecognizerUnavailableException(message: String) : Exception(message)

/**
 * The parts of the CLI that come from core:nlu, kept in one place: the recognizer, core:nlu's lexicon reader for the
 * global and the pack lexicons, and its number parser. [DEFAULT] uses the stage-1 rules engine ([RuleRecognizer]);
 * tests pass another recognizer.
 *
 * @property recognizers builds the recognizer (`test`, `run`, `bench`).
 * @property lexicons reads the global lexicon directory (`nlu-data/he`).
 * @property packLexicons reads one pack's `lexicon.he` section (JSON text) into that pack's own [Lexicon].
 * @property numbers reads Hebrew number words for `calc.*` and `convert.unit`.
 * @property appNames reads the names of the apps in an `apps.yaml` ([AppAliases]).
 * @property engineName the name benchmark results are stored under.
 */
class NluWiring(
    val recognizers: RecognizerFactory,
    val lexicons: (Path) -> Lexicon = { dir -> LexiconYaml.loadDir(dir) },
    val packLexicons: LexiconParser = LexiconYaml::parse,
    val numbers: (String) -> Double? = HebrewNumbers::parse,
    val appNames: (Path) -> List<String> = { file -> AppAliases.load(file).flatMap { it.names } },
    val knownNames: (Path) -> Map<String, InstalledApps> = { file -> KnownNames.load(file) },
    val engineName: String = "rules",
) {
    companion object {
        const val NOT_WIRED =
            "the rules recognizer (core:nlu RuleRecognizer) is not wired into this build of ozer yet. " +
                "validate and pack work without it; test, run and bench need it " +
                "(tools/cli/src/main/kotlin/io/github/efrul/ozersheli/cli/Wiring.kt)."

        /** What the `ozer` command uses: the stage-1 rules engine. Invalid templates throw (`validate` reports them). */
        val DEFAULT: NluWiring = NluWiring(
            recognizers = RecognizerFactory { intents, lexicon, config -> RuleRecognizer(intents, lexicon, config) },
        )
    }
}
