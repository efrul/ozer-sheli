package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.learned.LearnedTools
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.nlu.learned.ValueLine
import io.github.efrul.ozersheli.nlu.learned.ValueNet
import io.github.efrul.ozersheli.skills.CategoriesLoader
import io.github.efrul.ozersheli.skills.CategoryTree
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import io.github.efrul.ozersheli.skills.LoadedPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.ParsedCategories
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.isAskedFor
import io.github.efrul.ozersheli.skills.learningLines
import io.github.efrul.ozersheli.skills.valueLines
import java.io.IOException
import java.io.InputStream
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * Where the CLI runs: the working directory, and the repository root when the working directory is inside the
 * ozer-sheli repository (found by walking up to its `settings.gradle.kts`).
 */
class Workspace(val workingDir: Path, val root: Path?) {
    /** A path given on the command line, relative to the working directory. Throws [UsageException] for a bad one. */
    fun path(arg: String): Path = try {
        workingDir.resolve(arg).toAbsolutePath().normalize()
    } catch (e: InvalidPathException) {
        throw UsageException("not a valid path: $arg (${e.reason})")
    }

    /** A default location: relative to the repository root, or to the working directory outside the repository. */
    fun defaultPath(relative: String): Path = (root ?: workingDir).resolve(relative).toAbsolutePath().normalize()

    /** The repository's own packs (`skills/`). */
    val skillsDir: Path get() = defaultPath(SKILLS)

    /** True for packs under the repository's `skills/`, which may use the reserved `core.*` ids. */
    fun isOwnPack(location: Path): Boolean =
        root != null && location.toAbsolutePath().normalize().startsWith(defaultPath(SKILLS))

    /** [path] relative to the working directory when it is inside it, for messages. */
    fun display(path: Path): String {
        val absolute = path.toAbsolutePath().normalize()
        return if (absolute.startsWith(workingDir)) {
            workingDir.relativize(absolute).toString().ifEmpty {
                "."
            }
        } else {
            "$absolute"
        }
    }

    /** A file name from a loader or validator message, shortened like [display]. */
    fun display(file: String?): String? = file?.let { runCatching { display(Path.of(it)) }.getOrDefault(it) }

    companion object {
        const val SKILLS = "skills"
        const val CATEGORIES = "skills/categories.yaml"
        const val LEXICON = "nlu-data/he"

        /** The spoken names of common apps, in the lexicon directory ([Project.installedApps]). */
        const val APPS = "apps.yaml"
        const val KNOWN = "known.yaml"
        const val PHRASINGS = "nlu-data/phrasings"
        const val BENCHMARK = "nlu-data/benchmark/he"
        const val BASELINE = "nlu-data/benchmark/baseline.json"

        fun find(workingDir: Path): Workspace {
            val start = workingDir.toAbsolutePath().normalize()
            val root = generateSequence(start) { it.parent }.firstOrNull(::isRepositoryRoot)
            return Workspace(start, root)
        }

        private fun isRepositoryRoot(dir: Path): Boolean {
            val settings = dir.resolve("settings.gradle.kts")
            return settings.isRegularFile() &&
                runCatching { settings.readText().contains("rootProject.name = \"ozer-sheli\"") }.getOrDefault(false)
        }
    }
}

/**
 * Loads what the commands share, the same way for each: packs, the category tree, the global lexicon, the skill
 * registry and the recognizer. Options: `--packs DIR` (the installed packs: context for `validate` and `test`, all
 * tools for `run` and `bench`), `--categories FILE`, `--lexicon DIR`.
 */
class Project(private val workspace: Workspace, private val wiring: NluWiring, private val args: Arguments) {
    /** `--packs`, or the repository's `skills/`. */
    val packsDir: Path = args.value("packs")?.let(workspace::path) ?: workspace.skillsDir

    /** `--categories`, or `skills/categories.yaml` when it exists. */
    val categoriesFile: Path? = args.value("categories")?.let(workspace::path)
        ?: workspace.defaultPath(Workspace.CATEGORIES).takeIf { it.isRegularFile() }

    /** `--lexicon`, or `nlu-data/he` when it exists. */
    val lexiconDir: Path? = args.value("lexicon")?.let(workspace::path)
        ?: workspace.defaultPath(Workspace.LEXICON).takeIf { it.isDirectory() }

    /** Loads the packs at [paths] (pack directories, `pack.yaml`/`pack.json` files, `.ozpack`s or folders of them). */
    fun loadPacks(paths: List<Path>): List<LoadedPack> = paths.flatMap { path ->
        if (!path.exists()) throw CliFailure("${workspace.display(path)}: no such file or directory")
        val found = PackLoader.discover(path)
        if (found.isEmpty()) throw CliFailure("${workspace.display(path)}: no packs found")
        found.map { PackLoader.load(it) }
    }

    /** The installed packs ([packsDir]); none when it does not exist. */
    fun installedPacks(): List<LoadedPack> =
        if (packsDir.exists()) PackLoader.discover(packsDir).map { PackLoader.load(it) } else emptyList()

    /** [targets] plus the installed packs they do not replace (by pack id). */
    fun withInstalled(targets: List<LoadedPack>): List<LoadedPack> {
        val ids = targets.mapNotNull { it.id }.toSet()
        val targetFiles = targets.map { it.origin.location }.toSet()
        return targets + installedPacks().filter { it.id !in ids && it.origin.location !in targetFiles }
    }

    /** The category tree and its issues; null when there is no category file. */
    fun categories(): ParsedCategories? {
        val file = categoriesFile ?: return null
        if (!file.isRegularFile()) throw CliFailure("${workspace.display(file)}: no such file")
        return CategoriesLoader.load(file)
    }

    /** The global lexicon; null when there is no lexicon directory. */
    fun lexicon(): Lexicon? {
        val dir = lexiconDir ?: return null
        if (!dir.isDirectory()) throw CliFailure("${workspace.display(dir)}: no such directory")
        return try {
            wiring.lexicons(dir)
        } catch (e: IllegalArgumentException) {
            throw CliFailure("cannot read the lexicon: ${e.message}")
        }
    }

    /**
     * The other names `test`, `run` and `bench` treat as known on the device, by kind: the lexicon directory's
     * `known.yaml` (U64). None when there is no such file.
     */
    fun knownNames(): Map<String, InstalledApps> = names().mapValues { (_, names) -> InstalledApps(names) }

    private fun names(): Map<String, List<String>> {
        val file = lexiconDir?.resolve(Workspace.KNOWN)?.takeIf { it.isRegularFile() } ?: return emptyMap()
        return try {
            wiring.knownNames(file)
        } catch (e: IllegalArgumentException) {
            throw CliFailure("cannot read ${workspace.display(file)}: ${e.message}")
        }
    }

    /**
     * The apps `test`, `run` and `bench` treat as installed: every app in the lexicon directory's `apps.yaml`, as if
     * the phone had them all, so that "מחשבון" alone opens the calculator (docs/nlu/stage1-rules.md §2.3). None when
     * there is no such file.
     */
    fun installedApps(): InstalledApps {
        val file = lexiconDir?.resolve(Workspace.APPS)?.takeIf { it.isRegularFile() } ?: return InstalledApps.NONE
        return try {
            InstalledApps(wiring.appNames(file))
        } catch (e: IllegalArgumentException) {
            throw CliFailure("cannot read ${workspace.display(file)}: ${e.message}")
        }
    }

    /**
     * A registry of [packs] (those that loaded), with the builtin catalog and pack lexicons beside the global one. The
     * saved places of `known.yaml` are in the lists that take them, each under its name as its id.
     */
    fun registry(packs: List<LoadedPack>, categories: CategoryTree?, lexicon: Lexicon?): SkillRegistry =
        SkillRegistry.build(
            packs = packs.mapNotNull { loaded ->
                val pack = loaded.pack ?: return@mapNotNull null
                val own = workspace.isOwnPack(Path.of(loaded.origin.location))
                InstalledPack(pack, if (own) PackSource.BUNDLED else PackSource.IMPORTED)
            },
            categories = categories ?: CategoryTree.EMPTY,
            globalLexicon = lexicon ?: Lexicon(),
            builtins = PureBuiltins.catalog,
            lexiconParser = wiring.packLexicons,
            names = KnownKind.entries.associateWith { kind -> names()[kind.key].orEmpty().map { KnownName(it, it) } },
        )

    /**
     * What the learned layer learns from (docs/nlu/learned-layer.md §3): the packs of [registry], and `--phrasings`, or
     * `nlu-data/phrasings`.
     */
    fun learningLines(registry: SkillRegistry): List<LearningLine> =
        registry.learningLines() + Phrasings.load(phrasings) {
            registry.tool(it)?.isAskedFor == true
        }

    /** The same for where the free text of a request is (docs/nlu/learned-layer.md §5). */
    fun valueLines(registry: SkillRegistry): List<ValueLine> {
        val slots = registry.intentSpecs().associate { it.toolId to it.slots }
        val marked = registry.valueLines() + Phrasings.values(phrasings, slots::get)
        return marked + readValues(registry, slots, marked.mapTo(HashSet()) { it.text })
    }

    /** Of the requests without marks, those that the rules read as their tool: with the free text that they read. */
    private fun readValues(
        registry: SkillRegistry,
        slots: Map<String, Map<String, SlotSpec>>,
        marked: Set<String>,
    ): List<ValueLine> {
        val recognizer = recognizer(registry, NluConfig())
        val context = RecognitionContext(PackTester.DEFAULT_NOW, kinds = setOf(IntentKind.ACTION, IntentKind.QUERY))
        val lines = Phrasings.load(phrasings) { it in slots }
            .filter { it.text !in marked && ValueLine.slots(slots[it.tool].orEmpty()).isNotEmpty() }
        return lines.parallelStream().map { line ->
            val tool = line.tool
            val read = recognizer.recognize(line.text, context).maxByOrNull { it.score }
                ?.takeIf { it.toolId == tool && it.score >= SURELY_READ && it.unparsed.isEmpty() }
                ?: return@map emptyList<ValueLine>()
            val said = read.params.mapValues { (_, value) ->
                when (value) {
                    is SlotValue.Text -> value.value
                    is SlotValue.Entity -> value.raw
                    else -> null
                }
            }
            valueLines(line.text, tool, slots.getValue(tool), said).filter { it.value != null }
        }.toList().flatten()
    }

    private val phrasings: Path
        get() = args.value("phrasings")?.let(workspace::path) ?: workspace.defaultPath(Workspace.PHRASINGS)

    /**
     * The learned layer that `ozer learn` wrote to the folder `--learned`; null without that option. Throws [CliFailure]
     * when it cannot be read.
     */
    fun learned(): LearnedTools? = learnedFile(LearnCommand.NET, ToolNet::read)?.let {
        LearnedTools(it, values = learnedFile(LearnCommand.VALUES, ValueNet::read))
    }

    /** The network of [learned], and the requests that a phone learns an added tool against. */
    fun network(): Pair<ToolNet, List<LearningLine>>? {
        val net = learnedFile(LearnCommand.NET, ToolNet::read) ?: return null
        val lines = learnedFile(LearnCommand.LINES) { LearningLine.readAll(it.reader()) } ?: return null
        return net to lines
    }

    private fun <T> learnedFile(name: String, read: (InputStream) -> T): T? {
        val file = args.value("learned")?.let(workspace::path)?.resolve(name) ?: return null
        return try {
            file.inputStream().buffered().use(read)
        } catch (e: IOException) {
            throw CliFailure("cannot read ${workspace.display(file)}: ${e.message}. Run ozer learn")
        }
    }

    private companion object {
        /** What the rules read with this score is right nearly always. */
        const val SURELY_READ = 0.85
    }

    /** The recognizer for [registry]'s tools. Throws [CliFailure] when none is available. */
    fun recognizer(registry: SkillRegistry, config: NluConfig): Recognizer = try {
        wiring.recognizers.create(registry.intentSpecs(), registry.globalLexicon, config)
    } catch (e: RecognizerUnavailableException) {
        throw CliFailure(e.message ?: "no recognizer")
    }
}
