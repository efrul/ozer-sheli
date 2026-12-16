package io.github.efrul.ozersheli

import android.content.Context
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.settingsDataStore
import io.github.efrul.ozersheli.data.repo.HistoryRepository
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.executors.platformBuiltins
import io.github.efrul.ozersheli.packs.PackKeys
import io.github.efrul.ozersheli.packs.PackStore
import io.github.efrul.ozersheli.packs.PackVerifier
import io.github.efrul.ozersheli.platform.AndroidIntentLauncher
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.CapabilityChecker
import io.github.efrul.ozersheli.platform.DeviceInfo
import io.github.efrul.ozersheli.reminders.ReminderScheduler
import io.github.efrul.ozersheli.stt.SpeechEngines
import io.github.efrul.ozersheli.stub.StubAssistantEngine
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.time.Clock

/**
 * Manual dependency graph (ADR-0008). Created once in [OzerApp]; system components reach it through
 * `(applicationContext as OzerApp).graph`. Tests build one with an in-memory database and a fixed clock.
 */
open class AppGraph(
    val context: Context,
    val clock: Clock = Clock.systemDefaultZone(),
    databaseFactory: (Context) -> OzerDatabase = OzerDatabase::create,
) : WidgetDependencies {
    /** Lives as long as the process: reminders re-arming, widget refreshes, history writes. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: OzerDatabase by lazy { databaseFactory(context) }
    val notes: NotesRepository by lazy { NotesRepository(database.notes(), clock) }
    val reminders: RemindersRepository by lazy { RemindersRepository(database.reminders(), clock) }
    override val lists: ListsRepository by lazy { ListsRepository(database, clock) }
    val history: HistoryRepository by lazy { HistoryRepository(database.history(), clock) }
    val settings: SettingsRepository by lazy { SettingsRepository(context.settingsDataStore) }

    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(context, clock) }
    val appIndex: AppIndex by lazy { AppIndex(context) }
    val capabilities: CapabilityChecker by lazy { CapabilityChecker(context) }
    val deviceInfo: DeviceInfo by lazy { DeviceInfo(context) }
    val speechEngines: SpeechEngines by lazy { SpeechEngines(context) }
    val intentLauncher: IntentLauncher by lazy { AndroidIntentLauncher(context) }

    /**
     * Official packs are signed with the project's key (docs/skills-system/security.md). Without
     * `assets/keys/packs.pub` imports still work, but are shown as "cannot verify the signature".
     */
    val packVerifier: PackVerifier by lazy { PackVerifier(PackKeys.load(context.assets)) }

    /** Packs imported from files, after review (docs/platform/updates.md §8). */
    val packStore: PackStore by lazy { PackStore(File(context.filesDir, "packs/imported")) }

    /** Platform builtins (docs/skills-system/builtins.md): notes, reminders, lists, device, apps, phone. */
    val builtins: List<Builtin> by lazy { platformBuiltins(this) }

    /** The only object the UI talks to (docs/architecture.md §3). */
    val engine: AssistantEngine by lazy { createEngine() }

    /**
     * The single place where the engine is built. v0.1 ships a stub until core:engine's `DefaultAssistantEngine`
     * lands; the integrator replaces the body with something like:
     *
     * ```
     * DefaultAssistantEngine(
     *     packs = PackAssets.load(context.assets)           // built in: assets/packs/… (copyOzerAssets task)
     *         + packStore.manifests().map(PackLoader::load), // imported: pack.json / pack.yaml, checked at import
     *     lexicon = LexiconAssets.load(context.assets),     // assets/nlu/he/…
     *     builtins = pureBuiltins() + builtins,             // core:builtins + platform builtins
     *     intentLauncher = intentLauncher,
     *     clock = clock,
     * )
     * ```
     */
    open fun createEngine(): AssistantEngine = StubAssistantEngine(builtins, clock)
}
