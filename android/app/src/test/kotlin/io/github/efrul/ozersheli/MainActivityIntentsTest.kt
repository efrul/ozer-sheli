package io.github.efrul.ozersheli

import android.app.Application
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.navigation.UpdatesRoute
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Intents that open the app on a screen: update notifications. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MainActivityIntentsTest {
    @Test
    fun `update notifications open the updates screen`() {
        assertEquals(UpdatesRoute(), MainActivity.routeFor(Intent(MainActivity.ACTION_OPEN_UPDATES)))
        assertEquals(UpdatesRoute(install = true), MainActivity.routeFor(Intent(MainActivity.ACTION_INSTALL_UPDATE)))
    }
}
