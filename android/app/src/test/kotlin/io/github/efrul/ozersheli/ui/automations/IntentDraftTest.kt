package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.executors.IntentSend
import io.github.efrul.ozersheli.platform.IntentText
import io.github.efrul.ozersheli.ui.automations.IntentDraft.Extra
import io.github.efrul.ozersheli.ui.automations.IntentDraft.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An intent written by hand: what of it is short for something, what is wrong with it, and that it comes back whole. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class IntentDraftTest {
    /** What the step of [call] sends, as the engine gives it to the builtin. */
    private fun sent(call: PlanCall): Intent = IntentText.read(Template.plain(call.args.text("uri")!!)!!)!!

    @Test
    fun `short names are those of Android`() {
        val intent = IntentDraft(
            action = " VIEW ",
            data = "https://example.com",
            app = "com.example",
            part = ".Main",
            categories = "BROWSABLE, com.example.OWN",
            flags = "NEW_TASK FLAG_ACTIVITY_CLEAR_TOP 0x10",
        ).intent()!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Uri.parse("https://example.com"), intent.data)
        assertEquals("com.example/.Main", intent.component!!.flattenToShortString())
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE, "com.example.OWN"), intent.categories)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or 0x10, intent.flags)
        assertEquals("a link alone is viewed", Intent.ACTION_VIEW, IntentDraft(data = "geo:0,0").intent()!!.action)
        assertEquals("com.app.sync", IntentDraft(action = "com.app.sync").intent()!!.action)
        assertEquals(
            "com.app/com.app.Sync",
            IntentDraft(part = "com.app/.Sync").intent()!!.component!!.flattenToString(),
        )
    }

    @Test
    fun `what is missing or does not read is said`() {
        assertEquals(R.string.intent_empty, IntentDraft().problem)
        assertEquals(R.string.intent_empty, IntentDraft(app = "com.app").problem)
        assertEquals(R.string.intent_needs_app, IntentDraft(part = ".Main").problem)
        assertEquals(R.string.intent_bad_flags, IntentDraft(action = "VIEW", flags = "NEW_TASK WHAT").problem)
        val number = Extra("count", "three", Kind.INT)
        assertEquals(R.string.intent_bad_number, IntentDraft(action = "VIEW", extras = listOf(number)).problem)
        assertNull(IntentDraft(action = "VIEW", extras = listOf(number)).call("name"))
        assertNull(IntentDraft(action = "VIEW", extras = listOf(number.copy(name = ""), Extra())).problem)
    }

    @Test
    fun `a step of it opens the same form again, braces and all`() {
        val draft = IntentDraft(
            label = "רענון {הכול}",
            how = IntentSend.BROADCAST,
            action = "com.app.REFRESH",
            data = "app:refresh?q=%7Ball%7D",
            type = "text/plain",
            app = "com.app",
            part = "com.app.Receiver",
            categories = "com.app.CATEGORY",
            flags = "0x10000000",
            extras = listOf(
                Extra("a", "{\"json\": {}}"),
                Extra("b", "3", Kind.INT),
                Extra("c", "9000000000", Kind.LONG),
                Extra("d", "1.5", Kind.FLOAT),
                Extra("e", "2.25", Kind.DOUBLE),
                Extra("f", "true", Kind.BOOLEAN),
            ),
        )
        val call = draft.call("שם אחר")!!
        assertTrue(AppSteps.isByHand(call))
        assertEquals(draft, IntentDraft.of(call))
        val intent = sent(call)
        assertEquals("{\"json\": {}}", intent.getStringExtra("a"))
        assertEquals(9_000_000_000, intent.getLongExtra("c", 0))
        assertEquals("רענון {הכול}", Template.plain(call.args.text("label")!!))
    }

    @Test
    fun `without a name it is called by what it opens`() {
        assertEquals("מצלמה", IntentDraft(action = "VIEW").call("מצלמה")!!.args.text("label"))
        assertEquals("שלי", IntentDraft(label = " שלי ", action = "VIEW").call("מצלמה")!!.args.text("label"))
    }

    @Test
    fun `a whole intent that is pasted fills the form`() {
        val copied = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("com.app")
            .putExtra(Intent.EXTRA_TEXT, "שלום")
        val draft = IntentDraft(label = "לשתף").withData(IntentText.of(copied))
        assertEquals("לשתף", draft.label)
        assertEquals(Intent.ACTION_SEND, draft.action)
        assertEquals("com.app", draft.app)
        assertEquals("", draft.data)
        assertEquals(listOf(Extra(Intent.EXTRA_TEXT, "שלום")), draft.extras)
        assertEquals("https://a.b", IntentDraft().withData("https://a.b").data)
        assertEquals("still being typed", "intent:#Int", IntentDraft().withData("intent:#Int").data)
    }
}
