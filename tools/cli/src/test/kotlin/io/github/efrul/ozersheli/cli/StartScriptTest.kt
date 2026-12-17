package io.github.efrul.ozersheli.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists

/** Runs the installed `ozer` start script (`installDist`), as CI and people run it. */
class StartScriptTest {
    @TempDir
    lateinit var dir: Path

    private val script: Path? = System.getProperty("ozer.home")?.let { Path.of(it, "bin", "ozer") }

    @Test
    fun `the installed script starts the CLI`() {
        val (exit, output) = ozer(listOf("--version"), locale = "C.UTF-8")
        assertEquals(ExitCode.OK, exit, output)
        assertTrue(output.lines().any { it.startsWith("ozer ") }, output)
    }

    @Test
    fun `Hebrew arguments survive a C locale`() {
        // Under LANG=C the JVM would decode the argument as U+FFFD; the script switches to C.UTF-8.
        val (exit, output) = ozer(listOf("validate", "חבילה-שאין"), locale = "C")
        assertEquals(ExitCode.FAILURE, exit, output)
        assertTrue("חבילה-שאין: no such file or directory" in output, output)
    }

    /**
     * Runs the script with [args] under the [locale]. The arguments go through `printf` octal escapes: this JVM may
     * itself run under a C locale, and would then hand "?" to the child process instead of the Hebrew bytes.
     */
    private fun ozer(args: List<String>, locale: String): Pair<Int, String> {
        val script = script
        assumeTrue(script != null && script.exists() && !System.getProperty("os.name").startsWith("Windows"))
        val words = args.joinToString(" ") { arg ->
            val octal = arg.toByteArray(Charsets.UTF_8).joinToString("") { "\\%03o".format(it.toInt() and 0xff) }
            "\"$(printf '$octal')\""
        }
        val builder = ProcessBuilder("sh", "-c", "exec \"\$0\" $words", script.toString())
            .directory(dir.toFile())
            .redirectErrorStream(true)
        builder.environment().apply {
            remove("LC_ALL")
            remove("LC_CTYPE")
            put("LANG", locale)
            put("JAVA_HOME", System.getProperty("java.home"))
        }
        val process = builder.start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(process.waitFor(2, TimeUnit.MINUTES), "ozer did not finish")
        return process.exitValue() to output
    }
}
