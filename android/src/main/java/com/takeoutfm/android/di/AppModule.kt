package com.takeoutfm.android.di

import com.takeoutfm.media.offline.CachePurge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import android.content.Context
import android.os.Build
import com.takeoutfm.media.MusicPlayer
import com.takeoutfm.media.TakeoutPlayerFactory
import com.takeoutfm.media.auto.TakeoutBrowseTree
import com.takeoutfm.media.offline.TakeoutMediaCache
import com.takeoutfm.android.R
import com.takeoutfm.android.BuildConfig
import com.takeoutfm.android.playback.MusicService
import com.takeoutfm.shared.api.DbResponseCache
import com.takeoutfm.shared.api.ResponseCache
import com.takeoutfm.shared.api.TakeoutApi
import com.takeoutfm.shared.api.TakeoutSession
import com.takeoutfm.shared.api.TakeoutUrls
import com.takeoutfm.shared.db.AndroidDatabase
import com.takeoutfm.shared.db.TakeoutDb
import com.takeoutfm.shared.library.TakeoutLibrary
import com.takeoutfm.shared.listen.ListenBrainzAccount
import com.takeoutfm.shared.listen.ListenReporter
import com.takeoutfm.shared.music.MusicHistory
import com.takeoutfm.shared.music.StreamHistory
import com.takeoutfm.shared.guide.TakeoutGuideRepository
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.podcast.TakeoutPodcastRepository
import com.takeoutfm.shared.progress.TakeoutProgress
import com.takeoutfm.shared.settings.PlaySettings
import com.takeoutfm.shared.store.AndroidStores
import com.takeoutfm.shared.video.TakeoutVideoRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The shared Takeout core and Android playback, as app singletons. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun session(@ApplicationContext context: Context): TakeoutSession =
        TakeoutSession(AndroidStores.encrypted(context, "takeout_session"))

    @Provides
    @Singleton
    fun api(session: TakeoutSession): TakeoutApi = TakeoutApi(
        session,
        "TakeoutFM-Android/${BuildConfig.VERSION_NAME} (takeoutfm.com; Android ${Build.VERSION.RELEASE})",
    )

    @Provides
    @Singleton
    fun urls(session: TakeoutSession): TakeoutUrls = TakeoutUrls(session)

    @Provides
    @Singleton
    fun library(
        @ApplicationContext context: Context,
        api: TakeoutApi,
        session: TakeoutSession,
    ): TakeoutLibrary = TakeoutLibrary(api, session, AndroidStores.plain(context, "takeout_library"))

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): TakeoutDb = AndroidDatabase.open(context)

    /** Kept for browsing offline once the database is available. */
    @Provides
    @Singleton
    fun responseCache(db: TakeoutDb, session: TakeoutSession, api: TakeoutApi): ResponseCache =
        DbResponseCache(db, session).also { api.responseCache = it }

    @Provides
    @Singleton
    fun settings(@ApplicationContext context: Context): PlaySettings =
        PlaySettings(AndroidStores.plain(context, "play_settings"))

    @Provides
    @Singleton
    fun progress(api: TakeoutApi, session: TakeoutSession, db: TakeoutDb): TakeoutProgress =
        TakeoutProgress(api, session, db)

    @Provides
    @Singleton
    fun history(session: TakeoutSession, db: TakeoutDb): MusicHistory = MusicHistory(session, db)

    @Provides
    @Singleton
    fun streamHistory(db: TakeoutDb): StreamHistory = StreamHistory(db)

    @Provides
    @Singleton
    fun listenBrainz(@ApplicationContext context: Context): ListenBrainzAccount =
        ListenBrainzAccount(AndroidStores.encrypted(context, "listenbrainz"))

    @Provides
    @Singleton
    fun listenReporter(
        api: TakeoutApi,
        listenBrainz: ListenBrainzAccount,
        db: TakeoutDb,
        settings: PlaySettings,
    ): ListenReporter = ListenReporter(
        api, listenBrainz, db,
        reportPlays = { settings.reportPlays.value },
        submitListens = { settings.submitListens.value },
    )

    @Provides
    @Singleton
    fun music(api: TakeoutApi, library: TakeoutLibrary, urls: TakeoutUrls): TakeoutMusicRepository =
        TakeoutMusicRepository(api, library, urls)

    @Provides
    @Singleton
    fun guide(api: TakeoutApi, urls: TakeoutUrls): TakeoutGuideRepository = TakeoutGuideRepository(api, urls)

    @Provides
    @Singleton
    fun podcasts(api: TakeoutApi, urls: TakeoutUrls, progress: TakeoutProgress): TakeoutPodcastRepository =
        TakeoutPodcastRepository(api, urls, progress)

    @Provides
    @Singleton
    fun video(
        api: TakeoutApi,
        session: TakeoutSession,
        library: TakeoutLibrary,
        urls: TakeoutUrls,
        progress: TakeoutProgress,
    ): TakeoutVideoRepository = TakeoutVideoRepository(api, session, library, urls, progress)

    @Provides
    @Singleton
    fun playerFactory(
        @ApplicationContext context: Context,
        session: TakeoutSession,
    ): TakeoutPlayerFactory = TakeoutPlayerFactory(context, session, BuildConfig.DEBUG)

    @Provides
    @Singleton
    fun mediaCache(
        @ApplicationContext context: Context,
        playerFactory: TakeoutPlayerFactory,
        settings: PlaySettings,
    ): TakeoutMediaCache = TakeoutMediaCache(context, playerFactory.upstream) { settings.playbackCaching.value }

    /** Keeps Playback Caching within its size; started by MainActivity. */
    @Provides
    @Singleton
    fun cachePurge(media: TakeoutMediaCache, settings: PlaySettings, progress: TakeoutProgress, player: MusicPlayer): CachePurge =
        CachePurge(media, settings.cacheLimit, progress, { player.state.value.loadedEtags }, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    /** What Android Auto browses. */
    @Provides
    @Singleton
    fun browseTree(
        @ApplicationContext context: Context,
        music: TakeoutMusicRepository,
        podcasts: TakeoutPodcastRepository,
        history: MusicHistory,
    ): TakeoutBrowseTree = TakeoutBrowseTree(
        music, podcasts, history,
        TakeoutBrowseTree.Titles(
            // Short: the car's tabs have little room.
            recent = context.getString(R.string.auto_recent),
            newReleases = context.getString(R.string.music_recent),
            recentlyAdded = context.getString(R.string.auto_added),
            radio = context.getString(R.string.nav_radio),
            playlists = context.getString(R.string.playlists),
            podcasts = context.getString(R.string.nav_podcasts),
            artists = context.getString(R.string.nav_artists),
            artistsRecent = context.getString(R.string.auto_recent),
            artistsFavorite = context.getString(R.string.favorite),
            artistsAll = context.getString(R.string.auto_all),
            popular = context.getString(R.string.popular),
            shuffle = context.getString(R.string.shuffle),
            radioMix = context.getString(R.string.radio),
            playAll = context.getString(R.string.auto_play_all),
            disc = { num, name ->
                if (name.isEmpty()) context.getString(R.string.disc, num) else context.getString(R.string.disc_titled, num, name)
            },
        ),
    )

    @Provides
    @Singleton
    fun musicPlayer(
        @ApplicationContext context: Context,
        session: TakeoutSession,
        history: MusicHistory,
    ): MusicPlayer = MusicPlayer(context, session, history, MusicService::class.java)
}
