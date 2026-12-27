package io.github.efrul.ozersheli.assist

import android.content.res.AssetManager
import android.os.Process
import android.util.Log
import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.nlu.ValueSpan
import io.github.efrul.ozersheli.nlu.learned.AddedLearner
import io.github.efrul.ozersheli.nlu.learned.AddedTools
import io.github.efrul.ozersheli.nlu.learned.LearnedTools
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.nlu.learned.ValueNet
import io.github.efrul.ozersheli.skills.MADE_REQUESTS_ADDED
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.learningLines
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * The learned layer of this phone (docs/nlu/learned-layer.md §3): the network that the APK carries (`assets/nlu/learned`,
 * learned by the learnTools task), and next to it the tools of imported packs, which the phone learns by itself.
 *
 * All of it happens in the background, so the engine never waits for it: until the network is read, for a moment after
 * the start, the rules are alone. A pack that was just installed is learned for some seconds on one core. Until then the
 * layer knows all the others, and the rules understand the pack as always. What was learned is kept in [folder] under a
 * name that is made of all that it was learned from, so it is learned once, and again when the app or the pack is updated.
 */
class LearnedLayer(
    private val folder: File,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val open: (name: String) -> InputStream,
) : ToolGuesser {
    constructor(assets: AssetManager, folder: File, scope: CoroutineScope) :
        this(folder, scope, open = { assets.open("$ASSETS/$it") })

    /** The network, and the digest of its file. */
    private data class Network(val net: ToolNet, val digest: ByteArray)

    /** Null when the APK has none that this version can read: the rules are then alone, as without the layer. */
    private val network: Network? by lazy {
        try {
            val bytes = open(NET).use { it.readBytes() }
            Network(ToolNet.read(bytes.inputStream()), MessageDigest.getInstance(SHA_256).digest(bytes))
        } catch (e: IOException) {
            Log.w(TAG, "no network of the learned layer: ${e.message}")
            null
        }
    }

    /** Finds the free text of a request. Null when the APK has none that this version can read: the assistant then asks. */
    private val values: ValueNet? by lazy {
        try {
            open(VALUES).buffered().use(ValueNet::read)
        } catch (e: IOException) {
            Log.w(TAG, "free text is not looked for: ${e.message}")
            null
        }
    }

    @Volatile
    private var tools: LearnedTools? = null
    private var following: Job? = null

    override fun guess(text: String): Guess = tools?.guess(text) ?: Guess.NOTHING

    override fun locate(toolId: String, type: SlotType, words: List<String>, taken: Set<Int>, most: Int): ValueSpan? =
        tools?.locate(toolId, type, words, taken, most)

    /** Knows the tools of [registry]: in a moment, and those that were added to the phone once they are learned. */
    @Synchronized
    fun follow(registry: SkillRegistry) {
        following?.cancel()
        following = scope.launch(dispatcher) { know(registry) }
    }

    private fun CoroutineScope.know(registry: SkillRegistry) {
        val (net, digest) = network ?: return
        val added = registry.learningLines(MADE_REQUESTS_ADDED) { it.id !in net.tools }.mostTools()
        if (added.isEmpty()) {
            use(LearnedTools(net, values = values))
            keep(null) {}
            return
        }
        val file = File(folder, nameOf(digest, added))
        val known = read(file)
        use(LearnedTools(net, known, values))
        if (known == null) learn(net, added, file)
    }

    private fun CoroutineScope.learn(net: ToolNet, added: List<LearningLine>, file: File) {
        val priority = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val lines = open(LINES).bufferedReader().use(LearningLine::readAll)
            val learned = AddedLearner(onStep = { ensureActive() }).learn(net, lines, added)
            use(LearnedTools(net, learned, values))
            keep(file) { learned.write(it) }
        } catch (e: IOException) {
            Log.w(TAG, "the added packs were not learned: ${e.message}")
        } finally {
            Process.setThreadPriority(priority)
        }
    }

    /** From now on [learned] guesses, unless other packs are followed by now. */
    private fun CoroutineScope.use(learned: LearnedTools) = synchronized(this@LearnedLayer) {
        ensureActive()
        tools = learned
    }

    private fun read(file: File): AddedTools? = try {
        if (file.isFile) AddedTools.read(file.readBytes().inputStream()) else null
    } catch (_: IOException) {
        null
    }

    /** Writes [file], and deletes what was learned from other packs. With no file, nothing is left. */
    private fun CoroutineScope.keep(file: File?, write: (OutputStream) -> Unit) = synchronized(this@LearnedLayer) {
        ensureActive()
        folder.listFiles().orEmpty().filter { it != file }.forEach { it.delete() }
        if (file == null) return@synchronized
        folder.mkdirs()
        val part = File(folder, "${file.name}.part")
        part.outputStream().buffered().use(write)
        if (!part.renameTo(file)) throw IOException("cannot write ${file.name}")
    }

    private fun nameOf(network: ByteArray, added: List<LearningLine>): String {
        val digest = MessageDigest.getInstance(SHA_256)
        digest.update(network)
        for ((text, tool) in added) digest.update("$tool\t$text\n".toByteArray())
        return digest.digest().joinToString("", postfix = ".bin") { "%02x".format(it) }
    }

    /** Learning takes memory and time by the number of tools. No pack comes near this many; the rules know the rest. */
    private fun List<LearningLine>.mostTools(): List<LearningLine> {
        val first = map { it.tool }.distinct().take(MOST_TOOLS).toSet()
        return filter { it.tool in first }
    }

    companion object {
        private const val TAG = "OzerLearned"
        private const val SHA_256 = "SHA-256"
        private const val ASSETS = "nlu/learned"

        /**
         * The files of `ozer learn`: the network, where a free text is, and requests of the network's tools, which an added
         * tool is learned against.
         */
        private const val NET = "net.bin"
        private const val VALUES = "values.bin"
        private const val LINES = "lines.tsv"
        private const val MOST_TOOLS = 64
    }
}
