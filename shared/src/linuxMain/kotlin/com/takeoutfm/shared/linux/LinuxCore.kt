package com.takeoutfm.shared.linux

import com.takeoutfm.shared.api.httpEngine
import com.takeoutfm.shared.bridge.BridgeCore
import com.takeoutfm.shared.db.LinuxDatabase
import com.takeoutfm.shared.store.FileStore
import com.takeoutfm.shared.store.SecretStore
import io.ktor.client.engine.HttpClientEngine

/**
 * The shared core for the Linux app, created once by `takeout_init`: the bridge's core plus
 * downloads and the cache. [secrets] keeps the session and ListenBrainz tokens (the app's Secret
 * Service store); everything else saved goes to JSON files and the database in [dataDirectory]
 * (`$XDG_DATA_HOME/takeoutfm`, which must exist).
 */
class LinuxCore internal constructor(
    secrets: SecretStore,
    userAgent: String,
    dataDirectory: String,
    engine: HttpClientEngine,
) : BridgeCore(
    secrets = secrets::named,
    stores = { name -> FileStore(dataDirectory, name) },
    db = LinuxDatabase.open(dataDirectory),
    userAgent = userAgent,
    engine = engine,
) {
    constructor(secrets: SecretStore, userAgent: String, dataDirectory: String) :
        this(secrets, userAgent, dataDirectory, httpEngine().create())

    val downloads = MediaDownloads(dataDirectory, session, userAgent, engine)

    /** What the player has on now (its ETag), from its reports: the purge leaves it. */
    var playingEtag: String? = null

    /** Keeps Playback Caching's downloads within Settings → Cache size. */
    val cachePurge = LinuxCachePurge(downloads, settings.cacheLimit, progress) { playingEtag }

    init {
        cachePurge.start()
    }
}
