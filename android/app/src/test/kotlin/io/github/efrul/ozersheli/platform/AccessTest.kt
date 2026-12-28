package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What a pack's page asks the user to allow: only what this Android can give. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AccessTest {
    private val media = listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)

    @Test
    fun `photos and videos are allowed each on its own`() {
        assertEquals(listOf(Access.PHOTOS, Access.VIDEOS), Access.of(media))
    }

    @Test
    @Config(sdk = [28])
    fun `before Android 13 there is no access to photos to show`() {
        assertEquals(emptyList<Access>(), Access.of(media))
        assertEquals(Access.MUSIC, Access.of(Manifest.permission.READ_EXTERNAL_STORAGE))
    }
}
