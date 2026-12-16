package com.takeoutfm.shared.linux

import com.takeoutfm.shared.bridge.bridgeJson
import com.takeoutfm.shared.bridge.CoreCalls
import com.takeoutfm.shared.music.MusicQueue
import com.takeoutfm.shared.music.QueueItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonElement

/**
 * What the Linux app can ask of the shared core (through `takeout_call`): the bridge's calls,
 * plus downloads, the cache, and the shared choices among mpv's tracks.
 */
class LinuxCalls(private val core: LinuxCore) : CoreCalls(core) {
    override fun watchable(name: String): Flow<JsonElement>? = when (name) {
        "downloads" -> core.downloads.downloads.map { it.values.toList() }.encoded()
        "cacheUsage" -> core.cachePurge.usage.encoded()
        else -> super.watchable(name)
    }

    override fun playing(etag: String?) {
        core.playingEtag = etag
        etag?.let(core.downloads::touch)
    }

    init {
        /** mpv's audio tracks: the shared labels and the best one to play. */
        call("audioTracks") { a ->
            audioTracks(a.get<List<MpvAudioTrack>>("tracks"), a.get<String?>("preferredLanguage", null))
        }
        /** The subtitle track for a new title in the language picked last; null for none in it. */
        call("subtitleTrack") { a ->
            subtitleTrack(a.get<List<MpvSubtitleTrack>>("tracks"), a.get("language"))
        }
        // ---- Downloads ----
        /** A queue's items (all, or [only] some), grouped with the queue. */
        action("downloadQueue") { a ->
            core.downloads.download(a.get<MusicQueue>("queue"), a.get<List<QueueItem>?>("only", null))
        }
        /**
         * A movie or episode, by id. With [check] (and not [anyway]), a file of known size first
         * gets room (cached tracks go); if even that isn't enough it isn't started, and the answer
         * says so, for the app to ask.
         */
        call("downloadVideo") { a ->
            val details = core.video.details(a.get("id"))
            if (a.get("check", false) && !a.get("anyway", false) && details.size > 0) {
                val room = core.cachePurge.makeRoom(details.size)
                if (!room.enough) return@call VideoDownload(false, details.size, room.freeableBytes, room.fits)
            }
            core.downloads.download(details)
            VideoDownload(true)
        }
        /**
         * Playback Caching: an item played to its end is downloaded (if it's on), marked cached,
         * grouped with the queue it played in (Recently Played's [historyId], else [queueTitle]).
         */
        action("keepPlayed") { a ->
            if (!core.settings.playbackCaching.value) return@action
            val item = a.get<QueueItem>("item")
            if (item.etag.isEmpty() || core.downloads.downloads.value.containsKey(item.etag)) return@action
            val played = a.get<String?>("historyId", null)?.let(core.history::find)
            val title = played?.title ?: a.get("queueTitle", "")
            val group = played?.location?.ifEmpty { null } ?: "title:$title"
            core.downloads.download(listOf(item), group, title, cached = true)
        }
        action("clearCached") { core.cachePurge.clearCached() }
        action("refreshCache") { core.cachePurge.refresh() }
        action("retryDownload") { a -> core.downloads.retry(a.get("etag")) }
        action("removeDownloads") { a -> core.downloads.remove(a.get<List<String>>("etags")) }
        action("removeAllDownloads") { core.downloads.removeAll() }

    }
}
