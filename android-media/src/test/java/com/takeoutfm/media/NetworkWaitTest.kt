package com.takeoutfm.media

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.io.IOException
import java.net.UnknownHostException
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

    /** Retries a failing load until [getRetryDelayMsFor] gives up, the clock moving by each delay. */
    private fun retriesUntilGivenUp(e: IOException): List<Long> {
        val delays = mutableListOf<Long>()
        var count = 1
        while (true) {
            val delay = delay(e, count++)
            if (delay == C.TIME_UNSET) return delays
            delays += delay
            now += delay
        }
    }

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
    fun progressStartsTheMinuteAgain() {
        delay(UnknownHostException(), 1)
        now += 50_000L
        assertEquals(2_000L, delay(UnknownHostException(), 2))
        // A retry read on, then failed again: a new run of errors, counted from 1.
        now += 30_000L
        assertEquals(1_000L, delay(UnknownHostException(), 1))
    }

    @Test
    fun otherErrorsFailAfterExoPlayersRetries() {
        val delays = retriesUntilGivenUp(IOException("not the network"))
        assertEquals(3, delays.size)
        assertTrue(waiting.isEmpty())
    }

    @Test
    fun networkErrorsAreFoundInCauses() {
        assertTrue(IOException("wrapped", UnknownHostException()).isNetworkError())
        assertFalse(IOException("disk full").isNetworkError())
    }
}
