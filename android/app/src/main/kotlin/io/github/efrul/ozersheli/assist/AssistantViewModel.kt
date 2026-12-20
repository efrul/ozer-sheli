package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.OzerApp

/** Keeps the request flow (and the microphone) across configuration changes of an activity. */
class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    private var inSight = true

    val controller: AssistantController =
        (application as OzerApp).graph.newAssistantController(application, viewModelScope, inSight = { inSight })

    /**
     * Follows the activity that shows the flow, when it may go on living behind another app: there the microphone does
     * not open after a question by itself.
     */
    fun follow(lifecycle: Lifecycle) {
        lifecycle.addObserver(
            LifecycleEventObserver { owner, _ ->
                inSight = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            },
        )
    }

    override fun onCleared() {
        controller.release()
    }
}
