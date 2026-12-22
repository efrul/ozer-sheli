package io.github.efrul.ozersheli.assist

import android.content.res.AssetManager
import android.util.Log
import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.AutomationSink
import io.github.efrul.ozersheli.engine.Availability
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.CapabilityChecker
import io.github.efrul.ozersheli.engine.ChoiceStore
import io.github.efrul.ozersheli.engine.DefaultAssistantEngine
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.MemoryChoiceStore
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.ValueFields
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.packs.BuiltinPacks
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackTrust
import io.github.efrul.ozersheli.skills.CategoriesLoader
import io.github.efrul.ozersheli.skills.CategoryTree
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackValidator
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.updates.copyInUse
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.IOException
import java.time.Clock

/**
 * Builds the assistant (docs/architecture.md §3) from what ships in the APK and what the user imported:
 * - the packs in `assets/packs/<id>/pack.yaml` and the category tree `assets/packs/categories.yaml`, and the Hebrew
 *   lexicon in `assets/nlu/he/` (all copied from the repository by the copyOzerAssets task);
 * - the imported packs of [packStore] (checked when they were imported): official when signed with the project's
 *   key, imported otherwise. One with a built-in pack's id is its update, and the copy in use ([inUse]) loads;
 * - the stage-1 rules recognizer and the [LearnedLayer] beside it, the pure builtins of core:builtins and the app's
 *   platform builtins.
 *
 * A pack or template that cannot be read is left out and logged ([Loaded.problems]); it never stops the assistant.
 */
class EngineFactory(
    private val assets: AssetManager,
    private val packStore: PackStore,
    private val config: NluConfig = NluConfig(),
) {
    /** The registry, and what was left out of it: unreadable packs, tool conflicts, templates that did not compile. */
    class Loaded(val registry: SkillRegistry, val problems: List<String>)

    private var last: Pair<Int, Loaded>? = null

    /**
     * The packs in use. Reading them takes a phone a while, so it happens once for everyone who asks (the engine, "מה
     * אפשר לבקש", the settings), and again only when the imported packs change ([PackStore.revision]). Whoever comes
     * while they are being read waits, so not on the main thread.
     */
    @Synchronized
    fun loadRegistry(): Loaded {
        val revision = packStore.revision.value
        last?.let { (of, loaded) -> if (of == revision) return loaded }
        return readRegistry().also { last = revision to it }
    }

    private fun readRegistry(): Loaded {
        val problems = ArrayList<String>()
        val packs = ArrayList<InstalledPack>()
        for (id in BuiltinPacks.ids(assets)) {
            val path = "$PACKS/$id/${PackLoader.PACK_YAML}"
            readPack(path, problems) { assets.open(path).use { it.readBytes().decodeToString() } }
                ?.let { packs += InstalledPack(it, PackSource.BUNDLED) }
        }
        for (record in packStore.installed()) {
            val file = packStore.manifest(record.id) ?: continue
            val source = if (record.trust == PackTrust.OFFICIAL) PackSource.OFFICIAL else PackSource.IMPORTED
            readPack(file.path, problems) { file.readText() }?.let { packs += InstalledPack(it, source) }
        }
        val categories = asset("$PACKS/$CATEGORIES")?.let { text ->
            val parsed = CategoriesLoader.parse(text, CATEGORIES)
            parsed.issues.forEach { problems += "$CATEGORIES: ${it.message}" }
            parsed.tree
        } ?: CategoryTree.EMPTY
        val registry = SkillRegistry.build(
            packs = inUse(packs),
            categories = categories,
            globalLexicon = lexicon(problems),
            builtins = PureBuiltins.catalog,
            lexiconParser = LexiconYaml::parse,
        )
        registry.issues.forEach { problems += it.message }
        return Loaded(registry, problems)
    }

    /** What the tools of the packs in use can do on this phone, for whatever offers them. Not on the main thread. */
    fun availability(launcher: IntentLauncher, capabilities: CapabilityChecker): Availability {
        val registry = loadRegistry().registry
        return Availability(registry, registry.builtins.keys, capabilities, launcher)
    }

    /**
     * The engine for [Loaded.registry]. [platformBuiltins] are the app's (notes, reminders, lists, device, apps,
     * phone); [place] is where zmanim are calculated when a request names no city; [automations] keeps the automations
     * the user confirms (none: they cannot be saved); [apps] are the apps installed now, whose names alone open them.
     * [choices] keeps the answers the user asks to keep ("תמיד בפרדס"); [privacy] holds private requests back while the
     * phone is locked; [learned] guesses what was meant where the rules do not understand, and learns the packs that were
     * imported.
     */
    fun create(
        platformBuiltins: List<Builtin>,
        launcher: IntentLauncher,
        capabilities: CapabilityChecker,
        clock: Clock,
        place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM },
        automations: AutomationSink? = null,
        apps: () -> InstalledApps = { InstalledApps.NONE },
        known: () -> Map<String, InstalledApps> = { emptyMap() },
        choices: ChoiceStore = MemoryChoiceStore(),
        privacy: PrivacyGate? = null,
        learned: LearnedLayer? = null,
    ): AssistantEngine {
        val loaded = loadRegistry()
        val registry = loaded.registry
        learned?.follow(registry)
        val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, config, strict = false)
        val problems = loaded.problems + recognizer.compileErrors.map { "${it.toolId}: ${it.message}" }
        problems.forEach { Log.w(TAG, it) }
        return DefaultAssistantEngine(
            recognizer = recognizer,
            registry = registry,
            builtins = PureBuiltins.all(numbers = HebrewNumbers::parse, place = place) + platformBuiltins,
            launcher = launcher,
            capabilities = capabilities,
            clock = clock,
            config = config,
            options = PureBuiltins.engineOptions(
                EngineOptions(
                    fields = ValueFields(zone = { clock.zone }),
                    automations = automations,
                    apps = apps,
                    known = known,
                    choices = choices,
                    privacy = privacy,
                    guesser = learned,
                    reading = Dispatchers.Default,
                ),
            ),
        )
    }

    private fun readPack(location: String, problems: MutableList<String>, read: () -> String) = try {
        val parsed = PackLoader.parsePack(read(), File(location).name)
        if (parsed.pack == null) problems += "$location: ${parsed.issues.joinToString("; ") { it.message }}"
        parsed.pack
    } catch (e: IOException) {
        problems += "$location: ${e.message}"
        null
    }

    /** The Hebrew lexicon alone, without the packs' sections: for the neutral names of suggested actions. */
    fun globalLexicon(): Lexicon = lexicon(mutableListOf())

    /** `nlu-data/he` as the APK has it: the files [LexiconYaml.loadDir] reads, merged in the same order. */
    private fun lexicon(problems: MutableList<String>): Lexicon {
        var lexicon = Lexicon()
        for (name in LexiconYaml.FILES) {
            val text = asset("$LEXICON/$name") ?: continue
            try {
                lexicon = lexicon.merge(LexiconYaml.parse(text))
            } catch (e: IllegalArgumentException) {
                problems += "$LEXICON/$name: ${e.message}"
            }
        }
        return lexicon
    }

    private fun asset(path: String): String? = try {
        assets.open(path).use { it.readBytes().decodeToString() }
    } catch (_: IOException) {
        null
    }

    internal companion object {
        private const val TAG = "OzerEngine"
        private const val PACKS = "packs"
        private const val CATEGORIES = "categories.yaml"
        private const val LEXICON = "nlu/he"

        /**
         * One copy of each pack id: the one [copyInUse] picks, as on the updates screen. A copy the registry refuses
         * (an imported `core.*` id without the project's signature) never takes a built-in pack's place: it goes on
         * to the registry as it is, which leaves it out and says so.
         */
        fun inUse(packs: List<InstalledPack>): List<InstalledPack> =
            packs.groupBy { it.pack.id }.values.flatMap { copies ->
                val (refused, loadable) = copies.partition { it.refusedByRegistry() }
                val chosen = loadable.takeIf { it.isNotEmpty() }?.let { list ->
                    copyInUse(list, { it.pack.version }, { it.source == PackSource.BUNDLED })
                }
                listOfNotNull(chosen) + refused
            }

        /** What [SkillRegistry.build] leaves out: an imported pack with a reserved `core.*` id. */
        private fun InstalledPack.refusedByRegistry() =
            source == PackSource.IMPORTED && PackValidator.isReservedId(pack.id)
    }
}
