package com.takeoutfm.media

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.min

/**
 * Playback rides out a network change (PLAY-14): leaving Wi-Fi for mobile data, or a short drop.
 *
 * As a [androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy], it keeps retrying a load that
 * fails for want of a network, a second or few apart, while what's buffered plays on; the load
 * goes on from where it stopped once the network is back, the next track's included. Only after
 * [giveUpMs] of failures in a row does the load fail, with a network error (play prepares the
 * player again, from where it was). Other errors keep ExoPlayer's default handling (a track that
 * can't play, PLAY-12).
 *
 * As an [AnalyticsListener] on the player, it tells [onWaiting] when it starts and stops waiting:
 * from a network error until data flows again (or the player is ready, or gives up). The Now
 * Playing screens show "Waiting for the network…" while playback waits on it.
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
            // ExoPlayer's own retries for anything else (now that the minimum count is unbounded).
            return if (errorCount > DefaultRetries) C.TIME_UNSET else default()
        }
        val now = clock()
        // errorCount starts again at 1 once a retry has made progress.
        val start = if (errorCount == 1) now.also { since[id] = it } else since.getOrPut(id) { now }
        if (now - start >= giveUpMs) {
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

    // Data flowing again, the player ready or failed: no longer waiting.
    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) =
        setWaiting(false)

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_READY || state == Player.STATE_IDLE) setWaiting(false)
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) = setWaiting(false)

    private fun setWaiting(value: Boolean) {
        if (waiting == value) return
        waiting = value
        onWaiting(value)
    }

    companion object {
        /** How long a load keeps failing for want of a network before playback stops: about a minute. */
        const val GiveUpMs = 60_000L
        private const val MaxRetryDelayMs = 3_000L
        /** ExoPlayer's default minimum retry count, for errors that aren't the network's. */
        private const val DefaultRetries = 3
    }
}

/** The network's fault (none, lost or too slow), not the server's or the file's. */
@OptIn(UnstableApi::class)
internal fun Throwable.isNetworkError(): Boolean =
    generateSequence(this) { it.cause }.take(8).any { e ->
        when (e) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException,
            is SocketTimeoutException, is SocketException -> true
            is DataSourceException -> e.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                e.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            else -> false
        }
    }

/** A playback error that's the network's (PLAY-14): not a reason to skip a track or a stream source. */
internal val PlaybackException.isNetworkError: Boolean
    get() = errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
        (cause as? IOException)?.isNetworkError() == true
