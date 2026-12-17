package io.github.efrul.ozersheli.cli

/** A mistake on the command line: printed with a usage hint, exit code 2. */
class UsageException(message: String) : Exception(message)

/** A failure that is not a usage mistake (an unreadable file, no recognizer): exit code 1. */
class CliFailure(message: String) : Exception(message)

/**
 * The options a command accepts, by long name without dashes. `--help` and `-h` are always accepted.
 *
 * @property flags options without a value (`--strict`).
 * @property values options with one value (`--now 2026-12-16T08:00`, `--now=…`); the last one wins.
 * @property repeated options that may be given several times (`--alt "…" --alt "…"`).
 * @property aliases short forms (`-o`) to long names (`out-dir`).
 */
class OptionSpec(
    val flags: Set<String> = emptySet(),
    val values: Set<String> = emptySet(),
    val repeated: Set<String> = emptySet(),
    val aliases: Map<String, String> = emptyMap(),
)

/** Parsed command arguments: positionals in order, flags and option values by long name. */
class Arguments(
    val positionals: List<String>,
    private val flags: Set<String>,
    private val values: Map<String, List<String>>,
) {
    fun flag(name: String): Boolean = name in flags

    fun value(name: String): String? = values[name]?.lastOrNull()

    fun values(name: String): List<String> = values[name].orEmpty()

    companion object {
        /**
         * Parses [args] by [spec]. `--` ends the options, so a text that starts with `-` can follow it.
         * Throws [UsageException] for unknown options, missing values and values given to flags.
         */
        fun parse(args: List<String>, spec: OptionSpec): Arguments {
            val positionals = ArrayList<String>()
            val flags = HashSet<String>()
            val values = LinkedHashMap<String, MutableList<String>>()
            var i = 0
            var optionsEnded = false
            while (i < args.size) {
                val arg = args[i++]
                if (optionsEnded || arg == "-" || !arg.startsWith("-")) {
                    positionals += arg
                    continue
                }
                if (arg == "--") {
                    optionsEnded = true
                    continue
                }
                val inline = if (arg.startsWith("--") && '=' in arg) arg.substringAfter('=') else null
                val written = if (inline != null) arg.substringBefore('=') else arg
                val name = when {
                    written == "-h" -> "help"
                    written in spec.aliases -> spec.aliases.getValue(written)
                    written.startsWith("--") -> written.removePrefix("--")
                    else -> throw UsageException("unknown option '$written'")
                }
                when (name) {
                    "help" -> flags += name

                    in spec.flags -> {
                        if (inline != null) throw UsageException("option '--$name' takes no value")
                        flags += name
                    }

                    in spec.values, in spec.repeated -> {
                        val value =
                            inline ?: args.getOrNull(i++) ?: throw UsageException("option '--$name' needs a value")
                        if (name in spec.values) {
                            values[name] = mutableListOf(value)
                        } else {
                            values.getOrPut(name) { mutableListOf() } += value
                        }
                    }

                    else -> throw UsageException("unknown option '$written'")
                }
            }
            return Arguments(positionals, flags, values)
        }
    }
}
