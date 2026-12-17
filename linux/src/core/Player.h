#pragma once

#include <QElapsedTimer>
#include <optional>
#include <QObject>
#include <QTimer>
#include <QVariant>

struct mpv_handle;
class TakeoutCore;

// Music playback on libmpv: the queue as mpv's playlist (gapless, the next item prefetched),
// the media token sent only to the signed-in server, published for QML and MPRIS. As the Mac's
// AudioPlayer, it tells the shared ListenSession what plays (which reports listens), follows
// live streams' ICY titles, keeps Recently Played's place and saves podcast episodes' positions.
class Player : public QObject
{
    Q_OBJECT
    Q_PROPERTY(QVariantList items READ items NOTIFY itemsChanged)
    Q_PROPERTY(QString queueTitle READ queueTitle NOTIFY itemsChanged)
    Q_PROPERTY(bool hasQueue READ hasQueue NOTIFY itemsChanged)
    Q_PROPERTY(int index READ index NOTIFY currentChanged)
    Q_PROPERTY(QVariantMap current READ current NOTIFY currentChanged)
    Q_PROPERTY(bool playing READ playing NOTIFY playingChanged)
    Q_PROPERTY(double position READ position NOTIFY positionChanged)
    Q_PROPERTY(double duration READ duration NOTIFY durationChanged)
    Q_PROPERTY(bool live READ live NOTIFY durationChanged)
    Q_PROPERTY(QString streamTitle READ streamTitle NOTIFY currentChanged)
    Q_PROPERTY(QString displayTitle READ displayTitle NOTIFY currentChanged)
    Q_PROPERTY(QString displaySubtitle READ displaySubtitle NOTIFY currentChanged)
    /** A live station's track: play / pause only; the queue is the station's schedule. */
    Q_PROPERTY(bool liveRadio READ liveRadio NOTIFY currentChanged)
    /** A live station playing behind live, after a pause ("Behind live · Jump to live"). */
    Q_PROPERTY(bool behindLive READ behindLive NOTIFY behindLiveChanged)
    Q_PROPERTY(RepeatMode repeatMode READ repeatMode WRITE setRepeatMode NOTIFY repeatModeChanged)

public:
    enum RepeatMode { RepeatOff, RepeatAll, RepeatOne };
    Q_ENUM(RepeatMode)

    /**
     * Plays through [core]; mpv tells the sound server it's [clientName] ("TakeoutFM", "tofm")
     * and sends [userAgent] with its requests.
     */
    Player(TakeoutCore *core, const QString &clientName, const QString &userAgent, QObject *parent = nullptr);
    ~Player() override;

    /** Plays [queue] (a MusicQueue) from its start track, or from [start] when it's ≥ 0. */
    Q_INVOKABLE void play(const QVariantMap &queue, bool shuffled = false, int start = -1);
    /** Adds [items] after the current item, or at the end ([last]); plays them if nothing is queued. */
    Q_INVOKABLE void enqueue(const QVariantList &items, bool last);
    Q_INVOKABLE void togglePlay();
    Q_INVOKABLE void resume();
    Q_INVOKABLE void pause();
    Q_INVOKABLE void next();
    Q_INVOKABLE void previous();
    Q_INVOKABLE void skipTo(int index);
    Q_INVOKABLE void seek(double seconds);
    Q_INVOKABLE void cycleRepeat();
    Q_INVOKABLE void stop();
    /** Tunes in to the playing live station again, at what's on now. */
    Q_INVOKABLE void jumpToLive();

    QVariantList items() const { return m_items; }
    QString queueTitle() const { return m_queueTitle; }
    bool hasQueue() const { return !m_items.isEmpty(); }
    int index() const { return m_index; }
    QVariantMap current() const;
    bool playing() const { return m_playing; }
    double position() const { return m_position; }
    double duration() const { return m_duration; }
    bool live() const { return m_live; }
    QString streamTitle() const { return m_streamTitle; }
    QString displayTitle() const;
    QString displaySubtitle() const;
    bool liveRadio() const;
    bool behindLive() const { return m_behindLive; }
    RepeatMode repeatMode() const { return m_repeat; }
    void setRepeatMode(RepeatMode mode);

    /** An ICY title as {artist, title}, when it has the form "Artist - Title". */
    static std::optional<std::pair<QString, QString>> splitStreamTitle(const QString &icy);

Q_SIGNALS:
    void itemsChanged();
    void currentChanged();
    void playingChanged();
    void positionChanged();
    void durationChanged();
    void repeatModeChanged();
    void behindLiveChanged();
    /** A jump (not playback moving on), for MPRIS's Seeked. */
    void seeked();
    /**
     * Item [title] couldn't play (PLAY-12); playback stops there, and resume tries it again. [reason]: "load" (it
     * couldn't be fetched), "format", "empty", "audio" (no sound output) or "other", with mpv's
     * own words in [detail].
     */
    void couldNotPlay(const QString &title, const QString &reason, const QString &detail);

private:
    void onEvents();
    void load(int start, double seconds);
    void loadFile(const QVariantMap &item, const char *flag, int at, double seconds);
    void indexChanged(int index);
    void updatePlaying();
    bool isStream() const;
    void streamTitleChanged(const QString &title);
    void ended(qint64 entryId);
    /** Where mpv's playlist entry [entryId] is in the queue, or -1. */
    int entryIndex(qint64 entryId) const;
    /** Plays stream [index] from its next source, if it has one left (RADIO-2). */
    bool tryNextSource(int index);
    void tick();
    void saveProgress();
    void saveEpisode();
    qint64 durationMs() const { return qint64(m_duration * 1000); }
    void report(const char *name, const QVariantMap &args);
    /** Off or All, as kept in the settings' repeatAll; a new player and a new queue start with it. */
    RepeatMode savedRepeat() const;
    void restoreRepeat();
    /** A live track started at [seconds] in: keep to the schedule and fetch what comes next. */
    void liveStarted(double seconds);
    void livePaused(bool paused);
    void fetchMoreLive();
    void setBehindLive(bool behind);

    TakeoutCore *m_core;
    mpv_handle *m_mpv = nullptr;
    QTimer m_ticker;

    QVariantList m_items;
    QString m_queueTitle;
    int m_index = -1;
    /** Bumped by each play(), so a load waiting on the media token can tell it's stale. */
    int m_generation = 0;
    /** "Authorization: Bearer …" for the signed-in server's streams. */
    QString m_authorization;
    QString m_historyId;

    /**
     * The item that couldn't play (PLAY-12), or -1: playback stopped there, so mpv moving on to
     * the next is ignored; resume loads it again from [m_failedAt].
     */
    int m_failed = -1;
    double m_failedAt = 0;

    bool m_paused = false;
    bool m_idle = true;
    bool m_playing = false;
    bool m_loaded = false;
    double m_position = 0;
    double m_duration = 0;
    bool m_live = false;
    QString m_streamTitle;
    RepeatMode m_repeat = RepeatOff;
    /** The saved mode has been applied (settings arrive from the core after start). */
    bool m_repeatRestored = false;

    bool m_behindLive = false;
    /** When a live track was paused (ms since epoch), or 0. */
    qint64 m_livePausedAt = 0;
    bool m_liveFetching = false;

    QElapsedTimer m_savedAt;
    QElapsedTimer m_episodeSavedAt;
};
