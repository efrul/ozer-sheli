package io.github.efrul.ozersheli.cli

/** Usage texts and the options of each command. */
object Help {
    private val CONTEXT = setOf("packs", "categories", "lexicon")

    private val BENCH =
        setOf("data", "baseline", "report", "out", "rows", "pack", "learned", "added", "guesses", "decisions")

    private val OPTIONS = mapOf(
        "validate" to OptionSpec(flags = setOf("strict"), values = CONTEXT),
        "test" to OptionSpec(flags = setOf("verbose"), values = CONTEXT, aliases = mapOf("-v" to "verbose")),
        "run" to OptionSpec(
            flags = setOf("json"),
            values = CONTEXT + setOf("now", "learned", "requests"),
            repeated = setOf("alt", "reply"),
        ),
        "pack" to OptionSpec(values = CONTEXT + setOf("out-dir", "sign-key"), aliases = mapOf("-o" to "out-dir")),
        "bench" to OptionSpec(
            flags = setOf("noise", "verbose"),
            values = CONTEXT + BENCH,
            aliases = mapOf("-v" to "verbose"),
        ),
        "learn" to OptionSpec(
            values = CONTEXT + setOf("out-dir", "phrasings", "lines"),
            aliases = mapOf("-o" to "out-dir"),
        ),
    )

    /** The options of [command], or null for an unknown command. */
    fun options(command: String): OptionSpec? = OPTIONS[command]

    val MAIN: String =
        """
        ozer: tools for Ozer Sheli skill packs (docs/dev/setup.md)

        Usage: ozer <command> [options]

        Commands:
          validate [paths...] [--strict]     check packs against the format and quality rules
          test [paths...]                    run the examples, negatives and tests.yaml of packs
          run "<text>" [--now T] [--alt "<text>"]... [--reply "<text>"]... [--learned DIR] [--json]
                                             show what the assistant understands and would do (dry run)
          pack <dir>... [-o DIR] [--sign-key FILE]
                                             build .ozpack archives
          bench [--baseline FILE] [--report FILE] [--out FILE] [--pack ID] [--noise]
                                             run the NLU benchmark (nlu-data/benchmark/he)
          learn -o DIR                       learn the network of the learned layer, as the build of the app does

        Options of every command:
          --packs DIR        installed packs (default: skills/ of the repository)
          --categories FILE  category tree (default: skills/categories.yaml)
          --lexicon DIR      global lexicon (default: nlu-data/he/)
          -h, --help         help for a command: ozer help <command>

        Exit codes: 0 success, 1 failures (errors, failed tests, a benchmark regression), 2 usage error.
        """.trimIndent()

    private val COMMANDS = mapOf(
        "validate" to
            """
            Usage: ozer validate [paths...] [--strict]

            Checks packs (pack directories, pack.yaml or pack.json files, .ozpack archives, or folders of them;
            default: skills/) against the ozer-pack/1 schema and the quality rules of
            docs/skills-system/pack-format.md §8. The installed packs (--packs) are the context for tool ids,
            steps and fallbacks. Packs under the repository's skills/ may use the reserved core.* ids.

              --strict   treat warnings as errors (CI runs this)
            """.trimIndent(),
        "test" to
            """
            Usage: ozer test [paths...] [-v]

            Runs every example, negative and tests.yaml case of the packs at paths (default: skills/) against the
            recognizer, with all installed packs loaded. Examples without "now" use 2026-12-16T12:00.

              -v, --verbose   also list passed and weak cases
            """.trimIndent(),
        "run" to
            """
            Usage: ozer run "<text>" [--now T] [--alt "<text>"]... [--reply "<text>"]... [--learned DIR] [--json]

            Shows what the recognizer understands and what the assistant would do, without doing it: pure
            builtins (calc, dates, Hebrew calendar, zmanim) really run; platform builtins and intents are only
            printed. A request that needs confirmation is shown, then confirmed.

              --now T        the time of the request (2026-12-16T08:00 or 2026-12-16; default: now)
              --alt TEXT     another speech hypothesis (repeatable)
              --reply TEXT   what is said next, in order (repeatable): an answer to the assistant's
                             question ("באילו ימים?" → "ביום שלישי"), or a new request
              --learned DIR  with the learned layer, as in the app: DIR is what `ozer learn` wrote
              --requests FILE
                             instead of one request, every line of FILE, each on its own: a request, and
                             after tabs what is said next. Prints one line for each, in short
              --json         print one JSON document
            """.trimIndent(),
        "pack" to
            """
            Usage: ozer pack <dir>... [-o DIR] [--sign-key FILE]

            Validates each pack and writes DIR/<id>-<version>.ozpack: the pack directory zipped, with the
            canonical pack.json and, when signed, SIGNATURE (Ed25519 over pack.json). Archives are reproducible.

              -o, --out-dir DIR    output directory (default: dist/)
              --sign-key FILE      Ed25519 private key, PEM (PKCS#8) as written by
                                   `openssl genpkey -algorithm ed25519`
            """.trimIndent(),
        "bench" to
            """
            Usage: ozer bench [--data DIR] [--baseline FILE] [--report FILE] [--out FILE] [--rows FILE] [--pack ID]
                              [--noise] [--learned DIR] [--decisions DIR [--guesses DIR]]
                   ozer bench --added DIR --learned DIR [-v]

            Runs the NLU benchmark (docs/nlu/evaluation.md) with all installed packs: intent accuracy, slot F1,
            exact match, correct rejection, plans and latency, by intent and by tag. Compound lines tagged
            "future" are reported apart and are not scored. With a baseline, a drop of more than one point in any
            metric or intent fails (exit code 1).

              --data DIR       benchmark files, *.jsonl (default: nlu-data/benchmark/he)
              --baseline FILE  results to compare with (default: nlu-data/benchmark/baseline.json, or the
                               baseline.json in the --data folder; only if present)
              --report FILE    write a Markdown report
              --out FILE       write the results as JSON (to update the baseline, or for nlu-data/benchmark/results/)
              --rows FILE      write what the rules read in every line but the compound ones, as JSONL
                               (for tools/nlu-eval/rules_and_model.py)
              --pack ID        only the lines of one pack's tools (and every out-of-scope line)
              --noise          add a noisy variant of every line (typos and speech errors; intent only)
              --learned DIR    also report what the assistant does with the learned layer (docs/nlu/learned-layer.md
                               §6), how often it finds the free text of a request, and what the app would do with
                               every line: DIR is what `ozer learn` wrote
              --decisions DIR  write what the assistant does with every line but the compound ones, as JSONL: with the
                               rules alone, and with the learned layer
              --guesses DIR    and also with guesses that were made elsewhere, a file for each guesser
                               (for tools/nlu-eval/net_and_model.py)
              --added DIR      instead of all that: how well skills are understood that are added to the network of
                               --learned. DIR has their packs, and requests for them (nlu-data/benchmark/added)
              -v, --verbose    print every failed line, or every added skill
            """.trimIndent(),
        "learn" to
            """
            Usage: ozer learn -o DIR [--phrasings DIR] [--lines FILE]

            Learns the network of the learned layer (docs/nlu/learned-layer.md §3) from the examples and sentences
            of the installed packs and from nlu-data/phrasings. It takes about half a minute, and the same input always
            gives the same files: net.bin, the network; values.bin, which finds the free text of a request (§5); and
            lines.tsv, a few of the requests of every tool, which a phone learns an added skill against. The build of
            the app runs it.

              -o, --out-dir DIR  where the files are written
              --phrasings DIR    the written requests (default: nlu-data/phrasings)
              --lines FILE       also write every request that it learned from, for the scripts of tools/nlu-eval
            """.trimIndent(),
    )

    /** The help of [command], or null for an unknown command. */
    fun command(command: String): String? = COMMANDS[command]
}
