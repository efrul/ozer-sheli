package io.github.efrul.ozersheli.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Which triangle follows the reading (docs/design/README.md §1). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class IconDirectionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun follows(icon: Int) = app.getDrawable(icon)!!.isAutoMirrored

    @Test
    fun `running points left in Hebrew, and a player's play stays as it is`() {
        assertEquals(true, follows(OzerIcons.Run))
        assertEquals(false, follows(OzerIcons.Play))
    }
}
