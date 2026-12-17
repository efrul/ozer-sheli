package io.github.efrul.ozersheli.assist

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import io.github.efrul.ozersheli.platform.HebrewLocale

/** Creates an [AssistantSession] for each time the assistant opens. */
class AssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistantSession(HebrewLocale.wrap(this))
}
