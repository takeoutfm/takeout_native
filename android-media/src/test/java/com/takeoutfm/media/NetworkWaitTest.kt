package com.takeoutfm.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class NetworkWaitTest {
    private var now = 0L
    private val waiting = mutableListOf<Boolean>()
    private val policy = NetworkWait(onWaiting = { waiting += it }, giveUpMs = 60_000L, clock = { now })

    /** ExoPlayer's default delay for other errors, as DefaultLoadErrorHandlingPolicy has it. */
    private fun delay(e: IOException, count: Int, task: Long = 1L) =
        policy.retryDelayMs(task, e, count) { minOf((count - 1) * 1_000L, 5_000L) }

    /**
     * Retries a failing load until [getRetryDelayMsFor] gives up, the clock moving by each delay;
     * [atMs] (from now) is called once the clock passes it.
     */
    private fun retriesUntilGivenUp(e: IOException, atMs: Long = Long.MAX_VALUE, at: () -> Unit = {}): List<Long> {
        val start = now
        var called = false
        val delays = mutableListOf<Long>()
        var count = 1
        while (true) {
            if (!called && now - start >= atMs) at().also { called = true }
            val delay = delay(e, count++)
            if (delay == C.TIME_UNSET) return delays
            delays += delay
            now += delay
            check(delays.size < 10_000)
        }
    }

    /**
     * A DataSpec for the exceptions to hold: its constructor needs an android.net.Uri, which JVM
     * tests don't have, so it's made without one (the exceptions only keep it).
     */
    private val spec: DataSpec = run {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, DataSpec::class.java) as DataSpec
    }

    private fun http(code: Int) = InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0))

    /** How Media3 wraps an I/O error while opening a connection, after the request was sent. */
    private fun opening(cause: IOException) =
        HttpDataSourceException(cause, spec, PlaybackException.ERROR_CODE_IO_UNSPECIFIED, HttpDataSourceException.TYPE_OPEN)

    @Test
    fun aNetworkErrorIsRetriedForAboutAMinute() {
        val delays = retriesUntilGivenUp(UnknownHostException("takeout.example"))
        assertEquals(listOf(1_000L, 2_000L, 3_000L, 3_000L), delays.take(4))
        assertTrue(delays.sum() in 60_000L..63_000L)
        // Waiting from the first error until it gave up.
        assertEquals(listOf(true, false), waiting)
        assertEquals(Int.MAX_VALUE, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }

    @Test
    fun whileBufferedAudioPlaysItKeepsTrying() {
        policy.playing(true)
        // Five minutes of buffered audio (a long podcast), then playback stands still.
        val delays = retriesUntilGivenUp(SocketException("Software caused connection abort"), atMs = 300_000L) {
            policy.playing(false)
        }
        // Gave up a minute after playback stopped, not a minute after the first error.
        assertTrue(delays.sum() in 360_000L..363_000L)
    }

    @Test
    fun theMinuteCountsFromTheFirstErrorIfPlaybackStoppedBefore() {
        // Paused (or not yet started) long before the network went.
        now = 600_000L
        val delays = retriesUntilGivenUp(UnknownHostException())
        assertTrue(delays.sum() in 60_000L..63_000L)
    }

    @Test
    fun progressStartsTheMinuteAgain() {
        delay(UnknownHostException(), 1)
        now += 50_000L
        assertEquals(2_000L, delay(UnknownHostException(), 2))
        // A retry read on, then failed again: a new run of errors, counted from 1.
        now += 30_000L
        assertEquals(1_000L, delay(UnknownHostException(), 1))
    }

    @Test
    fun serverErrorsFailAfterExoPlayersRetries() {
        assertEquals(3, retriesUntilGivenUp(http(502)).size)
        assertEquals(3, retriesUntilGivenUp(http(429)).size)
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun whatRetryingCantMendFailsAtOnce() {
        assertEquals(C.TIME_UNSET, delay(http(404), 1))
        assertEquals(C.TIME_UNSET, delay(ParserException.createForMalformedContainer("not audio", null), 1))
        assertEquals(C.TIME_UNSET, delay(DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE), 1))
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun aDroppedConnectionIsTheNetworksHoweverItShows() {
        // Media3 gives these codes that say nothing of the network (seen with Media3 1.6).
        assertTrue(opening(SSLException("Read error: I/O error during system call, Software caused connection abort")).isNetworkError())
        assertTrue(opening(ProtocolException("unexpected end of stream")).isNetworkError())
        assertTrue(
            HttpDataSourceException(
                InterruptedIOException("timeout"), spec,
                PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK, HttpDataSourceException.TYPE_READ,
            ).isNetworkError(),
        )
        assertTrue(EOFException().isNetworkError())
        assertTrue(IOException("wrapped", UnknownHostException()).isNetworkError())
    }

    @Test
    fun theServersAnswerOrTheFileIsntTheNetworks() {
        assertFalse(http(502).isNetworkError())
        assertFalse(http(404).isNetworkError())
        assertFalse(ParserException.createForMalformedContainer("not audio", null).isNetworkError())
        assertFalse(DataSourceException(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND).isNetworkError())
        assertFalse(IllegalStateException("not I/O").isNetworkError())
    }
}
