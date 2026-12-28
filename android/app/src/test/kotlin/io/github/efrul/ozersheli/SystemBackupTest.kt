package io.github.efrul.ozersheli

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Android copies nothing of the app by itself: the app's own file is the backup (docs/platform/backup.md §3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SystemBackupTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `android backs nothing up to the cloud`() {
        assertEquals(0, app.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `a transfer to a new phone takes no folder of the app`() {
        val excluded = mutableMapOf<String, MutableSet<String>>()
        app.resources.getXml(R.xml.data_extraction_rules).use { xml ->
            var way = ""
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                if (xml.name != "exclude") {
                    way = xml.name
                    continue
                }
                assertEquals(".", xml.getAttributeValue(null, "path"))
                excluded.getOrPut(way) { mutableSetOf() } += xml.getAttributeValue(null, "domain")
            }
        }
        val all = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(mapOf("cloud-backup" to all, "device-transfer" to all), excluded.toMap())
    }
}
