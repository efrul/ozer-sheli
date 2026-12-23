package io.github.efrul.ozersheli.ui.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.updates.WhatsNew
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The changes for [ChangelogScreen]. Opening it puts the dashboard's notice away. */
class ChangelogViewModel(whatsNew: WhatsNew, version: String) : ViewModel() {
    private val mutableState = MutableStateFlow(ChangelogUiState(version))
    val state: StateFlow<ChangelogUiState> = mutableState

    init {
        viewModelScope.launch {
            val news = whatsNew.news()
            mutableState.value = ChangelogUiState(
                version = version,
                releases = news.releases,
                fresh = news.fresh.mapTo(HashSet()) { it.id },
                loading = false,
            )
            whatsNew.dismiss()
        }
    }
}
