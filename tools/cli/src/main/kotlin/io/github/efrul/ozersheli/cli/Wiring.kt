package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.HebrewNumberWords
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.skills.LexiconParser
import io.github.efrul.ozersheli.skills.MinimalLexiconParser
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
 * The parts of the CLI that come from core:nlu, kept in one place. [DEFAULT] uses the stage-1 rules engine
 * ([RuleRecognizer]), core:nlu's lexicon reader for both the global and the pack lexicons, and its number parser;
 * tests can pass another wiring.
 *
 * @property recognizers builds the recognizer (`test`, `run`, `bench`).
 * @property lexicons reads the global lexicon directory (`nlu-data/he`).
 * @property packLexicons reads one pack's `lexicon.he` section (JSON text) into that pack's own [Lexicon].
 * @property numbers reads Hebrew number words for `calc.*` and `convert.unit`.
 * @property engineName the name benchmark results are stored under.
 */
class NluWiring(
    val recognizers: RecognizerFactory,
    val lexicons: (Path) -> Lexicon = LexiconFiles::load,
    val packLexicons: LexiconParser = MinimalLexiconParser,
    val numbers: (String) -> Double? = HebrewNumberWords::parse,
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
            lexicons = { dir -> LexiconYaml.loadDir(dir) },
            packLexicons = LexiconYaml::parse,
            numbers = HebrewNumbers::parse,
        )
    }
}
