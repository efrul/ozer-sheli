package io.github.efrul.ozersheli.updates

import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The default channel of a build (docs/platform/updates.md §2): pre-releases are published to beta only. */
class UpdateSourcesTest {
    @Test
    fun `a pre-release follows the beta channel, a final release the stable one`() {
        val expected = mapOf(
            "0.1.0-alpha.2" to UpdateChannel.BETA,
            "0.2.0-beta.1" to UpdateChannel.BETA,
            "0.2.0-rc.1" to UpdateChannel.BETA,
            "0.2.0" to UpdateChannel.STABLE,
            "1.0.0" to UpdateChannel.STABLE,
            "" to UpdateChannel.STABLE,
            "dev" to UpdateChannel.STABLE,
        )
        for ((versionName, channel) in expected) {
            assertEquals(versionName, channel, UpdateSources.defaultChannel(versionName))
        }
    }
}
