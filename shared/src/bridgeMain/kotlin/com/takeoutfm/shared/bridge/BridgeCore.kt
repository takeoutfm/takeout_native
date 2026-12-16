package com.takeoutfm.shared.bridge

import com.takeoutfm.shared.api.DbResponseCache
import com.takeoutfm.shared.api.TakeoutApi
import com.takeoutfm.shared.api.TakeoutSession
import com.takeoutfm.shared.api.TakeoutUrls
import com.takeoutfm.shared.db.TakeoutDb
import com.takeoutfm.shared.guide.GuideLoader
import com.takeoutfm.shared.guide.LiveGuide
import com.takeoutfm.shared.guide.TakeoutGuideRepository
import com.takeoutfm.shared.library.TakeoutLibrary
import com.takeoutfm.shared.listen.ListenBrainzAccount
import com.takeoutfm.shared.listen.ListenReporter
import com.takeoutfm.shared.music.MusicHistory
import com.takeoutfm.shared.music.StreamHistory
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.podcast.TakeoutPodcastRepository
import com.takeoutfm.shared.progress.LiveWatch
import com.takeoutfm.shared.progress.TakeoutProgress
import com.takeoutfm.shared.settings.PlaySettings
import com.takeoutfm.shared.store.KeyValueStore
import com.takeoutfm.shared.video.TakeoutVideoRepository
import io.ktor.client.engine.HttpClientEngine

/**
 * The shared core for the apps on the bridge ([CoreCalls]), as the Mac's TakeoutCore: one of
 * each. [secrets] gives the stores for the session and ListenBrainz tokens (Linux: the Secret
 * Service), [stores] the plain ones (the library index, settings); [db] is the on-device
 * database. Linux's `LinuxCore` adds downloads and the cache.
 */
open class BridgeCore(
    secrets: (String) -> KeyValueStore,
    stores: (String) -> KeyValueStore,
    val db: TakeoutDb,
    userAgent: String,
    engine: HttpClientEngine,
    /** Track Activity's default: off on the Samsung TV, as on the Android TV (LISTEN-4). */
    reportPlaysByDefault: Boolean = true,
) {
    val session = TakeoutSession(secrets("takeout_session"))
    val api = TakeoutApi(session, userAgent, engine)
    val urls = TakeoutUrls(session)
    val library = TakeoutLibrary(api, session, stores("takeout_library"))
    val settings = PlaySettings(stores("play_settings"), reportPlaysByDefault)
    val progress = TakeoutProgress(api, session, db)

    /** The live player's program, for saving its place (LIVE-11). */
    val liveWatch = LiveWatch(progress)
    val history = MusicHistory(session, db)
    val streamHistory = StreamHistory(db)
    val listenBrainz = ListenBrainzAccount(secrets("listenbrainz"))
    val listenReporter = ListenReporter(
        api, listenBrainz, db,
        reportPlays = { settings.reportPlays.value },
        submitListens = { settings.submitListens.value },
    )
    val music = TakeoutMusicRepository(api, library, urls)
    val podcasts = TakeoutPodcastRepository(api, urls, progress)
    val video = TakeoutVideoRepository(api, session, library, urls, progress)
    val guide = TakeoutGuideRepository(api, urls)

    /** The guide from now on, for the live player: reloaded when it gets old or runs short. */
    val liveGuide = LiveGuide(guide)

    /** The guide page's guide: days ahead, fetched in windows as it scrolls. */
    val guideLoader = GuideLoader(guide)

    init {
        // Every GET is kept for browsing offline, as on Android.
        api.responseCache = DbResponseCache(db, session)
    }
}
