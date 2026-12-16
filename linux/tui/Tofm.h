#pragma once

#include <QDateTime>
#include <QSettings>
#include <QString>
#include <QTimer>
#include <QVariant>
#include <ftxui/component/component.hpp>
#include <ftxui/component/loop.hpp>
#include <ftxui/component/screen_interactive.hpp>
#include <functional>
#include <memory>
#include <optional>
#include <vector>

class Cover;
class Player;
class QLocalSocket;
class QProcess;
class TakeoutCore;

// tofm's screens (FTXUI) over the shared core, on Qt's event loop: a timer runs FTXUI's
// RunOnce(), so terminal input, mpv events, D-Bus and the core's callbacks all arrive on one
// thread. State changes call redraw().
class Tofm
{
    // tests/tofm_test.cpp renders the screens.
    friend class TofmTest;

public:
    Tofm(TakeoutCore *core, Player *player);
    ~Tofm();

    /** Runs until the user quits (q, Ctrl-C); the exit code. */
    int run();

    /**
     * `tofm play …`: once signed in, searches for [words] and plays the match — an artist's
     * popular tracks or radio, an album, tracks, a station ([kind] "artist", "radio", "album",
     * "song", or "" for the best of them) — and shows Now Playing.
     */
    void playRequest(const QString &kind, const QString &words);
    /** `tofm --status`: "▶ Artist – Title" (⏸ when paused), or "" with nothing playing. */
    QString status() const;
    /** What's playing as "Artist – Title" (a stream's song from its ICY title; then [station]
     *  is the station's name, else empty). */
    QString playingLine(QString *station = nullptr) const;

private:
    enum class Screen { Starting, SignIn, Code, Browse };

    /** A line of a page: a heading, an action ("▶ Play"), or something to open or play. */
    struct Row {
        /** Note: a line of text (a description), not selectable. */
        enum Kind { Header, Action, Item, Note } kind = Item;
        QString title;
        QString detail;
        QString right;
        /** A track's ETag: ♥ shows and toggles it. */
        QString etag;
        /** Enter. */
        std::function<void()> activate;
        /** a / n: add a track at the end of the queue (true) or play it next. */
        std::function<void(bool last)> enqueue;
        /** d: download it (an episode). */
        std::function<void()> download;
        /** +: add it to a playlist (a track, by its id). */
        QString trackId;
        /** D or Delete: take it out of what lists it (a playlist's track); asks first. */
        std::function<void()> remove;
        /** m: mark it played, or not played (a podcast episode). */
        std::function<void()> mark;
        /** An artist's ♥ row: its title follows the shared favorite artists (this arid). */
        QString favoriteArtist;
        /** A station's row ("st-<id>"): a live one shows what's on. */
        QString stationId;
        /** → or l: open its page when that's not what Enter does (a live station's schedule). */
        std::function<void()> open;
        /** A station page's Listen row (this station's id): it follows what the player is doing. */
        QString listenTo;
    };

    /** A page of rows: a sidebar section, or what it opened (an artist, an album). */
    struct Page {
        QString title;
        QString subtitle;
        std::vector<Row> rows;
        bool loading = false;
        QString error;
        /** Index into visibleRows(), and the first one shown. */
        int selected = 0;
        int scroll = 0;
        QString filter;
        bool filtering = false;
        /**
         * A search page: the "filter" is the query, Enter runs this with it, and rows aren't
         * filtered by it.
         */
        std::function<void(const QString &)> search;
        /** A cover (album, artist) beside the title; "" for none. */
        QString coverUri;
        /** The playlist this page shows, if it's one: shown again after an edit. */
        QVariant playlistId;
        /** A live station's page: what it shows (StationPage), and when it was fetched. */
        QVariantMap station;
        qint64 fetchedAt = 0;
        /** A page that keeps up with the time: which fill (or Radio's ask) is the latest. */
        int follow = 0;
        /** Brings a time-based page up to now: run when it's seen again and when the computer wakes. */
        std::function<void()> catchUp;
        /** Rows to show: all, or those matching the filter (headings and actions hidden). */
        std::vector<int> visibleRows() const;
    };
    using PagePtr = std::shared_ptr<Page>;

    // The sidebar shows them in sections()'s order; their names (sectionName) follow this one.
    enum class Section {
        Recent, Search, RecentlyAdded, NewReleases, Artists, Favorites, Playlists, Radio, Podcasts, Movies, Shows, Downloads, Settings,
        Activity, Recommended,
    };

    /** Album art: as the terminal allows (block characters for now), always characters, or none. */
    enum class Art { Auto, Characters, Off };

    /** A one-line question at the bottom (the ListenBrainz token, "sign out?"). */
    struct Prompt {
        QString label;
        QString value;
        bool secret = false;
        /** y / n instead of typing. */
        bool yesNo = false;
        std::function<void(const QString &)> done;
    };

    // ---- Shell (Tofm.cpp) ----
    ftxui::Component build();
    ftxui::Element render();
    bool onEvent(const ftxui::Event &event);
    void sessionChanged();
    void redraw();
    void flash(const QString &message);
    void quit();
    /** The terminal's size (a test sets its own). */
    int columns() const { return m_size.first ? m_size.first : m_screen.dimx(); }
    int rows() const { return m_size.second ? m_size.second : m_screen.dimy(); }

    // ---- Sign-in (Tofm.cpp) ----
    ftxui::Element renderSignIn();
    ftxui::Element renderCode();
    bool onSignInEvent(const ftxui::Event &event);
    void requestCode();
    void cancelCode();
    int secondsLeft() const;

    // ---- Browsing (Browse.cpp) ----
    ftxui::Element renderBrowse();
    ftxui::Element renderSidebar();
    ftxui::Element renderPage(const Page &page, int height);
    bool onBrowseEvent(const ftxui::Event &event);
    bool onPageEvent(Page &page, const ftxui::Event &event);
    void showSection(Section section);
    void push(const PagePtr &page);
    void back();
    Page *currentPage();
    PagePtr sectionPage(Section section);
    PagePtr recentPage();
    PagePtr albumListPage(const QString &title, const QString &call);
    PagePtr artistsPage();
    PagePtr favoritesPage();
    PagePtr artistPage(const QVariantMap &artist);
    /** An artist's Want List (LIB-16): Enter opens where to look for a release, → lists them. */
    PagePtr wantListPage(const QString &artistId, const QString &artist);
    /**
     * An artist's shows from setlist.fm (LIB-17), newest first: the tour setlist, then the
     * shows; / searches ("Tampa 2024", "venue:Red Rocks"), and more pages load when asked.
     */
    PagePtr setlistsPage(const QString &artistId, const QString &artist);
    /** Fills [page] with the shows matching [search], page [number] (1 starts over). */
    void loadShows(const PagePtr &page, const QString &artistId, const QString &artist, const QVariantMap &search, int number);
    /** A show's setlist, by setlist.fm's id: its songs, played from where Enter is. */
    PagePtr setlistPage(const QString &setlistId);
    /** The typical setlist of the artist's current tour. */
    PagePtr tourSetlistPage(const QString &artistId, const QString &artist);
    /** A setlist's songs on [page] (encores headed, tape and songs not in the library as notes). */
    void fillSetlist(Page &page, const QVariantList &songs, const std::function<void(int)> &play);
    /** [url] in the desktop's browser (xdg-open), saying so. */
    void openUrl(const QString &url);
    PagePtr albumPage(const QVariantMap &album);
    /** One album within compilation [id] (LIB-18), by its first [disc]; [compilation] is its name. */
    PagePtr compilationAlbumPage(const QString &id, int disc, const QString &compilation);
    /** The server's play stats (LIB-14): [kind] 0 artists, 1 releases, 2 tracks; [interval] 0–3. */
    PagePtr activityPage(int kind, int interval);
    /** The server's recommendation sets (LIB-3), each under its name. */
    PagePtr recommendedPage();
    /** The sidebar's sections, those the server's library has. */
    std::vector<Section> sections() const;

    // ---- Search, playlists, radio, podcasts, video (Library.cpp) ----
    PagePtr searchPage();
    void runSearch(const PagePtr &page, const QString &query);
    PagePtr playlistsPage();
    PagePtr playlistPage(const QVariantMap &playlist);
    /** Asks which playlist (or a new one) to add track [trackId] ([title]) to (LIB-13). */
    void addToPlaylist(const QString &trackId, const QString &title);
    /** Shows playlist [id] again, as it is now (after an edit). */
    void reloadPlaylist(const QVariant &id, const QString &name);
    PagePtr radioPage();
    /** Fills the Radio page's live stations with what's on, and again as tracks end. */
    void radioNow(const std::weak_ptr<Page> &page);
    /** A station page's Listen row: Listen, or Listening / Resume / Jump to live while it's playing. */
    Row listenRow(const QString &stationId);
    void refreshListen();
    /** The page on screen catches up, if it's one that keeps up with the time. */
    void catchUp();
    /** The Now Playing bar is left out: a station's page while that station is playing. */
    bool barHidden() const;
    /** Recently Played built again (new entries, or its times moved on). */
    void refreshRecent();
    /** A live station's page: Listen, the shows coming up, its schedule; more on request. */
    PagePtr stationPage(const QVariantMap &station);
    void fillStation(Page &page, const QString &stationId, const QVariantMap &data);
    PagePtr podcastsPage();
    PagePtr podcastPage(const QVariantMap &series);
    PagePtr videoListPage(const QString &title, const QString &call);
    PagePtr videoPage(const QVariantMap &card);
    Row videoRow(const QVariantMap &card);
    Row stationRow(const QVariantMap &station);

    // ---- Downloads (Downloads.cpp) ----
    PagePtr downloadsPage();
    void refreshDownloads();
    /** Downloads movie or episode [id]: room is made first (cached tracks go), else it asks. */
    void downloadVideo(const QString &id);
    /** Downloads the queue [call] returns: all of it, or its item [only]. */
    /** Downloads [call]'s queue (or its item [only]), grouped as [group] when given, else as the queue. */
    void downloadCall(const QString &call, const QVariantMap &args, int only = -1, const QString &group = {});
    /** "↓ Download" or "✕ Remove download" for [etags] (an album's tracks, a playlist's items). */
    Row downloadRow(const QStringList &etags, std::function<void()> download);
    /** ✓, a percentage, or "" for [etag]'s download. */
    QString downloadMark(const QString &etag) const;
    void removeDownloads(const QStringList &etags, const QString &what);

    // ---- Settings and help (Settings.cpp) ----
    PagePtr settingsPage();
    /** Approves another device's code (SIGN-11): asks for it, the user, password and passcode. */
    void linkDevice();
    void refreshSettings();
    ftxui::Element renderHelp();
    void ask(const Prompt &prompt);
    bool onPromptEvent(const ftxui::Event &event);
    ftxui::Element renderPrompt();
    Art art() const;
    bool barCover() const;

    // ---- Video in an external player (Video.cpp) ----
    /** Plays movie / series / episode [id] in mpv, from where it was left unless [startOver]. */
    void playVideo(const QString &id, bool startOver);
    void videoEvent(const QByteArray &line);
    /** Connects to mpv's control socket, if it's there yet. */
    void connectVideo();
    void saveVideoProgress();
    void videoClosed();
    Row albumRow(const QVariantMap &album, bool showArtist);
    Row artistRow(const QVariantMap &artist);
    Row trackRow(const QVariantMap &track, const QString &detail, std::function<void()> play);
    /** Loads [call]'s result into [page] with [fill], showing loading / failure meanwhile. */
    void load(const PagePtr &page, const QString &call, const QVariantMap &args,
              std::function<void(Page &, const QVariant &)> fill);
    void playCall(const QString &call, const QVariantMap &args, bool shuffled = false);
    void enqueueTrack(const QString &trackId, bool last);
    void toggleFavorite(const QString &etag);
    int pageHeight() const;

    // ---- Now Playing (NowPlaying.cpp) ----
    ftxui::Element renderBar();
    ftxui::Element renderNowPlaying(int height);
    bool onPlayerKey(const ftxui::Event &event);
    bool onNowPlayingEvent(const ftxui::Event &event);
    /** [text] scrolled to fit [width] columns when it's too long (as the other apps' titles). */
    QString marquee(const QString &text, int width) const;

    TakeoutCore *m_core;
    Player *m_player;
    std::unique_ptr<Cover> m_cover;
    ftxui::ScreenInteractive m_screen;
    std::pair<int, int> m_size{0, 0};
    ftxui::Component m_root;
    ftxui::Component m_serverInput;
    QTimer m_frames;
    QTimer m_countdown;
    QTimer m_marqueeTick;
    QDateTime m_marqueeStart;
    /** A title drawn this frame is too long and scrolls: the ticker runs only then. */
    mutable bool m_marqueeScrolling = false;

    Screen m_screenState = Screen::Starting;
    QString m_flash;
    QTimer m_flashTimer;
    /** Each minute: Recently Played's relative times, while it's shown. */
    QTimer m_minute;

    // Sign-in.
    std::string m_server;
    QString m_error;
    QString m_code;
    QString m_link;
    QDateTime m_expiresAt;
    bool m_expired = false;
    bool m_requesting = false;
    int m_codeGeneration = 0;

    // Browsing.
    Section m_section = Section::Recent;
    bool m_sidebarFocused = false;
    std::vector<PagePtr> m_stack;
    bool m_nowPlaying = false;
    int m_queueSelected = 0;
    int m_queueScroll = 0;
    bool m_help = false;
    /** A `tofm play …` waiting for the sign-in. */
    std::optional<std::pair<QString, QString>> m_pendingPlay;
    std::unique_ptr<Prompt> m_prompt;
    /** tofm's own settings (album art): ~/.config/tofm/tofm.conf. */
    QSettings m_prefs;

    // The video playing in mpv: its process, control socket, the token file, and where it got.
    struct Video {
        QProcess *process = nullptr;
        QLocalSocket *socket = nullptr;
        QString title;
        QString etag;
        QString configFile;
        QString socketPath;
        double position = 0;
        double duration = 0;
        QByteArray pending;
    } m_video;
    QTimer m_videoSave;
    /** Watches the runtime folder for mpv's control socket while it starts. */
    class QFileSystemWatcher *m_videoWatch = nullptr;
    bool m_videoConnecting = false;
};
