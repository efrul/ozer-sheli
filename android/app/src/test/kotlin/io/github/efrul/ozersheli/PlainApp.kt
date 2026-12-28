package io.github.efrul.ozersheli

import android.app.Application
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * An application without a graph of its own, for a test that builds one. With a plain [Application] that graph goes on
 * waiting for the settings after its test, some 30 MB each, and the tests run out of memory.
 */
class PlainApp :
    Application(),
    BackgroundWork {
    override val work: Job = SupervisorJob()

    override fun onTerminate() {
        work.cancel()
        super.onTerminate()
    }
}
