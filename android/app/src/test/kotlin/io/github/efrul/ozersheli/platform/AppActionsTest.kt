package io.github.efrul.ozersheli.platform

import android.util.Xml
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.executors.AppsActions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.time.LocalDateTime

/** What [AppActions] reads from an app's `shortcuts.xml`, and what `apps.actions` says about it. */
@RunWith(RobolectricTestRunner::class)
class AppActionsTest {
    private fun parser(xml: String): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setInput(StringReader(xml))
    }

    @Test
    fun `reads each capability and static shortcut once, in order`() {
        val xml = """
            <shortcuts xmlns:android="http://schemas.android.com/apk/res/android">
              <capability android:name="actions.intent.CREATE_MESSAGE">
                <intent android:targetPackage="com.example" android:targetClass="com.example.Send" />
              </capability>
              <capability android:name="actions.intent.GET_THING" />
              <capability android:name="actions.intent.CREATE_MESSAGE" />
              <shortcut android:shortcutId="chat" android:shortcutShortLabel="צ'אט חדש" />
              <shortcut android:shortcutId="cam" android:shortcutShortLabel="@string/camera" />
              <shortcut android:shortcutId="long" android:shortcutLongLabel="סריקת קוד" />
            </shortcuts>
        """.trimIndent()
        val found = AppActions.read(parser(xml)) { null }
        assertEquals(listOf("actions.intent.CREATE_MESSAGE", "actions.intent.GET_THING"), found.capabilities)
        assertEquals(listOf("צ'אט חדש", "סריקת קוד"), found.shortcuts)
        assertFalse(found.isEmpty)
        assertTrue(AppActions.read(parser("<shortcuts />")) { null }.isEmpty)
    }

    @Test
    fun `says a built-in intent in Hebrew, or by its own name`() {
        assertEquals("לשלוח הודעה", AppActions.spoken("actions.intent.CREATE_MESSAGE"))
        assertEquals("start podcast", AppActions.spoken("actions.intent.START_PODCAST"))
    }

    @Test
    fun `apps actions says what an app declares, and when it declares nothing`() = runTest {
        val whatsapp = AppEntry("com.whatsapp", "com.whatsapp.Main", "WhatsApp", emptyList())
        val clock = AppEntry("com.example.clock", "com.example.clock.Main", "שעון", emptyList())
        val builtin = AppsActions(
            resolve = { query -> listOf(whatsapp, clock).firstOrNull { it.label == query } },
            actions = { app ->
                if (app == whatsapp) {
                    DeclaredActions(
                        listOf("actions.intent.CREATE_MESSAGE", "actions.intent.CREATE_CALL"),
                        listOf("צ'אט חדש"),
                    )
                } else {
                    null
                }
            },
        )
        val context = BuiltinContext(LocalDateTime.parse("2026-12-18T20:00"))

        val result = builtin.invoke(mapOf("app" to "WhatsApp"), context)
        assertTrue(result.ok)
        assertEquals(listOf("לשלוח הודעה", "להתקשר"), result.data["capabilities"])
        assertEquals(
            "פעולות של WhatsApp: לשלוח הודעה ולהתקשר. קיצורי דרך של WhatsApp: צ'אט חדש.",
            result.data["text"],
        )
        assertEquals(
            "שעון לא מצהירה על פעולות או על קיצורי דרך.",
            builtin.invoke(mapOf("app" to "שעון"), context).data["text"],
        )
        assertFalse(builtin.invoke(mapOf("app" to "אין כזו"), context).ok)
    }
}
