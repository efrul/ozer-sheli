package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.ActiveNotification
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.NowPlaying
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** `notifications.read`, `notifications.reply` and `media.session` over a fake of the phone's notifications. */
class NotificationsBuiltinsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T20:00"))

    private fun at(time: String) =
        ZonedDateTime.of(LocalDateTime.parse("2026-12-18T$time"), zone).toInstant().toEpochMilli()

    private class Phone(
        var allowed: Boolean = true,
        val notifications: List<ActiveNotification> = emptyList(),
        val playing: List<NowPlaying> = emptyList(),
    ) : NotificationSource {
        val replies = mutableListOf<Pair<String, String>>()
        val commands = mutableListOf<Pair<String, String>>()

        override fun allowed() = allowed

        override fun active() = notifications.takeIf { allowed }

        override fun reply(key: String, text: String): Boolean {
            replies += key to text
            return true
        }

        val moves = mutableListOf<Duration?>()
        var seeks = true

        override fun clear() = notifications.size.takeIf { allowed }

        override fun seek(packageName: String, by: Duration?): Boolean {
            if (seeks) moves += by
            return seeks
        }

        override fun players() = playing.takeIf { allowed }

        override fun control(packageName: String, command: String): Boolean {
            commands += packageName to command
            return true
        }
    }

    private val whatsapp = "com.whatsapp"
    private val phone = Phone(
        notifications = listOf(
            ActiveNotification("k3", whatsapp, "WhatsApp", "אמא", "אני בדרך", at("19:58"), canReply = true),
            ActiveNotification("k2", "com.bank", "הבנק", "עדכון חשבון", "הופקד סכום", at("19:40"), canReply = false),
            ActiveNotification("k1", whatsapp, "WhatsApp", "דני", "נתראה מחר", at("18:05"), canReply = true),
        ),
    )

    @Test
    fun `the notifications, newest first, one line each`() = runTest {
        val all = NotificationsRead(phone) { zone }.invoke(emptyMap(), context)
        assertTrue(all.error, all.ok)
        assertEquals(3, all.data["count"])
        assertEquals(
            "יש 3 התראות:\nWhatsApp · אמא: אני בדרך\nהבנק · עדכון חשבון: הופקד סכום\nWhatsApp · דני: נתראה מחר",
            all.data["text"],
        )
        assertEquals("19:58", (all.data["first"] as Map<*, *>)["time"])
        val two = NotificationsRead(phone) { zone }.invoke(mapOf("limit" to 2L), context)
        assertTrue((two.data["text"] as String).endsWith("ועוד 1."))
    }

    @Test
    fun `from who, or from one app, and none`() = runTest {
        val read = NotificationsRead(phone) { zone }
        assertEquals(
            "יש התראה אחת:\nWhatsApp · דני: נתראה מחר",
            read.invoke(mapOf("from" to "דני"), context).data["text"],
        )
        assertEquals(2, read.invoke(mapOf("app" to "whatsapp"), context).data["count"])
        assertEquals(1, read.invoke(mapOf("app" to "com.bank"), context).data["count"])
        val none = read.invoke(mapOf("from" to "סבתא"), context)
        assertTrue(none.ok)
        assertEquals("אין התראה מסבתא.", none.data["text"])
        assertEquals("אין התראות.", NotificationsRead(Phone()) { zone }.invoke(emptyMap(), context).data["text"])
    }

    @Test
    fun `without notification access the card opens its settings`() = runTest {
        val closed = Phone(allowed = false)
        val failed = NotificationsRead(closed) { zone }.invoke(emptyMap(), context)
        assertFalse(failed.ok)
        assertEquals(ResultAction.NOTIFICATION_ACCESS, ResultAction.granting(MissingAccess.permission(failed.error)))
        assertEquals(
            failed.error,
            NotificationsReply(closed).invoke(mapOf("from" to "אמא", "text" to "כן"), context).error,
        )
        assertEquals(failed.error, MediaSession(closed).invoke(emptyMap(), context).error)
    }

    @Test
    fun `a reply goes to the newest notification from them that takes one`() = runTest {
        val sent = NotificationsReply(phone).invoke(mapOf("from" to "אמא", "text" to "מעולה"), context)
        assertTrue(sent.error, sent.ok)
        assertEquals("k3" to "מעולה", phone.replies.single())
        assertEquals("אמא", sent.data["to"])
        assertEquals("WhatsApp", sent.data["app"])
        val noReply = NotificationsReply(phone).invoke(mapOf("from" to "הבנק", "text" to "תודה"), context)
        assertEquals("notifications.reply: not_found", noReply.error)
        val preview = NotificationsReply(
            phone,
        ).invoke(mapOf("from" to "דני", "text" to "כן"), context.copy(dryRun = true))
        assertTrue(preview.ok)
        assertEquals(1, phone.replies.size)
    }

    @Test
    fun `a heart in the name of her chat is no reason to answer in the group`() = runTest {
        val phone = Phone(
            notifications = listOf(
                ActiveNotification("k3", whatsapp, "WhatsApp", "משפחה: אמא", "מי מביא חלות?", at("19:59"), true),
                ActiveNotification("k2", whatsapp, "WhatsApp", "אמא ❤️ (2 הודעות)", "מתי באים?", at("19:40"), true),
            ),
        )
        NotificationsReply(phone).invoke(mapOf("from" to "אמא", "text" to "אני בדרך"), context)
        assertEquals(listOf("k2" to "אני בדרך"), phone.replies)
    }

    @Test
    fun `a reply goes to who wrote, and not to who mentioned them`() = runTest {
        val family = "אבא: בדרך\nרונית: יופי"
        val phone = Phone(
            notifications = listOf(
                ActiveNotification("k4", whatsapp, "WhatsApp", "משפחה: אמא", "מי מביא חלות?", at("19:59"), true),
                ActiveNotification("k3", whatsapp, "WhatsApp", "דני", "ראיתי את אמא שלך", at("19:58"), true),
                ActiveNotification("k2", whatsapp, "WhatsApp", "אמא", "מתי באים?", at("19:40"), true),
                ActiveNotification("k1", whatsapp, "WhatsApp", "משפחה", family, at("17:00"), true),
            ),
        )
        suspend fun reply(to: String) =
            NotificationsReply(phone).invoke(mapOf("from" to to, "text" to "אני בדרך"), context)

        assertEquals("her own chat, and not the group", "אמא", reply("אמא").data["to"])
        assertEquals("in a group", "משפחה", reply("רונית").data["to"])
        assertEquals("notifications.reply: not_found", reply("שלך").error)
        assertEquals(listOf("k2" to "אני בדרך", "k1" to "אני בדרך"), phone.replies)
    }

    @Test
    fun `an answer to nobody by name says whose the newest message is, and sends nothing`() = runTest {
        val phone = Phone(
            notifications = listOf(
                ActiveNotification("k4", "com.bank", "הבנק", "הבנק", "בוצעה עסקה", at("20:01"), false),
                ActiveNotification(
                    "k3",
                    whatsapp,
                    "WhatsApp",
                    "משפחה (2 הודעות) ",
                    "אבא: בדרך\nרונית: מתי?",
                    at("20:00"),
                    true,
                ),
                ActiveNotification("k2", whatsapp, "WhatsApp", "אמא", "מתי באים?", at("19:40"), true),
            ),
        )
        val told = NotificationsLatest(phone).invoke(mapOf("text" to "אנחנו בדרך"), context)
        assertEquals("ההודעה האחרונה היא ממשפחה, ב-WhatsApp: \"רונית: מתי?\".", told.data["text"])
        assertEquals("לענות להתראה של משפחה במילים אנחנו בדרך", told.data["request"])
        assertTrue(phone.replies.isEmpty())
        // And what the request says is what notifications.reply finds.
        NotificationsReply(phone).invoke(mapOf("from" to told.data["from"], "text" to "אנחנו בדרך"), context)
        assertEquals("k3" to "אנחנו בדרך", phone.replies.single())

        val none = NotificationsLatest(Phone()).invoke(mapOf("text" to "כן"), context)
        assertEquals("notifications.latest: not_found", none.error)
    }

    @Test
    fun `what is playing, and a command to a player by name`() = runTest {
        val music = Phone(
            playing = listOf(
                NowPlaying("com.sec.android.app.music", "Samsung Music", "ירושלים של זהב", "נעמי שמר", playing = true),
                NowPlaying("in.krosbits.musicolet", "Musicolet", null, null, playing = false),
            ),
        )
        val now = MediaSession(music).invoke(emptyMap(), context)
        assertEquals("מתנגן עכשיו ב-Samsung Music: ירושלים של זהב, נעמי שמר.", now.data["text"])
        assertEquals(true, now.data["playing"])
        val paused = MediaSession(music).invoke(mapOf("command" to "pause", "app" to "musicolet"), context)
        assertTrue(paused.error, paused.ok)
        assertEquals("in.krosbits.musicolet" to "pause", music.commands.single())
        val silent = MediaSession(Phone()).invoke(emptyMap(), context)
        assertEquals("אף נגן לא מנגן עכשיו.", silent.data["text"])
        assertEquals(
            "media.session: unknown command 'louder'",
            MediaSession(music).invoke(mapOf("command" to "louder"), context).error,
        )
    }

    @Test
    fun `the notifications are cleared, and it says how many`() = runTest {
        assertEquals("ניקיתי 3 התראות.", NotificationsClear(phone).invoke(emptyMap(), context).data["text"])
        assertEquals("אין התראות לנקות.", NotificationsClear(Phone()).invoke(emptyMap(), context).data["text"])
        assertEquals(
            NotificationsRead(Phone(allowed = false)) { zone }.invoke(emptyMap(), context).error,
            NotificationsClear(Phone(allowed = false)).invoke(emptyMap(), context).error,
        )
    }

    @Test
    fun `what is playing moves forward, back, and to its beginning`() = runTest {
        val player = Phone(playing = listOf(NowPlaying("com.player", "Player", "שיעור", null, playing = true)))
        suspend fun ask(way: String, by: Long? = null) =
            MediaSeek(player).invoke(mapOf("way" to way, "by" to by), context).data["text"]
        assertEquals("עברתי שתי דקות קדימה.", ask("forward", 120))
        assertEquals("חזרתי 10 שניות אחורה.", ask("back", 10))
        assertEquals("עברתי 30 שניות קדימה.", ask("forward"))
        assertEquals("חזרתי להתחלה.", ask("start"))
        assertEquals(
            listOf(Duration.ofMinutes(2), Duration.ofSeconds(-10), Duration.ofSeconds(30), null),
            player.moves,
        )
        player.seeks = false
        assertEquals("Player: הנגן הזה לא נותן לעבור בתוך מה שמתנגן.", ask("start"))
        assertEquals(
            "אף נגן לא מנגן עכשיו.",
            MediaSeek(Phone()).invoke(mapOf("way" to "back"), context).data["text"],
        )
    }
}
