package io.github.efrul.ozersheli

import android.content.Context
import io.github.efrul.ozersheli.assist.DeferredAssistantEngine
import io.github.efrul.ozersheli.assist.EngineFactory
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
import io.github.efrul.ozersheli.widgets.WidgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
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

    private val deferredEngine: DeferredAssistantEngine by lazy { DeferredAssistantEngine(appScope) { createEngine() } }

    /**
     * The only object the UI talks to (docs/architecture.md §3). It is ready at once: the real engine is built off the
     * main thread ([createEngine]), and a request that comes earlier waits for it.
     */
    val engine: AssistantEngine get() = deferredEngine

    /** Starts building the engine, and builds it again whenever imported packs change. [OzerApp] calls it once. */
    fun startEngine() {
        deferredEngine.warmUp()
        appScope.launch { packStore.revision.drop(1).collect { deferredEngine.reload() } }
    }

    /**
     * The single place where the engine is built, on a background thread: the packs in the APK and the imported ones,
     * the Hebrew lexicon, the rules recognizer, and the pure and platform builtins ([EngineFactory]).
     */
    open fun createEngine(): AssistantEngine =
        EngineFactory(context.assets, packStore).create(builtins, intentLauncher, capabilities, clock)
}
