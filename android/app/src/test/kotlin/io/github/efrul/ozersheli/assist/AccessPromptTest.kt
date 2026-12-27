package io.github.efrul.ozersheli.assist

import android.Manifest
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PhoneSongs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AccessPromptTest {
    @Test
    fun `a failure names the permission it needs, in either form`() {
        assertEquals(Manifest.permission.READ_CONTACTS, MissingAccess.permission("permission READ_CONTACTS"))
        assertEquals(
            Manifest.permission.READ_CALENDAR,
            MissingAccess.permission(MissingAccess.reason(Manifest.permission.READ_CALENDAR)),
        )
        // A tool whose requires.permissions is not granted (MissingCapability).
        assertEquals(
            Manifest.permission.READ_CALENDAR,
            MissingAccess.permission("missing permissions: android.permission.READ_CALENDAR, android.permission.X"),
        )
        assertNull(MissingAccess.permission("no permission"))
        assertNull(MissingAccess.permission("not allowed: Permission Denial: reading contacts"))
        assertNull(MissingAccess.permission(null))
    }

    @Test
    fun `a request that failed for a permission offers it instead of retrying`() {
        fun actions(reason: String?) =
            Response.Failed("כדי לקרוא את היומן צריך גישה אליו.", reason).toResultUi("אחר").actions
        assertEquals(listOf(ResultAction.GRANT_CALENDAR), actions("permission android.permission.READ_CALENDAR"))
        assertEquals(listOf(ResultAction.GRANT_CONTACTS), actions("permission READ_CONTACTS"))
        assertEquals(listOf(ResultAction.GRANT_CALL_LOG), actions("permission android.permission.READ_CALL_LOG"))
        assertEquals(
            listOf(ResultAction.GRANT_LOCATION),
            actions("permission android.permission.ACCESS_FINE_LOCATION"),
        )
        assertEquals(listOf(ResultAction.GRANT_PHONE), actions("permission android.permission.CALL_PHONE"))
        assertEquals(listOf(ResultAction.GRANT_MUSIC), actions("player: permission ${PhoneSongs.ACCESS}"))
        // An automation whose trigger or condition needs a permission to see the phone, before it is saved.
        assertEquals(
            listOf(ResultAction.GRANT_BLUETOOTH),
            actions("missing permissions: android.permission.BLUETOOTH_CONNECT"),
        )
        assertEquals(
            listOf(ResultAction.GRANT_LOCATION),
            actions(
                "missing permissions: android.permission.ACCESS_FINE_LOCATION, " +
                    "android.permission.ACCESS_BACKGROUND_LOCATION",
            ),
        )
        assertEquals(
            listOf(ResultAction.GRANT_BACKGROUND_LOCATION),
            actions("condition condition.wifi: permission android.permission.ACCESS_BACKGROUND_LOCATION"),
        )
        // A permission the app does not ask for, or another failure: retrying is all there is.
        assertEquals(listOf(ResultAction.RETRY), actions("permission android.permission.BODY_SENSORS"))
        assertEquals(listOf(ResultAction.RETRY), actions("no dialer"))
        assertEquals(Manifest.permission.READ_CALENDAR, ResultAction.GRANT_CALENDAR.permission)
    }

    @Test
    fun `precise location is asked together with approximate, as Android 12 requires`() {
        val location = ResultAction.request(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            location.toList(),
        )
        val calendar = ResultAction.request(Manifest.permission.READ_CALENDAR)
        assertEquals(listOf(Manifest.permission.READ_CALENDAR), calendar.toList())
    }

    @Test
    fun `granted runs again, a refusal for good opens the settings, a refusal in the dialog does nothing`() {
        var now = 1_000L
        val prompt = AccessPrompt { now }
        val asked = mutableListOf<String>()

        prompt.ask(Manifest.permission.READ_CALENDAR, asked::add)
        assertEquals(listOf(Manifest.permission.READ_CALENDAR), asked)
        now += 2_000
        assertEquals(AccessPrompt.Next.RERUN, prompt.onResult(granted = true) { false })

        // Refused for good: the system answers at once, without its dialog.
        prompt.ask(Manifest.permission.READ_CALENDAR, asked::add)
        now += 80
        assertEquals(AccessPrompt.Next.SETTINGS, prompt.onResult(granted = false) { false })

        // Refused in the dialog, after a while: the card stays.
        prompt.ask(Manifest.permission.READ_CALENDAR, asked::add)
        now += 2_500
        assertEquals(AccessPrompt.Next.NOTHING, prompt.onResult(granted = false) { false })
        prompt.ask(Manifest.permission.READ_CALENDAR, asked::add)
        now += 80
        assertEquals("the system can still ask", AccessPrompt.Next.NOTHING, prompt.onResult(granted = false) { true })

        // An answer without a question is ignored.
        assertEquals(AccessPrompt.Next.NOTHING, prompt.onResult(granted = true) { false })
    }

    @Test
    fun `the window hands a request over once, and not after a minute`() {
        val request = Request("מה יש לי מחר ביומן")
        AccessHandoff.put(Manifest.permission.READ_CALENDAR, request, now = 10_000L)
        val pending = AccessHandoff.take(now = 12_000L)
        assertSame(request, pending?.request)
        assertEquals(Manifest.permission.READ_CALENDAR, pending?.permission)
        assertNull("taken once", AccessHandoff.take(now = 12_000L))

        AccessHandoff.put(Manifest.permission.READ_CALENDAR, request, now = 10_000L)
        assertNull(AccessHandoff.take(now = 75_000L))
    }
}
