package io.github.efrul.ozersheli.platform

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * [MusicPlayers] of the phone. A player that shows its library to cars has a service that any app may connect to, and
 * the connection also gives what controls the player, with no screen and no permission. Many players take commands only
 * from an app that the user trusts with the notifications ([AndroidNotifications]); its active sessions are the second
 * way to a player, one that has already played.
 *
 * Samsung Music shows its library to cars alone, but takes a list of songs from any app ([PLAY_SONGS]). Its library is
 * then that of the music files of the phone ([PhoneSongs]), once the user lets the assistant see them.
 */
class PhoneMusicPlayers(
    private val context: Context,
    private val notifications: AndroidNotifications,
    private val screens: Screens,
    private val songs: PhoneSongs,
    private val scope: CoroutineScope,
) : MusicPlayers {
    override fun trusted(): Boolean = notifications.allowed()

    override fun missing(app: PlayerApp): String? = PhoneSongs.ACCESS.takeIf { app.takesSongs && !songs.allowed() }

    override suspend fun choose(named: String?): PlayerApp? = withContext(Dispatchers.IO) {
        // Looking at every player, with its label, takes a moment.
        if (named != null) return@withContext players(named).firstOrNull()
        val all = players()
        val active = notifications.sessions().sortedByDescending { isPlaying(it) }
        active.firstNotNullOfOrNull { session -> all.firstOrNull { it.packageName == session.packageName } }
            ?: all.firstOrNull { it.packageName == default() }
            ?: all.maxByOrNull { (if (it.search) 2 else 0) + (if (it.library) 1 else 0) }
    }

    override suspend fun others(than: PlayerApp): List<PlayerApp> = withContext(Dispatchers.IO) {
        players().filter { it.library && it.search && it.packageName != than.packageName }
    }

    /** The apps that have a library to show or take a name to play, but for parts of Android that only pass them on. */
    private fun players(only: String? = null): List<PlayerApp> {
        val pm = context.packageManager
        val libraries = pm.queryIntentServices(Intent(LIBRARY).setPackage(only), 0).map { it.serviceInfo }
            .filter { it.exported && it.permission == null }.mapTo(HashSet()) { it.packageName }
        val searches = pm.queryIntentActivities(Intent(SEARCH).setPackage(only), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
        return (searches + libraries)
            .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { PlayerApp(it, label(it), library = it in libraries, search = it in searches, takesSongs(it)) }
            .sortedBy { it.label }
    }

    private fun takesSongs(packageName: String): Boolean = context.packageManager
        .queryBroadcastReceivers(Intent(PLAY_SONGS).setPackage(packageName), 0).any { it.activityInfo.exported }

    /** The player that Android opens for a name, when the user chose one there. */
    private fun default(): String? = context.packageManager
        .resolveActivity(Intent(SEARCH), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private fun label(packageName: String): String {
        val pm = context.packageManager
        return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }

    override suspend fun connect(app: PlayerApp): PlayerLink? = withContext(Dispatchers.Main) {
        // One that takes songs shows its own library to nobody, so it is not asked for it in vain.
        val files = if (app.takesSongs && songs.allowed()) Files(app.packageName) else null
        val browser = if (app.library && files == null) browse(app.packageName) else null
        if (browser != null) {
            val session = MediaController(context, browser.sessionToken)
            return@withContext Link(app, Browsed(browser, session)) { session }
        }
        // It starts only when it is asked to play, so its session is looked for each time.
        val session = { notifications.sessions().firstOrNull { it.packageName == app.packageName } }
        if (files == null && session() == null) null else Link(app, files, session)
    }

    /** The connection to the library of [packageName]; null when it refuses, or does not answer in time. */
    private suspend fun browse(packageName: String): MediaBrowser? {
        val service = context.packageManager.queryIntentServices(Intent(LIBRARY).setPackage(packageName), 0)
            .firstOrNull()?.serviceInfo ?: return null
        var made: MediaBrowser? = null
        val connected = withTimeoutOrNull(CONNECT_MS) {
            suspendCancellableCoroutine { continuation ->
                val answer = object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() = say(true)

                    override fun onConnectionFailed() = say(false)

                    override fun onConnectionSuspended() = say(false)

                    private fun say(connected: Boolean) {
                        if (continuation.isActive) continuation.resume(connected)
                    }
                }
                val component = ComponentName(service.packageName, service.name)
                made = MediaBrowser(context, component, answer, null).also { it.connect() }
            }
        }
        if (connected == true) return made
        made?.disconnect()
        return null
    }

    override suspend fun open(app: PlayerApp, name: String, by: String?, kind: MusicKind?): Screens.Opened {
        val intent = Intent(SEARCH).setPackage(app.packageName).putExtra(SearchManager.QUERY, words(name, by))
            .putExtras(about(name, by, kind))
        return screens.open(intent, app.label)
    }

    /** What a player has, and how something of it is played. */
    private interface Library {
        suspend fun items(parent: String?): List<LibraryItem>

        fun play(id: String)

        fun close() = Unit
    }

    /** The library that a player shows by itself. */
    private inner class Browsed(private val library: MediaBrowser, private val session: MediaController) : Library {
        private val since = SystemClock.elapsedRealtime()

        override suspend fun items(parent: String?): List<LibraryItem> = withContext(Dispatchers.Main) {
            val id = parent ?: library.root
            val says = Channel<List<MediaBrowser.MediaItem>>(Channel.UNLIMITED)
            val listener = object : MediaBrowser.SubscriptionCallback() {
                override fun onChildrenLoaded(of: String, children: List<MediaBrowser.MediaItem>) {
                    says.trySend(children)
                }

                override fun onError(of: String) {
                    says.trySend(emptyList())
                }
            }
            library.subscribe(id, listener)
            // A player that has just started looks for its songs before it shows the top of its library, or shows
            // empty shelves (Musicolet), and says so again once they are full.
            var items = withTimeoutOrNull(if (parent == null) TOP_MS else ITEMS_MS) { says.receive() }.orEmpty()
            while (items.isEmpty()) {
                val left = since + FILLS_MS - SystemClock.elapsedRealtime()
                items = withTimeoutOrNull(left) { says.receive() } ?: break
            }
            library.unsubscribe(id)
            items.mapNotNull(::item)
        }

        private fun item(of: MediaBrowser.MediaItem): LibraryItem? {
            val id = of.mediaId ?: return null
            val title = of.description.title?.toString() ?: return null
            return LibraryItem(id, title, of.description.subtitle?.toString(), of.isPlayable, of.isBrowsable)
        }

        override fun play(id: String) = session.transportControls.playFromMediaId(id, null)

        /** Lets go of the player only after a while: until it plays, the connection is what keeps it running. */
        override fun close() {
            scope.launch(Dispatchers.Main) {
                delay(KEEP_MS)
                library.disconnect()
            }
        }
    }

    /** The music files of the phone, for a player that takes them ([PLAY_SONGS]). */
    private inner class Files(private val packageName: String) : Library {
        private val read = HashMap<String?, List<LibraryItem>>()

        override suspend fun items(parent: String?): List<LibraryItem> = songs.items(parent).also { read[parent] = it }

        /** Plays all of [id], whose songs were read before it. */
        override fun play(id: String) {
            val ids = (read[id] ?: listOf(LibraryItem(id, id))).mapNotNull { it.id.toLongOrNull() }
            val list = Intent(PLAY_SONGS).setPackage(packageName).putExtra("base_uri", Media.EXTERNAL_CONTENT_URI)
                .putExtra("list", ids.toLongArray()).putExtra("listPosition", 0)
            if (ids.isNotEmpty()) context.sendBroadcast(list)
        }
    }

    private inner class Link(
        override val app: PlayerApp,
        private val library: Library?,
        private val session: () -> MediaController?,
    ) : PlayerLink {
        override val tells: Boolean get() = library !is Files || trusted()
        override val nested: Boolean = library !is Files

        override suspend fun items(parent: String?): List<LibraryItem> = library?.items(parent).orEmpty()

        override fun play(id: String) {
            library?.play(id)
        }

        override fun close() {
            library?.close()
        }

        override fun now(): PlayerNow {
            val controller = session() ?: return PlayerNow()
            val metadata = controller.metadata
            return PlayerNow(
                playing = isPlaying(controller),
                title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
                artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
                album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
                queue = controller.queue?.map { it.description.title?.toString().orEmpty() },
                failed = controller.playbackState?.state == PlaybackState.STATE_ERROR,
                position = controller.playbackState?.position ?: 0,
            )
        }

        override fun search(name: String, by: String?, kind: MusicKind?): Boolean {
            val controller = session() ?: return false
            val takes = PlaybackState.ACTION_PLAY_FROM_SEARCH
            if ((controller.playbackState?.actions ?: 0) and takes == 0L) return false
            controller.transportControls.playFromSearch(words(name, by), about(name, by, kind))
            return true
        }

        override fun shuffle(on: Boolean): ModeAnswer =
            mode(SHUFFLE, SHUFFLE_ARGUMENT, if (on) SHUFFLE_ALL else SHUFFLE_NONE, SHUFFLE_ACTIONS, OwnButton.SHUFFLE)

        override fun repeat(what: Repeat): ModeAnswer {
            val value = when (what) {
                Repeat.NONE -> REPEAT_NONE
                Repeat.ONE -> REPEAT_ONE
                Repeat.ALL -> REPEAT_ALL
            }
            return mode(REPEAT, REPEAT_ARGUMENT, value, REPEAT_ACTION, OwnButton.REPEAT)
        }

        /**
         * Android itself has no command for the order and the repeating. Players built on Google's libraries take these
         * two messages, and say so in their actions; others may have a button of their own.
         */
        private fun mode(message: String, argument: String, value: Int, actions: Long, own: Regex): ModeAnswer {
            val controller = session() ?: return ModeAnswer.AWAY
            val state = controller.playbackState ?: return ModeAnswer.AWAY
            val controls = controller.transportControls
            if (state.actions and actions != 0L) {
                controls.sendCustomAction(message, Bundle().apply { putInt(argument, value) })
                return ModeAnswer.SET
            }
            val button = OwnButton.of(state.customActions.orEmpty(), own, value) ?: return ModeAnswer.NO
            controls.sendCustomAction(button.action, button.extras)
            return if (button.sets) ModeAnswer.SET else ModeAnswer.PRESSED
        }
    }

    private fun isPlaying(session: MediaController): Boolean = when (session.playbackState?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
        else -> false
    }

    private fun words(name: String, by: String?): String = listOfNotNull(name, by).joinToString(" ")

    /** What a request by words is about, as `MEDIA_PLAY_FROM_SEARCH` and `onPlayFromSearch` say it. */
    private fun about(name: String, by: String?, kind: MusicKind?): Bundle = Bundle().apply {
        val (focus, extra) = when (kind) {
            MusicKind.ARTIST -> MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE to MediaStore.EXTRA_MEDIA_ARTIST
            MusicKind.ALBUM -> MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE to MediaStore.EXTRA_MEDIA_ALBUM
            MusicKind.PLAYLIST -> PLAYLIST_TYPE to EXTRA_PLAYLIST
            MusicKind.SONG -> SONG_TYPE to MediaStore.EXTRA_MEDIA_TITLE
            else -> ANY_TYPE to null
        }
        putString(MediaStore.EXTRA_MEDIA_FOCUS, focus)
        extra?.let { putString(it, name) }
        if (by != null) putString(MediaStore.EXTRA_MEDIA_ARTIST, by)
    }

    private companion object {
        const val LIBRARY = "android.media.browse.MediaBrowserService"
        const val SEARCH = MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH

        /** Samsung Music plays the songs whose ids in Android's library are in `list` (app-integrations.md §4). */
        const val PLAY_SONGS = "com.samsung.musicplus.intent.action.PLAY_CONTENTS"

        // The names are deprecated in the SDK with the playlists of MediaStore, and stay in use for this.
        const val PLAYLIST_TYPE = "vnd.android.cursor.item/playlist"
        const val EXTRA_PLAYLIST = "android.intent.extra.playlist"
        const val SONG_TYPE = "vnd.android.cursor.item/audio"
        const val ANY_TYPE = "vnd.android.cursor.item/*"

        /** A player that was not running takes a moment to start. */
        const val CONNECT_MS = 6_000L
        const val TOP_MS = 8_000L
        const val ITEMS_MS = 4_000L

        /** How long after it was connected to a player may still be filling its shelves. */
        const val FILLS_MS = 3_000L
        const val KEEP_MS = 15_000L

        // How MediaSessionCompat and Media3 take the order and the repeating (androidx.media 1.7.0, MediaSessionCompat
        // and PlaybackStateCompat). Written here so that two messages do not bring in a library.
        const val SHUFFLE = "android.support.v4.media.session.action.SET_SHUFFLE_MODE"
        const val SHUFFLE_ARGUMENT = "android.support.v4.media.session.action.ARGUMENT_SHUFFLE_MODE"
        const val SHUFFLE_NONE = 0
        const val SHUFFLE_ALL = 1
        const val SHUFFLE_ACTIONS = (1L shl 21) or (1L shl 19)
        const val REPEAT = "android.support.v4.media.session.action.SET_REPEAT_MODE"
        const val REPEAT_ARGUMENT = "android.support.v4.media.session.action.ARGUMENT_REPEAT_MODE"
        const val REPEAT_NONE = 0
        const val REPEAT_ONE = 1
        const val REPEAT_ALL = 2
        const val REPEAT_ACTION = 1L shl 18
    }
}

/**
 * A button that a player made itself for the order or the repeating: its [action] and what to send with it. That of
 * Samsung Music says what it [sets], by the numbers of Google's libraries ("repeat=2"), so it can be told what to set.
 * Of another nobody knows which way a press goes.
 */
internal class OwnButton private constructor(val action: String, val extras: Bundle, val sets: Boolean) {
    companion object {
        /** What players call these buttons. */
        val SHUFFLE = Regex("shuffle|random|אקראי|ערבוב")
        val REPEAT = Regex("repeat|loop|חזרה|חזור")

        private const val UNSET = -1

        /** The one of [buttons] that [own] names, made to set [value] when it can be. */
        fun of(buttons: List<PlaybackState.CustomAction>, own: Regex, value: Int): OwnButton? {
            val button =
                buttons.firstOrNull { own.containsMatchIn("${it.action} ${it.name}".lowercase()) } ?: return null
            val extras = Bundle(button.extras ?: Bundle.EMPTY)
            val key = extras.keySet().firstOrNull { own.matches(it) && extras.getInt(it, UNSET) != UNSET }
            key?.let { extras.putInt(it, value) }
            return OwnButton(button.action, extras, sets = key != null)
        }
    }
}
