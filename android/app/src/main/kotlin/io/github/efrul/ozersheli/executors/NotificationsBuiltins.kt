package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.ActiveNotification
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.ContactName
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.NowPlaying
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Without notification access a builtin fails so, and the card's button opens the system settings. */
private val noAccess get() = BuiltinResult.fail(MissingAccess.reason(AndroidNotifications.ACCESS))

/** [app] as the request named it: a package written out, or a part of the app's name ("וואטסאפ"). */
private fun ofApp(packageName: String, label: String, app: String?): Boolean = app == null ||
    packageName == app ||
    label.contains(app, ignoreCase = true)

/**
 * `notifications.read { app?, from?, limit? }` → `count`, `items` (`app`, `title`, `text`, `time`), `first` and `text`:
 * "יש 2 התראות:" and a line a notification, newest first ("וואטסאפ · אמא: אני בדרך"), up to `limit` (5, at most 10).
 * `from` keeps the notifications whose title or text holds it (usually who wrote); `app` the ones of one app. None is an
 * answer ("אין התראות."). Without notification access it fails with [AndroidNotifications.ACCESS].
 */
class NotificationsRead(private val source: NotificationSource, private val zone: () -> ZoneId) : Builtin {
    override val id = "notifications.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!source.allowed()) return noAccess
        val all = source.active() ?: return BuiltinResult.fail("notifications.read: not_ready")
        val app = Args.string(args, "app")
        val from = Args.string(args, "from")
        val limit = (Args.int(args, "limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val matching = all.filter { n ->
            ofApp(n.packageName, n.app, app) &&
                (from == null || n.title?.contains(from) == true || n.text?.contains(from) == true)
        }
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone())
        val items = matching.map { n ->
            mapOf(
                "app" to n.app,
                "title" to n.title?.let(ContactName::said),
                "text" to n.text,
                "time" to time.format(Instant.ofEpochMilli(n.postedAt)),
            )
        }
        return BuiltinResult(
            data = buildMap {
                put("count", matching.size)
                put("items", items)
                items.firstOrNull()?.let { put("first", it) }
                put("text", text(matching, limit, app, from))
            },
        )
    }

    private fun text(matching: List<ActiveNotification>, limit: Int, app: String?, from: String?): String {
        if (matching.isEmpty()) {
            return when {
                from != null -> "אין התראה מ$from."
                app != null -> "אין התראות מ$app."
                else -> "אין התראות."
            }
        }
        val head = if (matching.size == 1) "יש התראה אחת:" else "יש ${matching.size} התראות:"
        val lines = matching.take(limit).map { n ->
            val what = listOfNotNull(n.title?.let(ContactName::said), n.text).joinToString(": ")
            "${n.app} · $what"
        }
        val more = (matching.size - limit).takeIf { it > 0 }?.let { listOf("ועוד $it.") }.orEmpty()
        return (listOf(head) + lines + more).joinToString("\n")
    }

    private companion object {
        const val DEFAULT_LIMIT = 5
        const val MAX_LIMIT = 10
    }
}

/**
 * `notifications.reply { from, text, app? }`: answers the newest notification from `from` that takes a written reply: by
 * its title, first one that is just their name, or, when no title says it, by who wrote in a group. Someone who is only
 * mentioned in a message is not who is answered. It goes through its own reply action (the app sends it). → `to` (the
 * notification's title), `app` and `text`. In the catalog `confirm: always`: it sends a message. Fails with
 * `notifications.reply: not_found` when there is no such notification.
 */
class NotificationsReply(private val source: NotificationSource) : Builtin {
    override val id = "notifications.reply"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val from = Args.string(args, "from") ?: return BuiltinResult.fail("missing from")
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        if (!source.allowed()) return noAccess
        val all = source.active() ?: return BuiltinResult.fail("notifications.reply: not_ready")
        val app = Args.string(args, "app")
        val open = all.filter { n -> n.canReply && ofApp(n.packageName, n.app, app) }
        // Their own chat first: a group's title can be "משפחה: אמא", and everyone in it would get the answer.
        val target = open.firstOrNull { it.title?.let(::alone) == alone(from) }
            ?: open.firstOrNull { it.title?.contains(from) == true }
            ?: open.firstOrNull { n -> n.text?.lineSequence()?.any { writer(it)?.contains(from) == true } == true }
            ?: return BuiltinResult.fail("notifications.reply: not_found")
        if (context.dryRun) {
            return BuiltinResult(
                data = mapOf("to" to target.title?.let(ContactName::said), "app" to target.app, "text" to text),
            )
        }
        if (!source.reply(target.key, text)) return BuiltinResult.fail("notifications.reply: failed")
        return BuiltinResult(
            data = mapOf(
                "to" to (target.title?.let(ContactName::said) ?: from),
                "app" to target.app,
                "text" to text,
            ),
        )
    }

    /** [title] without what is not a name in it: "אמא" of "אמא ❤️" and of "אמא (3 הודעות)". */
    private fun alone(title: String): String = ContactName.said(title).substringBefore(" (")
        .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(SPACES, " ")

    private companion object {
        val SPACES = Regex(" +")
    }

    /** Who wrote [line] of a group, whose name is the title: "אמא" of "אמא: מתי אתם באים?". Not who is mentioned in it. */
    private fun writer(line: String): String? = line.substringBefore(':', "").ifEmpty { null }
}

/**
 * `notifications.latest { text }`: who `text` would answer when nobody is named ("תענה לו שאני בדרך"): the newest
 * notification that takes a written reply → `from`, `app`, `message` (its last line), `text`, and `request`, which
 * answers it by name. It sends nothing: `notifications.reply` does, and asks first. Fails with
 * `notifications.latest: not_found` when there is no such notification.
 */
class NotificationsLatest(private val source: NotificationSource) : Builtin {
    override val id = "notifications.latest"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val answer = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        if (!source.allowed()) return noAccess
        val all = source.active() ?: return BuiltinResult.fail("notifications.latest: not_ready")
        val newest = all.filter { it.canReply }.firstNotNullOfOrNull { n -> name(n.title)?.let { it to n } }
            ?: return BuiltinResult.fail("notifications.latest: not_found")
        val (from, notification) = newest
        val message = notification.text?.lineSequence()?.lastOrNull { it.isNotBlank() }?.trim()
        val quoted = message?.let { ": \"$it\"" }.orEmpty()
        return BuiltinResult(
            data = mapOf(
                "from" to from,
                "app" to notification.app,
                "message" to message,
                "text" to
                    "ההודעה האחרונה היא ${hebrewPrefix("מ", from)}, ${hebrewPrefix("ב", notification.app)}$quoted.",
                "request" to "לענות להתראה של $from במילים $answer",
            ),
        )
    }

    /** "משפחה" of "משפחה (3 הודעות)" and "אמא" of "אמא ❤": a part of the title that can be said, or null. */
    private fun name(title: String?): String? = title?.let(ContactName::said)?.substringBefore(" (")
        ?.trimEnd { !it.isLetterOrDigit() }?.takeIf { it.isNotBlank() }
}

/**
 * `media.session { command?, app? }`: the players with a media session. Without `command`, what is playing →
 * `playing`, `title`, `artist`, `app`, `package` and `text` ("מתנגן עכשיו ב-Samsung Music: ירושלים של זהב, נעמי שמר.",
 * or "אף נגן לא מנגן עכשיו."). With `command` (`play`, `pause`, `next`, `previous`, `stop`), sends it to the player of
 * `app`, or to the one playing → `done`, `app`. Unlike `media.control`, it reaches a player by name, not the last one.
 */
class MediaSession(private val source: NotificationSource) : Builtin {
    override val id = "media.session"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!source.allowed()) return noAccess
        val players = source.players() ?: return BuiltinResult.fail("media.session: not_ready")
        val app = Args.string(args, "app")
        val command = Args.string(args, "command")
        val player = players.firstOrNull { ofApp(it.packageName, it.app, app) }
        if (command == null) return nowPlaying(player?.takeIf { it.playing || app != null })
        player ?: return BuiltinResult.fail("media.session: not_found")
        if (command !in COMMANDS) return BuiltinResult.fail("media.session: unknown command '$command'")
        if (!context.dryRun && !source.control(player.packageName, command)) {
            return BuiltinResult.fail("media.session: failed")
        }
        return BuiltinResult(data = mapOf("done" to true, "app" to player.app, "package" to player.packageName))
    }

    private fun nowPlaying(player: NowPlaying?): BuiltinResult {
        if (player == null) return BuiltinResult(data = mapOf("playing" to false, "text" to "אף נגן לא מנגן עכשיו."))
        val what = listOfNotNull(player.title, player.artist).joinToString(", ")
        val text = when {
            !player.playing -> "${player.app} לא מנגנת עכשיו."
            what.isEmpty() -> "מתנגן עכשיו ב-${player.app}."
            else -> "מתנגן עכשיו ב-${player.app}: $what."
        }
        return BuiltinResult(
            data = buildMap {
                put("playing", player.playing)
                player.title?.let { put("title", it) }
                player.artist?.let { put("artist", it) }
                put("app", player.app)
                put("package", player.packageName)
                put("text", text)
            },
        )
    }

    private companion object {
        val COMMANDS = setOf("play", "pause", "next", "previous", "stop")
    }
}

/** `notifications.clear`: dismisses all that the user could swipe away → `count` and `text` ("ניקיתי 5 התראות."). */
class NotificationsClear(private val source: NotificationSource) : Builtin {
    override val id = "notifications.clear"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!source.allowed()) return noAccess
        val count = if (context.dryRun) 0 else source.clear()
        val text = when (count) {
            null -> return BuiltinResult.fail("notifications.clear: not_ready")
            0 -> "אין התראות לנקות."
            1 -> "ניקיתי התראה אחת."
            else -> "ניקיתי $count התראות."
        }
        return BuiltinResult(data = mapOf("count" to count, "text" to text))
    }
}

/**
 * `media.seek { way, by? }`: moves what is playing `forward` or `back` by `by` (a duration, half a minute without it), or
 * to its `start` → `done` and `text` ("עברתי 30 שניות קדימה."). Through the media session of the player, so it needs
 * notification access; a player that lets nobody do it is told of.
 */
class MediaSeek(private val source: NotificationSource) : Builtin {
    override val id = "media.seek"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val way = Args.string(args, "way")
        if (way !in WAYS) return BuiltinResult.fail("media.seek: unknown way '$way'")
        if (!source.allowed()) return noAccess
        val by = Duration.ofSeconds(Args.long(args, "by") ?: DEFAULT_SECONDS)
        val player = source.players()?.firstOrNull() ?: return result(false, "אף נגן לא מנגן עכשיו.")
        val change = when (way) {
            "start" -> null
            "back" -> by.negated()
            else -> by
        }
        if (!context.dryRun &&
            !source.seek(player.packageName, change)
        ) {
            return result(false, "${player.app}: הנגן הזה לא נותן לעבור בתוך מה שמתנגן.")
        }
        return result(
            true,
            when (way) {
                "start" -> "חזרתי להתחלה."
                "back" -> "חזרתי ${HebrewText.duration(by.seconds)} אחורה."
                else -> "עברתי ${HebrewText.duration(by.seconds)} קדימה."
            },
        )
    }

    private fun result(done: Boolean, text: String) = BuiltinResult(data = mapOf("done" to done, "text" to text))

    private companion object {
        val WAYS = setOf("forward", "back", "start")
        const val DEFAULT_SECONDS = 30L
    }
}
