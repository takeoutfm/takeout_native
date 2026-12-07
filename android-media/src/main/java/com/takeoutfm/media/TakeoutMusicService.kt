package com.takeoutfm.media

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.takeoutfm.media.auto.TakeoutBrowseTree
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.takeoutfm.media.offline.PlayedDownloads
import com.takeoutfm.media.offline.TakeoutMediaCache
import com.takeoutfm.shared.listen.ListenReporter
import com.takeoutfm.shared.music.MusicHistory
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.music.StreamHistory
import com.takeoutfm.shared.progress.TakeoutProgress
import com.takeoutfm.shared.settings.RepeatSetting

/**
 * Plays music in the background: owns the music player and its queue, so playback continues
 * while browsing (or with the app in the background), and exposes a media library session so
 * remote keys, Assistant, the system's now-playing controls and Android Auto (browsing
 * [browseTree]) work anywhere. The UI talks to it
 * through [MusicPlayer]. Video playback stays screen-scoped and separate.
 *
 * Each app subclasses it (declared in its manifest) to supply its singletons and the screen
 * that opening the session returns to; they're used from [onCreate] on, after injection.
 */
abstract class TakeoutMusicService : MediaLibraryService() {
    protected abstract val playerFactory: TakeoutPlayerFactory
    protected abstract val listenReporter: ListenReporter

    /** Recently Played, which the playing queue's position is saved into. */
    protected abstract val history: MusicHistory

    /** Where songs heard on live streams are recorded; null to not keep them. */
    protected open val streamHistory: StreamHistory? = null

    /** Tracks kept on the device (downloads, Playback Caching); null to always stream. */
    protected open val mediaCache: TakeoutMediaCache? = null

    /**
     * The app's download service: with it (and [mediaCache]), tracks that Playback Caching
     * cached whole while playing are listed as downloads.
     */
    protected open val downloadService: Class<out androidx.media3.exoplayer.offline.DownloadService>? = null

    /** Where podcast episodes' positions are saved; null to not save them. */
    protected open val progress: TakeoutProgress? = null

    /** What Android Auto and other media browsers can browse; null for none (the TV). */
    protected open val browseTree: TakeoutBrowseTree? = null

    /** Favorite tracks for the system controls' ♥ button; null for no button. */
    protected open val music: TakeoutMusicRepository? = null

    /** Where a live station's schedule comes from, to follow it ([LiveFollower]); null not to. */
    protected open val radio: TakeoutMusicRepository? get() = music

    /**
     * How much of a live station to keep queued; longer where the network may go (the watch,
     * the phone with Android Auto).
     */
    protected open val liveWindow: kotlin.time.Duration = TakeoutMusicRepository.LiveWindow

    /** Where Repeat All is kept between queues and restarts; null to start each player with repeat off. */
    protected open val repeatSetting: RepeatSetting? = null

    /** App-specific player options (e.g. Wear OS's output checks), applied last. */
    protected open fun configure(builder: ExoPlayer.Builder): ExoPlayer.Builder = builder

    /** App-specific listeners on the new player (e.g. Wear OS's output picker). */
    protected open fun onPlayerCreated(player: ExoPlayer) {}

    /** The activity the system's now-playing controls open. */
    protected abstract val sessionActivity: Class<out Activity>

    private var session: MediaLibrarySession? = null
    private var listenTracker: ListenTracker? = null
    private var podcastProgress: PodcastProgress? = null
    private var historyProgress: HistoryProgress? = null
    private var savedRepeat: SavedRepeat? = null
    private var playedDownloads: PlayedDownloads? = null
    private var liveFollower: LiveFollower? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var behindLive = false
    private var waitingForNetwork = false

    /** What the app's player shows besides the player's own state: [BehindLiveKey], [WaitingKey]. */
    private fun publishExtras() {
        session?.sessionExtras = Bundle().apply {
            putBoolean(BehindLiveKey, behindLive)
            putBoolean(WaitingKey, waitingForNetwork)
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        // Waits out a network change instead of failing (PLAY-14); says so through the session.
        val networkWait = NetworkWait(onWaiting = { waiting ->
            mainHandler.post {
                waitingForNetwork = waiting
                publishExtras()
            }
        })
        val player = playerFactory.builder(mediaCache, loadErrorHandlingPolicy = networkWait)
            // Music: pauses for calls, other apps' audio and video in this app; resumes after
            // short interruptions.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            // Podcasts' seek buttons (PodcastButtons).
            .setSeekBackIncrementMs(SeekBackMs)
            .setSeekForwardIncrementMs(SeekForwardMs)
            .let(::configure)
            .build()
            .also { playerFactory.addDebugLogging(it) }
            .also { it.addAnalyticsListener(networkWait) }
            .also(::onPlayerCreated)
        // Reports plays to Takeout / ListenBrainz per the Music settings.
        listenTracker = ListenTracker(player, listenReporter).also { it.attach() }
        player.addListener(StreamTitles(player, streamHistory))
        // A stream that fails tries its other sources (RADIO-2).
        player.addListener(StreamFallback(player))
        // The network gone for a while (PLAY-14): paused, so play (which prepares again) tries
        // once more from where it was.
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (error.isNetworkError) player.pause()
            }
        })
        historyProgress = HistoryProgress(player, history).also { it.attach() }
        val cache = mediaCache
        val downloads = downloadService
        if (cache != null && downloads != null) {
            playedDownloads = PlayedDownloads(this, player, cache, history, downloads).also { it.attach() }
        }
        progress?.let { podcastProgress = PodcastProgress(player, it).also { p -> p.attach() } }
        repeatSetting?.let { savedRepeat = SavedRepeat(player, it).also { r -> r.attach() } }
        radio?.let { repository ->
            liveFollower = LiveFollower(player, repository, scope, liveWindow) { behind ->
                behindLive = behind
                publishExtras()
            }.also { it.attach() }
        }

        // Opening the session from the system's now-playing controls returns to the app.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, sessionActivity)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // The system controls show a stream's song, not just the station (StreamTitlePlayer).
        session = MediaLibrarySession.Builder(this, StreamTitlePlayer(player), LibraryCallback())
            .setId("music")
            .setSessionActivity(openApp)
            .build()
            .also { player.addListener(SessionButtons(it)) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Nothing playing when the app is swiped away: stop rather than linger. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        listenTracker?.detach()
        podcastProgress?.detach()
        historyProgress?.detach()
        historyProgress = null
        playedDownloads?.detach()
        playedDownloads = null
        savedRepeat?.detach()
        savedRepeat = null
        liveFollower?.detach()
        liveFollower = null
        listenTracker = null
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /**
     * A live stream's "now playing" text (ICY metadata) only reaches listeners on the player
     * itself, and the item's own title outranks it in the merged metadata; so copy it into the
     * playing item's metadata extras, where [MusicPlayer] (and its controller) sees it. A
     * metadata-only replace doesn't interrupt playback.
     */
    @OptIn(UnstableApi::class)
    private class StreamTitles(
        private val player: ExoPlayer,
        private val history: StreamHistory?,
    ) : Player.Listener {
        override fun onMetadata(metadata: Metadata) {
            val title = (0 until metadata.length())
                .map { metadata[it] }
                .filterIsInstance<IcyInfo>()
                .firstNotNullOfOrNull { it.title?.trim()?.takeIf { t -> t.isNotEmpty() } }
                ?: return
            val index = player.currentMediaItemIndex
            val item = player.currentMediaItem ?: return
            if (item.mediaMetadata.extras?.getString(StreamTitleKey) == title) return
            history?.heard(
                station = item.mediaMetadata.title?.toString().orEmpty(),
                imageUri = item.mediaMetadata.artworkUri?.toString().orEmpty(),
                title = title,
            )
            val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
                putString(StreamTitleKey, title)
            }
            player.replaceMediaItem(
                index,
                item.buildUpon()
                    .setMediaMetadata(
                        item.mediaMetadata.buildUpon()
                            .setExtras(extras)
                            // Changes the combined metadata, so the session hears of
                            // it and StreamTitlePlayer shows the song.
                            .setSubtitle(title)
                            .build()
                    )
                    .build()
            )
        }
    }

    private val seekBack = SessionCommand(SeekBackAction, Bundle.EMPTY)
    private val seekForward = SessionCommand(SeekForwardAction, Bundle.EMPTY)
    private val toggleFavorite = SessionCommand(FavoriteAction, Bundle.EMPTY)
    private val cycleRepeat = SessionCommand(RepeatAction, Bundle.EMPTY)
    private val jumpToLive = SessionCommand(JumpToLiveAction, Bundle.EMPTY)

    /**
     * The system controls' extra buttons (the notification, Android Auto): back 10 s and
     * forward 30 s in place of previous / next for podcast episodes; ♥ (with [music]) and repeat
     * for tracks; only ♥ for a live station's track; none for live streams.
     */
    private fun mediaButtons(player: Player): List<CommandButton> {
        val item = player.currentMediaItem ?: return emptyList()
        return when {
            item.isPodcast -> listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
                    .setSessionCommand(seekBack)
                    .setDisplayName(getString(R.string.seek_back))
                    .setSlots(CommandButton.SLOT_BACK)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
                    .setSessionCommand(seekForward)
                    .setDisplayName(getString(R.string.seek_forward))
                    .setSlots(CommandButton.SLOT_FORWARD)
                    .build(),
            )
            item.mediaId.isEmpty() -> emptyList()
            item.liveSlot != null -> listOfNotNull(favoriteButton(item))
            else -> listOfNotNull(
                favoriteButton(item),
                CommandButton.Builder(
                    when (player.repeatMode) {
                        Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                        Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                        else -> CommandButton.ICON_REPEAT_OFF
                    }
                )
                    .setSessionCommand(cycleRepeat)
                    .setDisplayName(
                        getString(
                            when (player.repeatMode) {
                                Player.REPEAT_MODE_ONE -> R.string.repeat_one
                                Player.REPEAT_MODE_ALL -> R.string.repeat_all
                                else -> R.string.repeat_off
                            }
                        )
                    )
                    .setSlots(CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        }
    }

    private fun favoriteButton(item: MediaItem): CommandButton? = music?.let {
        val favorite = item.mediaId in it.favoriteTrackEtags.value
        CommandButton.Builder(if (favorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setSessionCommand(toggleFavorite)
            .setDisplayName(getString(if (favorite) R.string.unfavorite else R.string.favorite))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
    }

    private val sessionCommands: SessionCommands =
        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            .add(seekBack)
            .add(seekForward)
            .add(toggleFavorite)
            .add(cycleRepeat)
            .add(jumpToLive)
            .build()

    /** What the system controls offer for what's playing. */
    private enum class Controls { Tracks, Podcast, Live }

    private val Player.controls: Controls
        get() = when {
            currentMediaItem?.isPodcast == true -> Controls.Podcast
            currentMediaItem?.liveSlot != null || playingStream -> Controls.Live
            else -> Controls.Tracks
        }

    /**
     * A stream (RADIO-3): no etag (its media id) and no length, as the app's own player tells
     * them apart (MusicPlayer's isLive). Its length is unknown until it loads, which changes the
     * timeline and so is looked at again.
     */
    private val Player.playingStream: Boolean
        get() = currentMediaItem?.mediaId?.isEmpty() == true &&
            (isCurrentMediaItemLive || duration == C.TIME_UNSET)

    /**
     * Without previous / next for a podcast episode, so its seek buttons take their places; and
     * only play / pause for a live station's track (RADIO-10) or a stream (RADIO-3): no
     * skipping, no seek bar.
     */
    private fun playerCommands(controls: Controls): Player.Commands = when (controls) {
        Controls.Tracks -> MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
        Controls.Podcast -> MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            .removeAll(
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            )
            .build()
        Controls.Live -> MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            .removeAll(
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SET_REPEAT_MODE,
                Player.COMMAND_SET_SHUFFLE_MODE,
            )
            .build()
    }

    /**
     * The system's controls (the notification, which the platform session and so Android Auto
     * follow) and other apps' controllers get [mediaButtons] / [playerCommands]; the app's own
     * player keeps every command.
     */
    private fun MediaSession.followsPodcastButtons(controller: MediaSession.ControllerInfo) =
        isMediaNotificationController(controller) || controller.packageName != packageName

    /**
     * Keeps [mediaButtons] current as the playing item, the repeat mode or the favorites change,
     * and switches previous / next off for the system controls while a podcast plays.
     */
    private inner class SessionButtons(private val session: MediaSession) : Player.Listener {
        private var controls = Controls.Tracks

        init {
            music?.let { music ->
                scope.launch { music.loadFavoriteTracks() }
                scope.launch { music.favoriteTrackEtags.collect { update() } }
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (!events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) return
            val now = player.controls
            if (now != controls) {
                controls = now
                session.connectedControllers.filter { session.followsPodcastButtons(it) }.forEach {
                    session.setAvailableCommands(it, sessionCommands, playerCommands(now))
                }
            }
            update()
        }

        private fun update() = session.setMediaButtonPreferences(mediaButtons(session.player))
    }

    /**
     * The library session's answers: browsing and search from [browseTree] (empty without one),
     * and playing a browsed item expands it into its whole queue. Items from the app's own
     * controller arrive without their stream URI (Media3 doesn't pass `localConfiguration` to the
     * session); [MusicPlayer] puts it in the request metadata, and this restores it.
     */
    @OptIn(UnstableApi::class)
    private inner class LibraryCallback : MediaLibraryService.MediaLibrarySession.Callback {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val controls = session.player.controls
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .apply { if (session.followsPodcastButtons(controller)) setAvailablePlayerCommands(playerCommands(controls)) }
                .setMediaButtonPreferences(mediaButtons(session.player))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                SeekBackAction -> session.player.seekBack()
                SeekForwardAction -> session.player.seekForward()
                FavoriteAction -> {
                    val etag = session.player.currentMediaItem?.mediaId.orEmpty()
                    val music = music
                    if (etag.isEmpty() || music == null) return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    // The button follows favoriteTrackEtags, which changes right away.
                    scope.launch { runCatching { music.setTrackFavorite(etag, etag !in music.favoriteTrackEtags.value) } }
                }
                RepeatAction -> session.player.repeatMode = when (session.player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                JumpToLiveAction -> liveFollower?.jumpToLive()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val tree = browseTree ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED))
            return Futures.immediateFuture(LibraryResult.ofItem(tree.root(), params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val tree = browseTree ?: return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
            try {
                val all = tree.children(parentId)
                if (parentId == TakeoutBrowseTree.Radio) refreshRadioLater(session, tree.radioRefreshAtMs, all.size)
                val from = (page * pageSize).coerceAtMost(all.size)
                LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, (from + pageSize).coerceAtMost(all.size))), params)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        private var radioRefresh: kotlinx.coroutines.Job? = null

        /**
         * Tells browsers the Radio folder changed when what's on it ends ([atMs]), so a car
         * showing it asks again (and that asking arms the next one): nothing runs once no one
         * is browsing it.
         */
        private fun refreshRadioLater(session: MediaLibrarySession, atMs: Long, count: Int) {
            radioRefresh?.cancel()
            if (atMs <= 0) return
            radioRefresh = scope.launch {
                kotlinx.coroutines.delay((atMs - System.currentTimeMillis()).coerceAtLeast(1_000L) + 500)
                session.notifyChildrenChanged(TakeoutBrowseTree.Radio, count, null)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            val tree = browseTree ?: return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED))
            scope.launch {
                val count = runCatching { tree.search(query).size }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val tree = browseTree ?: return@future LibraryResult.ofError(SessionError.ERROR_NOT_SUPPORTED)
            try {
                val all = tree.search(query)
                val from = (page * pageSize).coerceAtMost(all.size)
                LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, (from + pageSize).coerceAtMost(all.size))), params)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val tree = browseTree
            val single = mediaItems.singleOrNull()
            // A browsed item, or "play …" by voice: the queue it stands for.
            val failure = runCatching {
                if (tree != null && single != null) {
                    tree.queue(single.mediaId)
                        ?: single.requestMetadata.searchQuery?.let { q -> tree.searchQueue(q) }
                } else {
                    null
                }
            }
            val queue = failure.getOrNull()
            if (queue != null && tree != null) {
                MediaSession.MediaItemsWithStartPosition(tree.startPlaying(queue), queue.startIndex, queue.startPositionMs)
            } else {
                val items = withUris(mediaItems)
                // Nothing to play (a voice request for nothing found, the server unreachable): fail
                // the request rather than hand the player items it can't play, which crashes it.
                if (items.isEmpty() || items.any { it.localConfiguration == null }) {
                    val asked = single?.let { "id=${it.mediaId} query=${it.requestMetadata.searchQuery}" } ?: "${mediaItems.size} items"
                    android.util.Log.w(LogTag, "Nothing to play for $asked", failure.exceptionOrNull())
                    throw IllegalArgumentException("Nothing to play for $asked")
                }
                MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(withUris(mediaItems))

        private fun withUris(items: List<MediaItem>): MutableList<MediaItem> = items.map { item ->
            val uri = item.requestMetadata.mediaUri
            if (item.localConfiguration == null && uri != null) item.buildUpon().setUri(uri).build() else item
        }.toMutableList()
    }
}

private const val LogTag = "TakeoutMusicService"
private const val SeekBackMs = 10_000L
private const val SeekForwardMs = 30_000L
private const val SeekBackAction = "takeout.SEEK_BACK"
private const val SeekForwardAction = "takeout.SEEK_FORWARD"
private const val FavoriteAction = "takeout.FAVORITE"
private const val RepeatAction = "takeout.REPEAT"

/** Tunes in to the playing live station again (the app's "Jump to live"). */
internal const val JumpToLiveAction = "takeout.JUMP_TO_LIVE"

/** True in the session's extras while a live station plays behind live. */
internal const val BehindLiveKey = "takeout.behindLive"

/** In the session's extras: playback waits for the network (PLAY-14, [NetworkWait]). */
internal const val WaitingKey = "takeout.waitingForNetwork"
