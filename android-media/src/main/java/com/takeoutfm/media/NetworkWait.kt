package com.takeoutfm.media

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import androidx.media3.exoplayer.upstream.Loader
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/**
 * Playback rides out a network change (PLAY-14): leaving Wi-Fi for mobile data, or a short drop.
 *
 * As a [androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy], it keeps retrying a load that
 * fails for want of a network ([isNetworkError]: anything but the server's answer or the file
 * itself), a second or few apart, while what's buffered plays on; the load goes on from where it
 * stopped once the network is back, the next track's included. It fails, with a network error
 * (play prepares the player again, from where it was), only once playback has stood still for
 * [giveUpMs] (out of buffered audio, or paused) and the errors have gone on as long. Server
 * errors (5xx) keep ExoPlayer's few retries, and errors that retrying can't mend (the file can't
 * be read, a 404) fail at once: a track that can't play (PLAY-12), a stream's next source
 * (RADIO-2).
 *
 * As an [AnalyticsListener] on the player, it tells [onWaiting] when it starts and stops waiting:
 * from a network error until data flows again (or the player is ready, or gives up). The Now
 * Playing screens show "Waiting for the network…" while playback waits on it. It also logs each
 * load and playback error with its causes, release builds included: the only trace of one on a
 * phone in the car.
 *
 * [onWaiting] is called on the playback thread or the main one; it should hand the value to the
 * main thread.
 */
@OptIn(UnstableApi::class)
internal class NetworkWait(
    private val onWaiting: (Boolean) -> Unit,
    private val giveUpMs: Long = GiveUpMs,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLoadErrorHandlingPolicy(), AnalyticsListener {
    /** When each failing load's run of network errors began, by load task (playback thread). */
    private val since = HashMap<Long, Long>()

    /** When playback last stood still (not playing), or [Playing] while it plays (main thread). */
    @Volatile
    private var stillSince: Long = clock()

    @Volatile
    private var waiting = false

    override fun getRetryDelayMsFor(info: LoadErrorInfo): Long =
        retryDelayMs(info.loadEventInfo.loadTaskId, info.exception, info.errorCount) { super.getRetryDelayMsFor(info) }

    /**
     * How long until load [id] tries again after its [errorCount]th error in a row, or
     * [C.TIME_UNSET] to fail; [default] is ExoPlayer's delay, for errors that aren't the network's.
     */
    fun retryDelayMs(id: Long, exception: IOException, errorCount: Int, default: () -> Long): Long {
        if (!exception.isNetworkError()) {
            if (exception.isPermanent()) return C.TIME_UNSET
            // ExoPlayer's own retries for anything else (now that the minimum count is unbounded).
            return if (errorCount > DefaultRetries) C.TIME_UNSET else default()
        }
        val now = clock()
        // errorCount starts again at 1 once a retry has made progress.
        val first = if (errorCount == 1) now.also { since[id] = it } else since.getOrPut(id) { now }
        // While buffered audio plays, keep trying; once it stands still, for giveUpMs more.
        val still = stillSince
        if (still != Playing && now - max(first, still) >= giveUpMs) {
            since.remove(id)
            setWaiting(false)
            return C.TIME_UNSET
        }
        setWaiting(true)
        return min(errorCount * 1_000L, MaxRetryDelayMs)
    }

    /** Fails are decided by [getRetryDelayMsFor] alone, not after a fixed number of retries. */
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun onLoadTaskConcluded(loadTaskId: Long) {
        since.remove(loadTaskId)
    }

    /** Playback started or stopped; [AnalyticsListener.onIsPlayingChanged] calls it. */
    fun playing(isPlaying: Boolean) {
        stillSince = if (isPlaying) Playing else clock()
    }

    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) = playing(isPlaying)

    // Data flowing again, the player ready or failed: no longer waiting.
    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) =
        setWaiting(false)

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_READY || state == Player.STATE_IDLE) setWaiting(false)
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        Log.w(Tag, "playback failed: ${error.errorCodeName} (network: ${error.isNetworkError}) ${error.causes()}")
        setWaiting(false)
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
        error: IOException,
        wasCanceled: Boolean,
    ) {
        if (wasCanceled) return
        Log.w(Tag, "load failed (network: ${error.isNetworkError()}) at ${loadEventInfo.dataSpec.position}: ${error.causes()}")
    }

    private fun setWaiting(value: Boolean) {
        if (waiting == value) return
        waiting = value
        onWaiting(value)
    }

    companion object {
        /** How long playback stands still waiting for a network before it stops: about a minute. */
        const val GiveUpMs = 60_000L
        private const val MaxRetryDelayMs = 3_000L
        /** ExoPlayer's default minimum retry count, for errors that aren't the network's. */
        private const val DefaultRetries = 3
        private const val Playing = -1L
        private const val Tag = "NetworkWait"
    }
}

/** An error's chain of causes, for the log: "Class: message <- Class: message". */
private fun Throwable.causes(): String =
    generateSequence(this) { it.cause }.take(MaxCauses).joinToString(" <- ") { "${it.javaClass.name}: ${it.message}" }

/**
 * A load failed for want of a network (none, lost, changing or too slow): any I/O error, as
 * a dropped connection shows up as many kinds (a socket or TLS error, a timeout, a stream cut
 * short, an unknown host), unless the server answered (an HTTP status, the wrong content type),
 * the file itself is at fault (it can't be read, isn't there, is shorter than asked for) or
 * the error is the device's own (a local file or the cache).
 */
@OptIn(UnstableApi::class)
internal fun Throwable.isNetworkError(): Boolean {
    val chain = generateSequence(this) { it.cause }.take(MaxCauses).toList()
    return chain.any { it is IOException } && chain.none { it.isNotTheNetwork() }
}

@OptIn(UnstableApi::class)
private fun Throwable.isNotTheNetwork(): Boolean = when (this) {
    is ParserException, is FileNotFoundException, is Loader.UnexpectedLoaderException,
    is HttpDataSource.InvalidResponseCodeException, is HttpDataSource.InvalidContentTypeException,
    is HttpDataSource.CleartextNotPermittedException, is FileDataSource.FileDataSourceException,
    is Cache.CacheException, is CacheDataSink.CacheDataSinkException -> true
    is DataSourceException -> reason in NotTheNetwork
    else -> false
}

/** Errors that retrying can't mend: the file can't be read, isn't there or is refused (4xx). */
@OptIn(UnstableApi::class)
private fun Throwable.isPermanent(): Boolean =
    generateSequence(this) { it.cause }.take(MaxCauses).any { e ->
        when (e) {
            is ParserException, is FileNotFoundException, is HttpDataSource.InvalidContentTypeException,
            is HttpDataSource.CleartextNotPermittedException -> true
            // 408 and 429 are worth another try.
            is HttpDataSource.InvalidResponseCodeException -> e.responseCode in 400..499 && e.responseCode != 408 && e.responseCode != 429
            is DataSourceException -> e.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
            else -> false
        }
    }

/** [DataSourceException] reasons that aren't the network's. */
private val NotTheNetwork = setOf(
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
)

private const val MaxCauses = 8

/** A playback error that's the network's (PLAY-14): not a reason to skip a track or a stream source. */
internal val PlaybackException.isNetworkError: Boolean
    get() = (cause as? IOException)?.isNetworkError() == true
