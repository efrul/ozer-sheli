package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.efrul.ozersheli.OzerApp

/** Keeps the request flow (and the microphone) across configuration changes of an activity. */
class AssistantViewModel(application: Application) : AndroidViewModel(application) {
    val controller: AssistantController =
        (application as OzerApp).graph.newAssistantController(application, viewModelScope)

    override fun onCleared() {
        controller.release()
    }

    companion object {
        /**
         * Makes it for the application that its activity is in. The factory that `viewModels()` takes by itself keeps the
         * first application of the process: on a phone there is only one, and in the tests one for each test.
         */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { AssistantViewModel(checkNotNull(this[APPLICATION_KEY])) }
        }
    }
}
