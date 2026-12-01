package com.takeoutfm.shared.progress

import com.takeoutfm.shared.model.ApiOffset
import kotlin.time.Duration.Companion.minutes

/**
 * Live TV's watch progress (LIVE-11): a movie or episode watched long enough on a channel keeps
 * its place, so it can be finished later from Continue Watching. Flicking past it saves nothing.
 */
object LiveProgressRules {
    /** How much of a program must be watched (played, not just tuned past) before it's saved. */
    val MinWatchedMs = 10.minutes.inWholeMilliseconds

    /**
     * The place to save for a program left at [positionMs] of its [durationMs] after watching
     * [watchedMs] of it, or null to leave [saved] (its place so far) as it is: not watched long
     * enough, played to its end (joined part way, so not marked watched either), or a place
     * already further on. A title finished before is saved again: watched again for long
     * enough, it's being watched again.
     */
    fun placeToSave(watchedMs: Long, positionMs: Long, durationMs: Long, saved: ApiOffset?): Long? {
        if (watchedMs < MinWatchedMs || positionMs <= 0) return null
        val duration = (durationMs / 1000).toInt()
        if (duration > 0 && !ProgressRules.shouldResume((positionMs / 1000).toInt(), duration)) return null
        if (saved != null && !ProgressRules.isFinished(saved) && saved.offset * 1000L >= positionMs) return null
        return positionMs
    }
}

/**
 * Follows the program a live player is showing and saves its place by [LiveProgressRules]: on
 * pause, on going to the background or sleeping ([save]), and on leaving it for the next slot,
 * another channel or closing the player ([leave]). Positions are the player's, in the program's
 * media, so a viewer behind live saves where they really are.
 */
class LiveWatch(private val progress: TakeoutProgress) {
    private var etag = ""
    private var startMs = 0L

    /** A program's media started playing from [positionMs]. */
    fun begin(etag: String, positionMs: Long) {
        this.etag = etag
        startMs = positionMs
    }

    /** Saves the place of the program playing, if it's been watched long enough. */
    fun save(positionMs: Long, durationMs: Long) {
        if (etag.isEmpty()) return
        // A live program isn't sought, so how far it's moved is how much was watched.
        val place = LiveProgressRules.placeToSave(
            positionMs - startMs, positionMs, durationMs, progress.offsets.value[etag],
        ) ?: return
        progress.report(etag, place, durationMs)
    }

    /** Saves, then forgets the program: it's no longer playing. */
    fun leave(positionMs: Long, durationMs: Long) {
        save(positionMs, durationMs)
        etag = ""
    }
}
