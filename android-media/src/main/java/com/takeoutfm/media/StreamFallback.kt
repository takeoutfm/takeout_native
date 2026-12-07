package com.takeoutfm.media

import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

/**
 * A stream that fails (its server down, a 502, a format the phone can't play) tries its other
 * locations in turn (RADIO-2): the server lists a station in several formats or places, and only
 * the first is played. Once there are none left, the error stands.
 */
internal class StreamFallback(private val player: Player) : Player.Listener {
    override fun onPlayerError(error: PlaybackException) {
        // The network gone for a while (PLAY-14): every source would fail the same way.
        if (error.isNetworkError) return
        val item = player.currentMediaItem ?: return
        val next = item.withNextSource() ?: return
        Log.i(Tag, "${error.errorCodeName}: trying the stream's next source")
        player.replaceMediaItem(player.currentMediaItemIndex, next)
        // A failed player is idle: prepare it again, and it plays if it was playing.
        player.prepare()
    }

    private companion object {
        const val Tag = "StreamFallback"
    }
}

/** This item playing its first fallback, with the rest kept; null when it has none. */
internal fun MediaItem.withNextSource(): MediaItem? {
    val extras = mediaMetadata.extras ?: return null
    val fallbacks = extras.getStringArrayList(FallbackKey)?.takeIf { it.isNotEmpty() } ?: return null
    val next = fallbacks.first()
    val rest = Bundle(extras).apply { putStringArrayList(FallbackKey, ArrayList(fallbacks.drop(1))) }
    return buildUpon()
        .setUri(next)
        .setRequestMetadata(requestMetadata.buildUpon().setMediaUri(Uri.parse(next)).build())
        .setMediaMetadata(mediaMetadata.buildUpon().setExtras(rest).build())
        .build()
}

/** A stream's other locations in [androidx.media3.common.MediaMetadata.extras] (QueueItem.fallbackUris). */
internal const val FallbackKey = "takeout.fallbacks"
