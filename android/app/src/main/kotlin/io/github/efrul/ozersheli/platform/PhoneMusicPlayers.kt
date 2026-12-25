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
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 */
class PhoneMusicPlayers(
    private val context: Context,
    private val notifications: AndroidNotifications,
    private val screens: Screens,
    private val scope: CoroutineScope,
) : MusicPlayers {
    override fun trusted(): Boolean = notifications.allowed()

    override suspend fun choose(named: String?): PlayerApp? = withContext(Dispatchers.IO) {
        val all = players()
        if (named != null) return@withContext all.firstOrNull { it.packageName == named }
        val active = notifications.sessions().sortedByDescending { isPlaying(it) }
        active.firstNotNullOfOrNull { session -> all.firstOrNull { it.packageName == session.packageName } }
            ?: all.firstOrNull { it.packageName == default() }
            ?: all.maxByOrNull { (if (it.search) 2 else 0) + (if (it.library) 1 else 0) }
    }

    /** The apps that have a library to show or take a name to play, but for parts of Android that only pass them on. */
    private fun players(): List<PlayerApp> {
        val pm = context.packageManager
        val libraries = pm.queryIntentServices(Intent(LIBRARY), 0).map { it.serviceInfo }
            .filter { it.exported && it.permission == null }.mapTo(HashSet()) { it.packageName }
        val searches = pm.queryIntentActivities(Intent(SEARCH), 0).mapTo(HashSet()) { it.activityInfo.packageName }
        return (searches + libraries)
            .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { PlayerApp(it, label(it), library = it in libraries, search = it in searches) }
            .sortedBy { it.label }
    }

    /** The player that Android opens for a name, when the user chose one there. */
    private fun default(): String? = context.packageManager
        .resolveActivity(Intent(SEARCH), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private fun label(packageName: String): String {
        val pm = context.packageManager
        return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }

    override suspend fun connect(app: PlayerApp): PlayerLink? = withContext(Dispatchers.Main) {
        val browser = if (app.library) browse(app.packageName) else null
        if (browser != null) return@withContext Link(app, MediaController(context, browser.sessionToken), browser)
        notifications.sessions().firstOrNull { it.packageName == app.packageName }?.let { Link(app, it, null) }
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

    private inner class Link(
        override val app: PlayerApp,
        private val controller: MediaController,
        private val browser: MediaBrowser?,
    ) : PlayerLink {
        override suspend fun items(parent: String?): List<LibraryItem> {
            val library = browser ?: return emptyList()
            return withContext(Dispatchers.Main) {
                val id = parent ?: library.root
                // A player that has just started looks for its songs before it shows the top of its library.
                val answer = withTimeoutOrNull(if (parent == null) TOP_MS else ITEMS_MS) {
                    suspendCancellableCoroutine { continuation ->
                        val listener = object : MediaBrowser.SubscriptionCallback() {
                            override fun onChildrenLoaded(of: String, children: List<MediaBrowser.MediaItem>) {
                                if (continuation.isActive) continuation.resume(children)
                            }

                            override fun onError(of: String) {
                                if (continuation.isActive) continuation.resume(emptyList())
                            }
                        }
                        library.subscribe(id, listener)
                    }
                }
                library.unsubscribe(id)
                answer.orEmpty().mapNotNull(::item)
            }
        }

        private fun item(of: MediaBrowser.MediaItem): LibraryItem? {
            val id = of.mediaId ?: return null
            val title = of.description.title?.toString() ?: return null
            return LibraryItem(id, title, of.description.subtitle?.toString(), of.isPlayable, of.isBrowsable)
        }

        override fun now(): PlayerNow {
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

        override fun play(id: String) = controller.transportControls.playFromMediaId(id, null)

        override fun search(name: String, by: String?, kind: MusicKind?): Boolean {
            val takes = PlaybackState.ACTION_PLAY_FROM_SEARCH
            if ((controller.playbackState?.actions ?: 0) and takes == 0L) return false
            controller.transportControls.playFromSearch(words(name, by), about(name, by, kind))
            return true
        }

        override fun shuffle(on: Boolean): ModeAnswer =
            mode(SHUFFLE, SHUFFLE_ARGUMENT, if (on) SHUFFLE_ALL else SHUFFLE_NONE, SHUFFLE_ACTIONS, OWN_SHUFFLE)

        override fun repeat(what: Repeat): ModeAnswer {
            val value = when (what) {
                Repeat.NONE -> REPEAT_NONE
                Repeat.ONE -> REPEAT_ONE
                Repeat.ALL -> REPEAT_ALL
            }
            return mode(REPEAT, REPEAT_ARGUMENT, value, REPEAT_ACTION, OWN_REPEAT)
        }

        /**
         * Android itself has no command for the order and the repeating. Players built on Google's libraries take these
         * two messages, and say so in their actions; others may have a button of their own.
         */
        private fun mode(message: String, argument: String, value: Int, actions: Long, own: Regex): ModeAnswer {
            val state = controller.playbackState ?: return ModeAnswer.NO
            val controls = controller.transportControls
            if (state.actions and actions != 0L) {
                controls.sendCustomAction(message, Bundle().apply { putInt(argument, value) })
                return ModeAnswer.SET
            }
            val button = state.customActions.orEmpty()
                .firstOrNull { own.containsMatchIn("${it.action} ${it.name}".lowercase()) } ?: return ModeAnswer.NO
            controls.sendCustomAction(button, button.extras)
            return ModeAnswer.PRESSED
        }

        /** Lets go of the player only after a while: until it plays, the connection is what keeps it running. */
        override fun close() {
            val open = browser ?: return
            scope.launch(Dispatchers.Main) {
                delay(KEEP_MS)
                open.disconnect()
            }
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

        // The names are deprecated in the SDK with the playlists of MediaStore, and stay in use for this.
        const val PLAYLIST_TYPE = "vnd.android.cursor.item/playlist"
        const val EXTRA_PLAYLIST = "android.intent.extra.playlist"
        const val SONG_TYPE = "vnd.android.cursor.item/audio"
        const val ANY_TYPE = "vnd.android.cursor.item/*"

        /** A player that was not running takes a moment to start. */
        const val CONNECT_MS = 6_000L
        const val TOP_MS = 8_000L
        const val ITEMS_MS = 4_000L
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

        /** What players call their own buttons. */
        val OWN_SHUFFLE = Regex("shuffle|random|אקראי|ערבוב")
        val OWN_REPEAT = Regex("repeat|loop|חזרה")
    }
}
