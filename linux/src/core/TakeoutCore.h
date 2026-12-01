#pragma once

#include <functional>
#include <QObject>
#include <QStringList>
#include <QVariant>

// The shared Kotlin core (libtakeout.so) for the Linux clients: calls answered on the main
// thread, and the core's shared state (session, library index, settings…) as properties.
// Qt Core only: the KDE app's QML `Core` derives from it, and tofm uses it as it is.
class TakeoutCore : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool ready READ ready NOTIFY sessionChanged)
    Q_PROPERTY(bool signedIn READ signedIn NOTIFY sessionChanged)
    Q_PROPERTY(QString endpoint READ endpoint NOTIFY sessionChanged)
    /** Who's signed in to the server (/api/me); empty until it says. */
    Q_PROPERTY(QString user READ user NOTIFY sessionChanged)
    Q_PROPERTY(QVariantMap library READ library NOTIFY libraryChanged)
    Q_PROPERTY(QVariantMap settings READ settings NOTIFY settingsChanged)
    Q_PROPERTY(QStringList favoriteTracks READ favoriteTracks NOTIFY favoriteTracksChanged)
    Q_PROPERTY(QVariantList recentlyPlayed READ recentlyPlayed NOTIFY recentlyPlayedChanged)
    /** The connected ListenBrainz user's name; "" when none is connected. */
    Q_PROPERTY(QString listenBrainzUser READ listenBrainzUser NOTIFY listenBrainzChanged)
    /** Downloads ({entry, state, fraction, path}), and the same keyed by ETag. */
    Q_PROPERTY(QVariantList downloads READ downloads NOTIFY downloadsChanged)
    Q_PROPERTY(QVariantMap downloadsByEtag READ downloadsByEtag NOTIFY downloadsChanged)
    /**
     * Playback Caching's share of the downloads and the device's space: {cachedBytes,
     * downloadedBytes, budgetBytes, lowSpace, watched, limitBytes (0 Auto), choices}; empty
     * before the first count.
     */
    Q_PROPERTY(QVariantMap cacheUsage READ cacheUsage NOTIFY cacheUsageChanged)
    /** The user's playlists A–Z ({id, name, trackCount}), kept current by every edit; null until first loaded. */
    Q_PROPERTY(QVariant playlists READ playlists NOTIFY playlistsChanged)
    /**
     * The subscribed podcasts A–Z, kept current by Subscribe / Unsubscribe; null until first
     * loaded (decision 017: pages follow this rather than loading again).
     */
    Q_PROPERTY(QVariant podcastSubscriptions READ podcastSubscriptions NOTIFY podcastSubscriptionsChanged)
    /** Songs heard on live streams here, newest first ({station, imageUri, title, heardAt}). */
    Q_PROPERTY(QVariantList streamHistory READ streamHistory NOTIFY streamHistoryChanged)
    /** The favorite artists' ids, following ♥ on an artist page. */
    Q_PROPERTY(QStringList favoriteArtists READ favoriteArtists NOTIFY favoriteArtistsChanged)
    /**
     * Each started or played episode's progress by GUID ({type: Started, fraction, minutesLeft}
     * or {type: Complete}), following playback and Mark as Played; missing = not started.
     */
    Q_PROPERTY(QVariantMap episodeProgress READ episodeProgress NOTIFY episodeProgressChanged)

public:
    explicit TakeoutCore(QObject *parent = nullptr);
    ~TakeoutCore() override;

    /**
     * Creates the core (once a process) in [dataDir], its secrets kept in the Secret Service
     * item for [secretsApp] ("takeoutfm", "tofm"); false if it couldn't be.
     */
    bool start(const QString &dataDir, const QString &userAgent, const QString &secretsApp);

    using Callback = std::function<void(const QVariant &result, const QVariant &error)>;
    /**
     * Runs shared call [name] with [args]; [callback] gets (result, error) on the main thread:
     * error null on success, else {kind, message, status}. Failures are also announced by
     * [failed], so a UI can show them once.
     */
    void call(const QString &name, const QVariantMap &args = {}, Callback callback = {});

    bool ready() const { return m_ready; }
    bool signedIn() const { return m_signedIn; }
    QString endpoint() const { return m_endpoint; }
    QString user() const { return m_user; }
    QVariantMap library() const { return m_library; }
    QVariantMap settings() const { return m_settings; }
    QStringList favoriteTracks() const { return m_favoriteTracks; }
    QVariantList recentlyPlayed() const { return m_recentlyPlayed; }
    QString listenBrainzUser() const { return m_listenBrainzUser; }
    QVariantList downloads() const { return m_downloads; }
    QVariantMap downloadsByEtag() const { return m_downloadsByEtag; }
    QVariantMap cacheUsage() const { return m_cacheUsage; }
    QVariant playlists() const { return m_playlists; }
    QVariant podcastSubscriptions() const { return m_podcastSubscriptions; }
    QVariantMap episodeProgress() const { return m_episodeProgress; }
    QVariantList streamHistory() const { return m_streamHistory; }
    QStringList favoriteArtists() const { return m_favoriteArtists; }
    /** The downloaded file for [etag], or "" when it isn't wholly here. */
    Q_INVOKABLE QString localFile(const QString &etag) const;

Q_SIGNALS:
    void sessionChanged();
    void libraryChanged();
    void settingsChanged();
    void favoriteTracksChanged();
    void recentlyPlayedChanged();
    void listenBrainzChanged();
    void downloadsChanged();
    void cacheUsageChanged();
    void playlistsChanged();
    void podcastSubscriptionsChanged();
    void episodeProgressChanged();
    void streamHistoryChanged();
    void favoriteArtistsChanged();
    void failed(const QString &name, const QVariantMap &error);
    /**
     * The computer woke from sleep (logind's PrepareForSleep(false)): whatever follows the clock
     * catches up now, rather than polling to notice the time jumped.
     */
    void woke();
    /** The computer is about to sleep (PrepareForSleep(true)): a moment to save what's playing. */
    void goingToSleep();

private Q_SLOTS:
    void prepareForSleep(bool sleeping);

private:
    // tofm's screen test feeds it what the shared core would watch.
    friend class TofmTest;
    void watch(const char *name);
    void updated(const QByteArray &name, const QVariant &value);

    QList<void *> m_watches;
    bool m_ready = false;
    bool m_signedIn = false;
    QString m_endpoint;
    QString m_user;
    QVariantMap m_library;
    QVariantMap m_settings;
    QStringList m_favoriteTracks;
    QVariantList m_recentlyPlayed;
    QString m_listenBrainzUser;
    QVariantList m_downloads;
    QVariantMap m_downloadsByEtag;
    QVariantMap m_cacheUsage;
    QVariant m_playlists;
    QVariant m_podcastSubscriptions;
    QVariantMap m_episodeProgress;
    QVariantList m_streamHistory;
    QStringList m_favoriteArtists;
};
