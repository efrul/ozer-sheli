package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.OzerApp

/** Keeps the request flow (and the microphone) across configuration changes of an activity. */
class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    val controller: AssistantController =
        (application as OzerApp).graph.newAssistantController(application, viewModelScope)

    override fun onCleared() {
        controller.release()
    }
}
