package io.github.efrul.ozersheli.cli

import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.system.exitProcess

/** Entry point of the `ozer` command (docs/dev/setup.md). */
fun main(args: Array<String>) {
    val code = Cli(Console.system()).run(args.toList())
    exitProcess(code)
}

/** Exit codes of every command. */
object ExitCode {
    const val OK = 0

    /** Validation errors, failed tests, a benchmark regression, an unreadable file. */
    const val FAILURE = 1

    /** A mistake on the command line. */
    const val USAGE = 2
}

/** Where commands write: normal output and diagnostics. Always UTF-8, whatever the locale. */
class Console(val out: PrintStream, val err: PrintStream) {
    companion object {
        fun system(): Console = Console(utf8(FileDescriptor.out), utf8(FileDescriptor.err))

        private fun utf8(descriptor: FileDescriptor) = PrintStream(FileOutputStream(descriptor), true, Charsets.UTF_8)
    }
}

/**
 * The `ozer` command line: `validate`, `test`, `run`, `pack`, `bench` and `learn`.
 *
 * Paths on the command line are relative to [workingDir]; default locations (`skills/`, `nlu-data/he/`…) are relative
 * to the repository root when the working directory is inside the repository. [wiring] supplies the parts that come
 * from core:nlu.
 */
class Cli(
    private val console: Console,
    workingDir: Path = Path.of("").toAbsolutePath(),
    private val wiring: NluWiring = NluWiring.DEFAULT,
) {
    private val workspace = Workspace.find(workingDir)

    /** Runs one command and returns its exit code ([ExitCode]). Never calls `exitProcess`. */
    fun run(args: List<String>): Int {
        val command = args.firstOrNull()
        val rest = args.drop(1)
        return try {
            when (command) {
                null -> {
                    console.err.println(Help.MAIN)
                    ExitCode.USAGE
                }

                "-h", "--help", "help" -> help(rest.firstOrNull())

                "--version", "version" -> {
                    console.out.println("ozer $VERSION")
                    ExitCode.OK
                }

                else -> {
                    val spec = Help.options(command) ?: throw UsageException("unknown command '$command'")
                    val arguments = Arguments.parse(rest, spec)
                    if (arguments.flag("help")) return help(command)
                    val env = CommandEnv(console, workspace, wiring, arguments)
                    when (command) {
                        "validate" -> ValidateCommand(env).run()
                        "test" -> TestCommand(env).run()
                        "run" -> RunCommand(env).run()
                        "pack" -> PackCommand(env).run()
                        "bench" -> BenchCommand(env).run()
                        "learn" -> LearnCommand(env).run()
                        else -> throw UsageException("unknown command '$command'")
                    }
                }
            }
        } catch (e: UsageException) {
            console.err.println("ozer: ${e.message}")
            console.err.println("Run 'ozer --help' for usage.")
            ExitCode.USAGE
        } catch (e: CliFailure) {
            console.err.println("ozer: ${e.message}")
            ExitCode.FAILURE
        }
    }

    private fun help(command: String?): Int {
        val text = command?.let { Help.command(it) ?: throw UsageException("unknown command '$it'") } ?: Help.MAIN
        console.out.println(text)
        return ExitCode.OK
    }

    companion object {
        /** The version in the jar manifest; `dev` when running from classes. */
        val VERSION: String = Cli::class.java.`package`?.implementationVersion ?: "dev"
    }
}

/** What every command gets: where to write, where it runs, the core:nlu parts and its arguments. */
class CommandEnv(val console: Console, val workspace: Workspace, val wiring: NluWiring, val args: Arguments) {
    val project: Project = Project(workspace, wiring, args)
}
