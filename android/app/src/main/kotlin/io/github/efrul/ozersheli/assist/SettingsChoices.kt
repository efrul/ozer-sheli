package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.engine.ChoiceStore
import kotlinx.coroutines.flow.first

/** The answers the user asked to keep for the assistant's questions ("תמיד בפרדס"), in the app's settings. */
class SettingsChoices(private val settings: SettingsRepository) : ChoiceStore {
    override suspend fun get(key: String): String? = settings.keptAnswers.first()[key]

    override suspend fun set(key: String, value: String?) {
        settings.setKeptAnswer(key, value)
    }
}

/** What was picked from "did you mean" for the same words before, in the app's settings. */
class SettingsPicks(private val settings: SettingsRepository) : ChoiceStore {
    override suspend fun get(key: String): String? = settings.picks.first()[key]

    override suspend fun set(key: String, value: String?) = settings.setPick(key, value)
}
