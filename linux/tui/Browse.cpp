// tofm: the sidebar, its pages (lists of rows) and what they open.

#include "Tofm.h"

#include <QProcess>

#include "Cover.h"
#include "Player.h"
#include "TakeoutCore.h"
#include "Text.h"

#include <ftxui/screen/string.hpp>

using namespace ftxui;

namespace {
constexpr int SidebarWidth = 18;

QString ago(qint64 ms)
{
    const qint64 minutes = (QDateTime::currentMSecsSinceEpoch() - ms) / 60000;
    if (minutes < 1) return QStringLiteral("just now");
    if (minutes < 60) return QStringLiteral("%1m ago").arg(minutes);
    if (minutes < 24 * 60) return QStringLiteral("%1h ago").arg(minutes / 60);
    if (minutes < 30 * 24 * 60) return QStringLiteral("%1d ago").arg(minutes / (24 * 60));
    return QDateTime::fromMSecsSinceEpoch(ms).toString(QStringLiteral("yyyy-MM-dd"));
}

QString joined(const QStringList &parts, const QString &separator = QStringLiteral(" · "))
{
    QStringList kept;
    for (const QString &part : parts)
        if (!part.isEmpty()) kept << part;
    return kept.join(separator);
}

bool selectable(const auto &row)
{
    using Row = std::decay_t<decltype(row)>;
    return row.kind != Row::Header && row.kind != Row::Note;
}
}

// ---- Pages ----

std::vector<int> Tofm::Page::visibleRows() const
{
    std::vector<int> shown;
    for (int i = 0; i < int(rows.size()); ++i) {
        const Row &row = rows[i];
        if (filter.isEmpty() || search) {
            shown.push_back(i);
        } else if (row.kind == Row::Item
                   && (row.title.contains(filter, Qt::CaseInsensitive) || row.detail.contains(filter, Qt::CaseInsensitive))) {
            shown.push_back(i);
        }
    }
    return shown;
}

namespace {
/** Moves [page]'s selection [delta] rows, skipping headings; stays put at the ends. */
void moveSelection(auto &page, int delta)
{
    const std::vector<int> shown = page.visibleRows();
    if (shown.empty()) return;
    int at = std::clamp(page.selected, 0, int(shown.size()) - 1);
    const int step = delta > 0 ? 1 : -1;
    int moved = 0;
    for (int i = at + step; i >= 0 && i < int(shown.size()) && moved != delta; i += step) {
        if (selectable(page.rows[shown[i]])) {
            at = i;
            moved += step;
        }
    }
    page.selected = at;
}

/** The first selectable row, after (re)loading or filtering. */
void selectFirst(auto &page)
{
    const std::vector<int> shown = page.visibleRows();
    page.selected = 0;
    page.scroll = 0;
    for (int i = 0; i < int(shown.size()); ++i) {
        if (selectable(page.rows[shown[i]])) {
            page.selected = i;
            return;
        }
    }
}
}

Tofm::Page *Tofm::currentPage() { return m_stack.empty() ? nullptr : m_stack.back().get(); }

void Tofm::showSection(Section section)
{
    if (section == Section::Downloads || section == Section::Settings) m_core->call("refreshCache");
    m_section = section;
    m_stack.clear();
    m_stack.push_back(sectionPage(section));
    redraw();
}

void Tofm::push(const PagePtr &page)
{
    m_stack.push_back(page);
    m_sidebarFocused = false;
    redraw();
}

void Tofm::back()
{
    if (m_stack.size() > 1) {
        m_stack.pop_back();
        catchUp(); // the page under it may have fallen behind
    } else {
        m_sidebarFocused = true;
    }
    redraw();
}

void Tofm::catchUp()
{
    // A copy: Recently Played's replaces the page (and the function with it) as it runs.
    if (Page *page = currentPage(); page && page->catchUp) {
        const auto catchUp = page->catchUp;
        catchUp();
    }
}

std::vector<Tofm::Section> Tofm::sections() const
{
    // What the server has, as the KDE app's sidebar (music unless it says otherwise).
    const QVariantMap library = m_core->library();
    const bool music = library.value("hasMusic", true).toBool();
    std::vector<Section> shown = {Section::Recent, Section::Search};
    if (music) shown.push_back(Section::Activity);
    if (music) {
        for (Section section : {Section::RecentlyAdded, Section::NewReleases, Section::Artists, Section::Favorites})
            shown.push_back(section);
        if (library.value("hasPlaylists", true).toBool()) shown.push_back(Section::Playlists);
        shown.push_back(Section::Radio);
    }
    if (library.value("hasPodcasts").toBool()) shown.push_back(Section::Podcasts);
    if (library.value("hasMovies").toBool()) shown.push_back(Section::Movies);
    if (library.value("hasShows").toBool()) shown.push_back(Section::Shows);
    if (library.value("hasRecommendations").toBool() && !library.value("recommendations").toList().isEmpty())
        shown.push_back(Section::Recommended);
    shown.push_back(Section::Downloads);
    shown.push_back(Section::Settings);
    return shown;
}

namespace {
const char *sectionName(int section)
{
    static const char *const Names[] = {"Recent", "Search", "Recently Added", "New Releases", "Artists", "Favorites",
                                        "Playlists", "Radio", "Podcasts", "Movies", "TV Shows", "Downloads", "Settings",
                                        "Activity", "Recommended"};
    return Names[section];
}
}

Tofm::PagePtr Tofm::sectionPage(Section section)
{
    switch (section) {
    case Section::Recent: return recentPage();
    case Section::Search: return searchPage();
    case Section::Playlists: return playlistsPage();
    case Section::Radio: return radioPage();
    case Section::Podcasts: return podcastsPage();
    case Section::Movies: return videoListPage(QStringLiteral("Movies"), QStringLiteral("movies"));
    case Section::Shows: return videoListPage(QStringLiteral("TV Shows"), QStringLiteral("shows"));
    case Section::Downloads: return downloadsPage();
    case Section::Settings: return settingsPage();
    case Section::RecentlyAdded: return albumListPage(QStringLiteral("Recently Added"), QStringLiteral("recentlyAdded"));
    case Section::NewReleases: return albumListPage(QStringLiteral("New Releases"), QStringLiteral("newReleases"));
    case Section::Artists: return artistsPage();
    case Section::Favorites: return favoritesPage();
    case Section::Activity: return activityPage(0, 0);
    case Section::Recommended: return recommendedPage();
    }
    return recentPage();
}

void Tofm::load(const PagePtr &page, const QString &call, const QVariantMap &args,
                std::function<void(Page &, const QVariant &)> fill)
{
    page->loading = true;
    std::weak_ptr<Page> weak = page;
    m_core->call(call, args, [this, weak, fill](const QVariant &result, const QVariant &error) {
        const PagePtr page = weak.lock();
        if (!page) return; // navigated away
        page->loading = false;
        if (error.isValid()) {
            page->error = error.toMap().value("kind").toString() == "network"
                ? QStringLiteral("Can't reach the server.")
                : QStringLiteral("Couldn't load this: %1").arg(error.toMap().value("message").toString());
        } else {
            fill(*page, result);
            selectFirst(*page);
        }
        redraw();
    });
}

Tofm::PagePtr Tofm::recentPage()
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Recently Played");
    // Seen again (the computer awake): its times are as of now.
    page->catchUp = [this] { refreshRecent(); };
    const QVariantList entries = m_core->recentlyPlayed();
    for (const QVariant &value : entries) {
        const QVariantMap entry = value.toMap();
        const QVariantList items = entry.value("items").toList();
        Row row;
        row.title = entry.value("title").toString();
        row.detail = recentDetail(row.title, entry.value("creator").toString(), int(items.size()),
                                  !items.isEmpty() && items.first().toMap().value("podcast").toBool(),
                                  entry.value("location").toString().startsWith(QStringLiteral("/api/stations/")));
        row.right = ago(entry.value("playedAt").toLongLong());
        row.activate = [this, entry, items] {
            // Played again from where it got to, as the other apps' Recently Played.
            QVariantMap queue{
                {"title", entry.value("title")},
                {"creator", entry.value("creator")},
                {"imageUri", entry.value("imageUri")},
                {"items", items},
                {"startIndex", std::clamp(entry.value("index").toInt(), 0, std::max(0, int(items.size()) - 1))},
                {"startPositionMs", entry.value("positionMs")},
                {"location", entry.value("location")},
            };
            m_player->play(queue);
        };
        page->rows.push_back(row);
    }
    // Stream History (RADIO-5): the songs heard on live streams, below the queues.
    const QVariantList songs = m_core->streamHistory();
    if (!songs.isEmpty() && !entries.isEmpty()) page->rows.push_back({Row::Header, QStringLiteral("Stream History")});
    for (const QVariant &value : songs) {
        const QVariantMap song = value.toMap();
        Row row;
        row.title = song.value("song").toString();
        row.detail = joined({song.value("artist").toString(), song.value("station").toString()});
        row.right = ago(song.value("heardAt").toLongLong());
        page->rows.push_back(row); // a record only: nothing to play again
    }
    if (!entries.isEmpty() || !songs.isEmpty()) {
        page->rows.push_back({Row::Header, QString()});
        page->rows.push_back({Row::Action, QStringLiteral("✕ Clear"), QStringLiteral("Recently Played and Stream History here"), {}, {}, [this] {
            ask({QStringLiteral("Clear Recently Played and Stream History?"), {}, false, true,
                 [this](const QString &) { m_core->call("clearHistory"); }});
        }, {}});
    }
    if (entries.isEmpty() && songs.isEmpty()) page->error = QStringLiteral("Nothing played yet. Pick an album from the sidebar.");
    selectFirst(*page);
    return page;
}

Tofm::PagePtr Tofm::activityPage(int kind, int interval)
{
    static const char *const Kinds[] = {"Artists", "Releases", "Tracks"};
    static const char *const Intervals[] = {"Recent", "LastWeek", "ThisMonth", "LastMonth"};
    static const char *const IntervalNames[] = {"Recent", "Last week", "This month", "Last month"};
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Activity");
    page->subtitle = QStringLiteral("%1 · %2 · the server's play stats").arg(Kinds[kind], IntervalNames[interval]);
    // Enter on these steps through what's shown and the period, as the other apps' tabs.
    auto again = [this](int kind, int interval) {
        return [this, kind, interval] {
            if (m_stack.empty()) return;
            m_stack.back() = activityPage(kind, interval);
            redraw();
        };
    };
    page->rows.push_back({Row::Action, QStringLiteral("Show: %1").arg(Kinds[kind]), QStringLiteral("Enter for the next"), {}, {},
                          again((kind + 1) % 3, interval), {}});
    page->rows.push_back({Row::Action, QStringLiteral("Period: %1").arg(IntervalNames[interval]), QStringLiteral("Enter for the next"), {}, {},
                          again(kind, (interval + 1) % 4), {}});
    page->rows.push_back({Row::Header, QString::fromUtf8(Kinds[kind])});
    load(page, QStringLiteral("activity"), {{"interval", Intervals[interval]}}, [this, kind](Page &page, const QVariant &result) {
        const QVariantMap stats = result.toMap();
        auto plays = [](const QVariantMap &counted) {
            const int n = counted.value("count").toInt();
            return n == 1 ? QStringLiteral("1 play") : QStringLiteral("%1 plays").arg(n);
        };
        // Without entries the server sends with no name (a release no longer in the library).
        if (kind == 0) {
            for (const QVariant &value : stats.value("artists").toList()) {
                const QVariantMap counted = value.toMap(), artist = counted.value("item").toMap();
                if (artist.value("name").toString().isEmpty()) continue;
                Row row = artistRow(artist);
                // Not in the library (a compilation's artist): no page to open.
                if (artist.value("id").toString().isEmpty()) row.activate = nullptr;
                row.right = plays(counted);
                page.rows.push_back(row);
            }
        } else if (kind == 1) {
            for (const QVariant &value : stats.value("albums").toList()) {
                const QVariantMap counted = value.toMap(), album = counted.value("item").toMap();
                if (album.value("name").toString().isEmpty()) continue;
                Row row = albumRow(album, true);
                row.right = plays(counted);
                page.rows.push_back(row);
            }
        } else {
            QVariantList tracks;
            QList<QVariantMap> counts;
            for (const QVariant &value : stats.value("tracks").toList()) {
                const QVariantMap counted = value.toMap();
                if (counted.value("item").toMap().value("title").toString().isEmpty()) continue;
                tracks << counted.value("item");
                counts << counted;
            }
            for (int i = 0; i < tracks.size(); ++i) {
                const QVariantMap track = tracks[i].toMap();
                Row row = trackRow(track, joined({track.value("artist").toString(), track.value("album").toString()}), [this, tracks, i] {
                    playCall(QStringLiteral("tracksQueue"), {{"title", QStringLiteral("Activity")}, {"tracks", tracks}, {"startIndex", i}});
                });
                row.right = plays(counts[i]);
                page.rows.push_back(row);
            }
        }
        if (page.rows.size() == 3) page.rows.push_back({Row::Note, QStringLiteral("Nothing played. Plays show here when Track Activity is on.")});
    });
    return page;
}

Tofm::PagePtr Tofm::recommendedPage()
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Recommended");
    page->subtitle = QStringLiteral("the server's picks");
    load(page, QStringLiteral("recommendations"), {}, [this](Page &page, const QVariant &result) {
        for (const QVariant &value : result.toList()) {
            const QVariantMap set = value.toMap();
            page.rows.push_back({Row::Header, set.value("name").toString()});
            for (const QVariant &card : set.value("titles").toList()) page.rows.push_back(videoRow(card.toMap()));
        }
        if (page.rows.empty()) page.error = QStringLiteral("No recommendations.");
    });
    return page;
}

Tofm::PagePtr Tofm::albumListPage(const QString &title, const QString &call)
{
    auto page = std::make_shared<Page>();
    page->title = title;
    load(page, call, {}, [this](Page &page, const QVariant &result) {
        for (const QVariant &album : result.toList()) page.rows.push_back(albumRow(album.toMap(), true));
    });
    return page;
}

Tofm::PagePtr Tofm::artistsPage()
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Artists");
    load(page, QStringLiteral("artists"), {}, [this](Page &page, const QVariant &result) {
        for (const QVariant &artist : result.toList()) page.rows.push_back(artistRow(artist.toMap()));
        page.subtitle = QStringLiteral("%1 artists · / to find one").arg(page.rows.size());
    });
    return page;
}

Tofm::PagePtr Tofm::favoritesPage()
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Favorites");
    load(page, QStringLiteral("favorites"), {}, [this](Page &page, const QVariant &result) {
        const QVariantMap favorites = result.toMap();
        const QVariantList artists = favorites.value("artists").toList();
        const QVariantList tracks = favorites.value("tracks").toList();
        if (!tracks.isEmpty()) {
            page.rows.push_back({Row::Action, QStringLiteral("▶ Play favorite tracks"), {}, {}, {},
                                 [this] { playCall(QStringLiteral("favoritesQueue"), {{"startIndex", 0}}); }, {}});
        }
        if (!artists.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Artists")});
        for (const QVariant &artist : artists) page.rows.push_back(artistRow(artist.toMap()));
        if (!tracks.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Tracks")});
        for (int i = 0; i < tracks.size(); ++i) {
            const QVariantMap track = tracks[i].toMap();
            page.rows.push_back(trackRow(track, joined({track.value("artist").toString(), track.value("album").toString()}),
                                         [this, i] { playCall(QStringLiteral("favoritesQueue"), {{"startIndex", i}}); }));
        }
        if (artists.isEmpty() && tracks.isEmpty()) page.error = QStringLiteral("No favorites yet: f on a track adds it.");
    });
    return page;
}

Tofm::PagePtr Tofm::artistPage(const QVariantMap &artist)
{
    auto page = std::make_shared<Page>();
    const QString id = artist.value("id").toString();
    page->title = artist.value("name").toString();
    page->subtitle = artist.value("genre").toString();
    page->coverUri = artist.value("imageUri").toString();
    load(page, QStringLiteral("artistDetails"), {{"artistId", id}}, [this, id](Page &page, const QVariant &result) {
        const QVariantMap details = result.toMap();
        const QVariantMap artist = details.value("artist").toMap();
        const QString name = artist.value("name").toString();
        page.title = name;
        page.subtitle = artist.value("genre").toString();
        page.coverUri = artist.value("imageUri").toString();
        auto mix = [this, id](const char *mix) {
            return [this, id, mix] { playCall(QStringLiteral("artistQueue"), {{"artistId", id}, {"mix", mix}}); };
        };
        // The artist's actions (LIB-6): ♥ first, by the name, then Shuffle, Radio, Setlists and
        // Want List. No Popular mix: the popular tracks below play from their list.
        const QString arid = artist.value("arid").toString();
        if (!arid.isEmpty()) {
            // Its title follows the shared favorite artists (drawn with them: favoriteRow).
            Row row{Row::Action, QString(), {}, {}, {}, [this, arid] {
                const bool favorite = m_core->favoriteArtists().contains(arid);
                m_core->call("setArtistFavorite", {{"arid", arid}, {"favorite", !favorite}});
                flash(favorite ? QStringLiteral("Removed from favorites") : QStringLiteral("Added to favorites"));
            }, {}};
            row.favoriteArtist = arid;
            page.rows.push_back(row);
        }
        page.rows.push_back({Row::Action, QStringLiteral("⤮ Shuffle"), {}, {}, {}, mix("Shuffle"), {}});
        page.rows.push_back({Row::Action, QStringLiteral("≋ Radio"), QStringLiteral("this artist and similar ones"), {}, {}, mix("Radio"), {}});
        // Concerts from setlist.fm (LIB-17), when the server has them and the artist an ARID.
        if (!arid.isEmpty() && m_core->library().value("hasSetlists").toBool()) {
            page.rows.push_back({Row::Action, QStringLiteral("♫ Setlists"), QStringLiteral("concerts and what was played, from setlist.fm"),
                                 {}, {}, [this, id, name] { push(setlistsPage(id, name)); }});
        }
        // The releases the library doesn't have (LIB-16).
        page.rows.push_back({Row::Action, QStringLiteral("☰ Want List"), QStringLiteral("releases not in your library"), {}, {},
                             [this, id, name] { push(wantListPage(id, name)); }});
        const QVariantList popular = details.value("popular").toList().mid(0, 5);
        if (!popular.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Popular")});
        for (int i = 0; i < popular.size(); ++i) {
            const QVariantMap track = popular[i].toMap();
            page.rows.push_back(trackRow(track, track.value("album").toString(), [this, name, popular, i] {
                playCall(QStringLiteral("tracksQueue"), {{"title", name}, {"tracks", popular}, {"startIndex", i}});
            }));
        }
        for (auto [key, heading] : {std::pair{"albums", "Albums"}, {"singles", "Singles & EPs"}, {"otherReleases", "Other releases"}}) {
            const QVariantList albums = details.value(key).toList();
            if (!albums.isEmpty()) page.rows.push_back({Row::Header, QString::fromUtf8(heading)});
            for (const QVariant &album : albums) page.rows.push_back(albumRow(album.toMap(), false));
        }
        const QVariantList similar = details.value("similar").toList();
        if (!similar.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Similar artists")});
        for (const QVariant &other : similar) page.rows.push_back(artistRow(other.toMap()));
    });
    return page;
}

Tofm::PagePtr Tofm::wantListPage(const QString &artistId, const QString &artist)
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Want List");
    page->subtitle = artist;
    load(page, QStringLiteral("wantList"), {{"artistId", artistId}}, [this, artist](Page &page, const QVariant &result) {
        const QVariantList releases = result.toList();
        if (releases.isEmpty()) {
            page.rows.push_back({Row::Note, QStringLiteral("Your library has every release the server knows of.")});
            return;
        }
        for (const QVariant &value : releases) {
            const QVariantMap release = value.toMap();
            // Where to look for it: Amazon and its price tracker (with an ASIN), MusicBrainz, a search.
            QList<std::pair<QString, QString>> links;
            const QString amazon = release.value("amazonUri").toString();
            if (!amazon.isEmpty()) {
                links.append({QStringLiteral("Amazon"), amazon});
                links.append({QStringLiteral("CamelCamelCamel"), release.value("camelUri").toString()});
            }
            const QString musicBrainz = release.value("musicBrainzUri").toString();
            if (!musicBrainz.isEmpty()) links.append({QStringLiteral("MusicBrainz"), musicBrainz});
            links.append({QStringLiteral("Search"), release.value("searchUri").toString()});

            Row row;
            row.title = release.value("name").toString();
            row.detail = joined({release.value("year").toString(), release.value("type").toString(),
                                 release.value("country").toString()});
            // Enter opens the first place to look; → lists them all.
            const QString first = links.first().second;
            row.activate = [this, first] { openUrl(first); };
            const QString name = row.title;
            row.open = [this, name, artist, links] {
                auto page = std::make_shared<Page>();
                page->title = name;
                page->subtitle = artist;
                for (const auto &[label, url] : links)
                    page->rows.push_back({Row::Action, QStringLiteral("↗ ") + label, url, {}, {}, [this, url] { openUrl(url); }});
                push(page);
            };
            page.rows.push_back(row);
        }
    });
    return page;
}

namespace {

/** "Tampa 2024" → city Tampa, year 2024; "venue:Red Rocks" → venue (the rest of the line). */
QVariantMap setlistSearch(const QString &query)
{
    QVariantMap search;
    QString rest = query.trimmed();
    const int venue = rest.indexOf(QStringLiteral("venue:"), 0, Qt::CaseInsensitive);
    if (venue >= 0) {
        search.insert("venue", rest.mid(venue + 6).trimmed());
        rest = rest.left(venue).trimmed();
    }
    QStringList city;
    for (const QString &word : rest.split(QLatin1Char(' '), Qt::SkipEmptyParts)) {
        bool number = false;
        word.toInt(&number);
        if (number && word.size() == 4) search.insert("year", word);
        else city << word;
    }
    if (!city.isEmpty()) search.insert("city", city.join(QLatin1Char(' ')));
    return search;
}

/** Why setlists couldn't be shown: setlist.fm failing (502), a bad search (400), else. */
QString setlistError(const QVariantMap &error)
{
    if (error.value("kind").toString() == "network") return QStringLiteral("Can't reach the server.");
    switch (error.value("status").toInt()) {
    case 502: return QStringLiteral("setlist.fm is unavailable right now.");
    case 400: return QStringLiteral("Check the search: a year is 1900 to next year.");
    default: return QStringLiteral("Couldn't load this: %1").arg(error.value("message").toString());
    }
}

} // namespace

Tofm::PagePtr Tofm::setlistsPage(const QString &artistId, const QString &artist)
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Setlists");
    page->subtitle = artist;
    std::weak_ptr<Page> weak = page;
    page->search = [this, weak, artistId, artist](const QString &query) {
        if (const PagePtr page = weak.lock()) loadShows(page, artistId, artist, setlistSearch(query), 1);
    };
    loadShows(page, artistId, artist, {}, 1);
    return page;
}

void Tofm::loadShows(const PagePtr &page, const QString &artistId, const QString &artist, const QVariantMap &search, int number)
{
    std::weak_ptr<Page> weak = page;
    page->error.clear();
    if (number == 1) {
        page->rows.clear();
        page->selected = 0;
        page->scroll = 0;
        page->rows.push_back({Row::Action, QStringLiteral("▶ Tour Setlist"), QStringLiteral("what the current tour usually plays"), {}, {},
                              [this, artistId, artist] { push(tourSetlistPage(artistId, artist)); }});
        if (!search.isEmpty()) {
            page->rows.push_back({Row::Action, QStringLiteral("✕ Clear the search"), {}, {}, {}, [this, weak, artistId, artist] {
                if (const PagePtr page = weak.lock()) loadShows(page, artistId, artist, {}, 1);
            }});
        }
        page->rows.push_back({Row::Note, QStringLiteral("/ searches: a city and a year (Tampa 2024), or venue:Red Rocks")});
    } else if (!page->rows.empty() && page->rows.back().title.startsWith(QStringLiteral("… More"))) {
        page->rows.pop_back(); // the More row, replaced by what it asked for
    }
    page->loading = true;
    m_core->call(QStringLiteral("setlists"), {{"artistId", artistId}, {"page", number}, {"search", search}},
                 [this, weak, artistId, artist, search, number](const QVariant &result, const QVariant &error) {
        const PagePtr page = weak.lock();
        if (!page) return;
        page->loading = false;
        const QVariantMap failure = error.toMap();
        if (error.isValid() && failure.value("status").toInt() != 404) {
            page->error = setlistError(failure);
            redraw();
            return;
        }
        const QVariantMap shows = result.toMap();
        const QVariantList list = shows.value("shows").toList();
        if (number == 1 && list.isEmpty()) {
            page->rows.push_back({Row::Note, search.isEmpty() ? QStringLiteral("No shows yet.") : QStringLiteral("No shows found.")});
        }
        for (const QVariant &value : list) {
            const QVariantMap show = value.toMap();
            Row row;
            row.title = show.value("venue").toString();
            row.detail = joined({show.value("dateText").toString(), show.value("place").toString(), show.value("tour").toString()});
            const int songs = show.value("songs").toInt();
            row.right = songs > 0 ? QStringLiteral("%1/%2").arg(show.value("matched").toInt()).arg(songs) : QStringLiteral("no songs");
            const QString id = show.value("id").toString();
            row.activate = [this, id] { push(setlistPage(id)); };
            page->rows.push_back(row);
        }
        if (number == 1) {
            // setlist.fm's terms ask for credit and a link to the source.
            const QString url = shows.value("url").toString();
            page->rows.push_back({Row::Action, QStringLiteral("↗ Source: setlist.fm"), url, {}, {},
                                  [this, url] { openUrl(url.isEmpty() ? QStringLiteral("https://www.setlist.fm") : url); }});
        }
        if (shows.value("page").toInt() < shows.value("pages").toInt()) {
            // Only when asked: setlist.fm has a daily limit.
            page->rows.push_back({Row::Action, QStringLiteral("… More shows"), {}, {}, {}, [this, weak, artistId, artist, search, number] {
                if (const PagePtr page = weak.lock()) loadShows(page, artistId, artist, search, number + 1);
            }});
        }
        if (number == 1) selectFirst(*page);
        redraw();
    });
}

void Tofm::fillSetlist(Page &page, const QVariantList &songs, const std::function<void(int)> &play)
{
    int encore = 0;
    for (const QVariant &value : songs) {
        const QVariantMap song = value.toMap();
        if (song.value("encore").toInt() != encore) {
            encore = song.value("encore").toInt();
            page.rows.push_back({Row::Header, encore > 1 ? QStringLiteral("Encore %1").arg(encore) : QStringLiteral("Encore")});
        }
        const int num = song.value("num").toInt();
        const QString number = num > 0 ? QStringLiteral("%1. ").arg(num) : QString();
        const QString detail = song.value("detail").toString();
        const QVariantList tracks = song.value("tracks").toList();
        if (tracks.isEmpty()) {
            // Not played: tape, or not in the library.
            const QString why = song.value("tape").toBool() ? QStringLiteral("tape") : QStringLiteral("not in library");
            page.rows.push_back({Row::Note, number + song.value("name").toString() + QStringLiteral(" (") + joined({why, detail}) + ')'});
            continue;
        }
        const int first = song.value("queueIndex").toInt();
        for (int i = 0; i < tracks.size(); ++i) {
            const QVariantMap track = tracks[i].toMap();
            Row row = trackRow(track, joined({track.value("album").toString(), detail}), [play, first, i] { play(first + i); });
            row.title = (i == 0 ? number : QStringLiteral("   ")) + row.title;
            page.rows.push_back(row);
        }
    }
}

Tofm::PagePtr Tofm::setlistPage(const QString &setlistId)
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Setlist");
    std::weak_ptr<Page> weak = page;
    page->loading = true;
    m_core->call(QStringLiteral("setlist"), {{"setlistId", setlistId}}, [this, weak, setlistId](const QVariant &result, const QVariant &error) {
        const PagePtr page = weak.lock();
        if (!page) return;
        page->loading = false;
        if (error.isValid()) {
            page->error = setlistError(error.toMap());
            redraw();
            return;
        }
        const QVariantMap setlist = result.toMap();
        const QVariantMap show = setlist.value("show").toMap();
        page->title = show.value("venue").toString();
        page->subtitle = joined({setlist.value("artistName").toString(), show.value("dayText").toString()});
        page->coverUri = setlist.value("imageUri").toString();
        const int matched = show.value("matched").toInt();
        const int songs = show.value("songs").toInt();
        auto play = [this, setlistId](int index) { playCall(QStringLiteral("setlistQueue"), {{"setlistId", setlistId}, {"startIndex", index}}); };
        if (matched > 0) {
            page->rows.push_back({Row::Action, QStringLiteral("▶ Play"), QStringLiteral("%1 of %2 songs in your library").arg(matched).arg(songs),
                                  {}, {}, [play] { play(0); }});
        }
        const QString place = joined({show.value("place").toString(), show.value("tour").toString()});
        if (!place.isEmpty()) page->rows.push_back({Row::Note, place});
        const QString info = setlist.value("info").toString();
        if (!info.isEmpty()) page->rows.push_back({Row::Note, info});
        if (songs == 0) page->rows.push_back({Row::Note, QStringLiteral("No songs have been added for this show yet.")});
        fillSetlist(*page, setlist.value("songs").toList(), play);
        const QString url = show.value("url").toString();
        page->rows.push_back({Row::Action, QStringLiteral("↗ Source: setlist.fm"), url, {}, {},
                              [this, url] { openUrl(url.isEmpty() ? QStringLiteral("https://www.setlist.fm") : url); }});
        selectFirst(*page);
        redraw();
    });
    return page;
}

Tofm::PagePtr Tofm::tourSetlistPage(const QString &artistId, const QString &artist)
{
    auto page = std::make_shared<Page>();
    page->title = QStringLiteral("Tour Setlist");
    page->subtitle = artist;
    std::weak_ptr<Page> weak = page;
    page->loading = true;
    m_core->call(QStringLiteral("tourSetlist"), {{"artistId", artistId}}, [this, weak, artistId, artist](const QVariant &result, const QVariant &error) {
        const PagePtr page = weak.lock();
        if (!page) return;
        page->loading = false;
        if (error.isValid()) {
            page->error = setlistError(error.toMap());
            redraw();
            return;
        }
        const QVariantMap tour = result.toMap();
        if (tour.isEmpty()) {
            page->error = QStringLiteral("No recent shows with setlists.");
            redraw();
            return;
        }
        if (!tour.value("tour").toString().isEmpty()) page->title = tour.value("tour").toString();
        page->coverUri = tour.value("imageUri").toString();
        const int shows = tour.value("shows").toInt();
        const int matched = tour.value("matched").toInt();
        auto play = [this, artistId](int index) { playCall(QStringLiteral("tourQueue"), {{"artistId", artistId}, {"startIndex", index}}); };
        if (matched > 0) {
            page->rows.push_back({Row::Action, QStringLiteral("▶ Play"),
                                  QStringLiteral("%1 of %2 songs in your library").arg(matched).arg(tour.value("total").toInt()),
                                  {}, {}, [play] { play(0); }});
        }
        page->rows.push_back({Row::Note, shows == 1
            ? QStringLiteral("Typical setlist from 1 show, %1.").arg(tour.value("datesText").toString())
            : QStringLiteral("Typical setlist from %1 shows, %2: songs played at half or more of them, in their usual order.")
                  .arg(shows).arg(tour.value("datesText").toString())});
        fillSetlist(*page, tour.value("songs").toList(), play);
        const QString url = tour.value("url").toString();
        page->rows.push_back({Row::Action, QStringLiteral("↗ Source: setlist.fm"), url, {}, {},
                              [this, url] { openUrl(url.isEmpty() ? QStringLiteral("https://www.setlist.fm") : url); }});
        selectFirst(*page);
        redraw();
    });
    return page;
}

void Tofm::openUrl(const QString &url)
{
    // The desktop's browser; the link stays on screen to copy where there's none.
    if (QProcess::startDetached(QStringLiteral("xdg-open"), {url})) flash(QStringLiteral("Opened in your browser"));
    else flash(QStringLiteral("Couldn't open a browser: ") + url);
}

Tofm::PagePtr Tofm::albumPage(const QVariantMap &album)
{
    auto page = std::make_shared<Page>();
    const QString id = album.value("id").toString();
    page->title = album.value("name").toString();
    page->subtitle = joined({album.value("artist").toString(), album.value("year").toString(), album.value("type").toString()});
    page->coverUri = album.value("coverUri").toString();
    load(page, QStringLiteral("albumDetails"), {{"albumId", id}}, [this, id](Page &page, const QVariant &result) {
        const QVariantMap details = result.toMap();
        const QVariantMap album = details.value("album").toMap();
        const QString artist = album.value("artist").toString();
        page.title = album.value("name").toString();
        page.subtitle = joined({artist, album.value("year").toString(), album.value("type").toString()});
        page.coverUri = album.value("coverUri").toString();
        page.rows.push_back({Row::Action, QStringLiteral("▶ Play"), {}, {}, {},
                             [this, id] { playCall(QStringLiteral("albumQueue"), {{"albumId", id}}); }, {}});
        page.rows.push_back({Row::Action, QStringLiteral("⤮ Shuffle"), {}, {}, {},
                             [this, id] { playCall(QStringLiteral("albumQueue"), {{"albumId", id}}, true); }, {}});
        QStringList etags;
        for (const QVariant &track : details.value("tracks").toList()) etags << track.toMap().value("etag").toString();
        etags.removeAll(QString());
        page.rows.push_back(downloadRow(etags, [this, id] { downloadCall(QStringLiteral("albumQueue"), {{"albumId", id}}); }));
        const QString artistId = details.value("artistId").toString();
        if (!artistId.isEmpty()) {
            page.rows.push_back({Row::Action, QStringLiteral("→ ") + artist, QStringLiteral("the artist"), {}, {},
                                 [this, artistId, artist] { push(artistPage({{"id", artistId}, {"name", artist}})); }, {}});
        }
        const QVariantList tracks = details.value("tracks").toList();
        // A compilation's albums (LIB-18): each plays on its own (the release isn't one to open).
        // named: discs whose title is the album's (or that have none), headed with the album (LIB-18)
        struct Album { int first, last; QString name, year; QList<int> named; };
        QList<Album> albums;
        for (const QVariant &a : details.value("albums").toList()) {
            const QVariantMap m = a.toMap(), release = m.value("album").toMap();
            const int first = m.value("disc").toInt();
            QList<int> named;
            for (const QVariant &d : m.value("namedDiscs").toList()) named.push_back(d.toInt());
            albums.push_back({first, first + m.value("discCount").toInt() - 1,
                              release.value("name").toString(), release.value("year").toString(), named});
        }
        const auto albumOf = [&albums](int disc) -> const Album * {
            for (const Album &a : albums) {
                if (disc >= a.first && disc <= a.last) return &a;
            }
            return nullptr;
        };
        const auto playDiscs = [this, id](int first, int last, int start = 0, bool shuffled = false) {
            playCall(QStringLiteral("discsQueue"), {{"albumId", id}, {"firstDisc", first}, {"lastDisc", last}, {"startIndex", start}}, shuffled);
        };
        const auto enqueueDiscs = [this, id](int first, int last) {
            m_core->call("discsQueue", {{"albumId", id}, {"firstDisc", first}, {"lastDisc", last}},
                         [this](const QVariant &queue, const QVariant &) {
                const QVariantList items = queue.toMap().value("items").toList();
                if (items.isEmpty()) return flash(QStringLiteral("Couldn't add that"));
                m_player->enqueue(items, true);
                flash(QStringLiteral("Added to the queue"));
            });
        };
        // Enter opens the album's own page; a adds it to the queue.
        if (!albums.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Albums")});
        for (const Album &a : albums) {
            Row row;
            row.title = a.name;
            row.right = a.year;
            const int first = a.first;
            const QString title = page.title;
            row.activate = [this, id, first, title] { push(compilationAlbumPage(id, first, title)); };
            row.enqueue = [enqueueDiscs, a](bool) { enqueueDiscs(a.first, a.last); };
            page.rows.push_back(row);
        }
        const bool discs = details.value("discCount").toInt() > 1;
        int disc = 0;
        int discStart = 0;
        if (!discs) page.rows.push_back({Row::Header, QStringLiteral("Tracks")});
        for (int i = 0; i < tracks.size(); ++i) {
            const QVariantMap track = tracks[i].toMap();
            const Album *album = albumOf(track.value("discNum").toInt());
            if (discs && track.value("discNum").toInt() != disc) {
                disc = track.value("discNum").toInt();
                if (!album || album->first == disc) discStart = i;
                const QString title = track.value("discTitle").toString();
                const bool named = album && album->named.contains(disc);
                const int count = album ? album->last - album->first + 1 : 0;
                const QString of = count > 1 ? QStringLiteral("disc %1 of %2").arg(disc - album->first + 1).arg(count) : QString();
                QString heading = title.isEmpty() ? QStringLiteral("Disc %1").arg(disc)
                                                  : QStringLiteral("Disc %1: %2").arg(QString::number(disc), title);
                // The heading carries the album: "Disc 2: Desperado · 1973", no line of its own.
                if (named) {
                    heading = joined({QStringLiteral("Disc %1: %2").arg(QString::number(disc), title.isEmpty() ? album->name : title),
                                      count > 1 ? of : album->year});
                }
                page.rows.push_back({Row::Header, heading});
                if (album) {
                    const QString name = joined({album->name, album->year});
                    if (album->first == disc) {
                        const Album a = *album;
                        Row play{Row::Action, named ? QStringLiteral("▶ Play album") : QStringLiteral("▶ Play ") + name,
                                 named ? QString() : of, {}, {}, [playDiscs, a] { playDiscs(a.first, a.last); }, {}};
                        play.enqueue = [enqueueDiscs, a](bool) { enqueueDiscs(a.first, a.last); };
                        page.rows.push_back(play);
                        page.rows.push_back({Row::Action, named ? QStringLiteral("⤮ Shuffle album") : QStringLiteral("⤮ Shuffle ") + album->name,
                                             {}, {}, {}, [playDiscs, a] { playDiscs(a.first, a.last, 0, true); }, {}});
                    } else if (!named) {
                        page.rows.push_back({Row::Note, joined({name, of})});
                    }
                }
                // Each disc plays on its own, unless it's a whole one-disc album.
                if (!albums.isEmpty() && (!album || album->last > album->first)) {
                    page.rows.push_back({Row::Action, QStringLiteral("▶ Play disc %1").arg(disc), {}, {}, {},
                                         [playDiscs, disc] { playDiscs(disc, disc); }, {}});
                }
            }
            const QString by = track.value("artist").toString();
            // In a compilation a track plays on to the end of its album (or disc), not into the next.
            const int first = album ? album->first : disc, last = album ? album->last : disc, start = i - discStart;
            Row row = trackRow(track, by != artist ? by : QString(), albums.isEmpty()
                ? std::function<void()>([this, id, i] { playCall(QStringLiteral("albumQueue"), {{"albumId", id}, {"startIndex", i}}); })
                : std::function<void()>([playDiscs, first, last, start] { playDiscs(first, last, start); }));
            row.title = QStringLiteral("%1  %2").arg(track.value("trackNum").toInt(), 2).arg(row.title);
            page.rows.push_back(row);
        }
        const QVariantList similar = details.value("similar").toList();
        if (!similar.isEmpty()) page.rows.push_back({Row::Header, QStringLiteral("Similar albums")});
        for (const QVariant &other : similar) page.rows.push_back(albumRow(other.toMap(), true));
    });
    return page;
}

Tofm::PagePtr Tofm::compilationAlbumPage(const QString &id, int disc, const QString &compilation)
{
    // One album within a compilation (LIB-18), made from the compilation's discs: the matched
    // release usually isn't in the library. Its download is a group of its own.
    auto page = std::make_shared<Page>();
    page->subtitle = QStringLiteral("From ") + compilation;
    load(page, QStringLiteral("albumDetails"), {{"albumId", id}}, [this, id, disc](Page &page, const QVariant &result) {
        const QVariantMap details = result.toMap();
        const QVariantMap compilation = details.value("album").toMap();
        QVariantMap found;
        for (const QVariant &a : details.value("albums").toList()) {
            if (a.toMap().value("disc").toInt() == disc) found = a.toMap();
        }
        if (found.isEmpty()) {
            page.rows.push_back({Row::Note, QStringLiteral("This album isn't in the compilation any more.")});
            return;
        }
        const QVariantMap album = found.value("album").toMap();
        const int count = found.value("discCount").toInt();
        const int last = disc + count - 1;
        QList<int> named;
        for (const QVariant &d : found.value("namedDiscs").toList()) named.push_back(d.toInt());
        const QString name = album.value("name").toString();
        const QString artist = compilation.value("artist").toString();
        page.title = name;
        page.subtitle = joined({artist, album.value("year").toString(), QStringLiteral("from ") + compilation.value("name").toString()});
        page.coverUri = album.value("coverUri").toString();
        const QVariantMap args{{"albumId", id}, {"firstDisc", disc}, {"lastDisc", last}, {"title", name}};
        page.rows.push_back({Row::Action, QStringLiteral("▶ Play"), {}, {}, {},
                             [this, args] { playCall(QStringLiteral("discsQueue"), args); }, {}});
        page.rows.push_back({Row::Action, QStringLiteral("⤮ Shuffle"), {}, {}, {},
                             [this, args] { playCall(QStringLiteral("discsQueue"), args, true); }, {}});
        Row add{Row::Action, QStringLiteral("+ Add to the queue")};
        add.activate = [this, args] {
            m_core->call("discsQueue", args, [this](const QVariant &queue, const QVariant &) {
                const QVariantList items = queue.toMap().value("items").toList();
                if (items.isEmpty()) return flash(QStringLiteral("Couldn't add that"));
                m_player->enqueue(items, true);
                flash(QStringLiteral("Added to the queue"));
            });
        };
        page.rows.push_back(add);
        QVariantList tracks;
        QStringList etags;
        for (const QVariant &t : details.value("tracks").toList()) {
            const int d = t.toMap().value("discNum").toInt();
            if (d < disc || d > last) continue;
            tracks.push_back(t);
            etags << t.toMap().value("etag").toString();
        }
        etags.removeAll(QString());
        // A group of its own, apart from the compilation's: <album id>/discs/<first>-<last>.
        const QString group = QStringLiteral("%1/discs/%2-%3").arg(id).arg(disc).arg(last);
        page.rows.push_back(downloadRow(etags, [this, args, group] { downloadCall(QStringLiteral("discsQueue"), args, -1, group); }));
        const QString artistId = details.value("artistId").toString();
        if (!artistId.isEmpty()) {
            page.rows.push_back({Row::Action, QStringLiteral("→ ") + artist, QStringLiteral("the artist"), {}, {},
                                 [this, artistId, artist] { push(artistPage({{"id", artistId}, {"name", artist}})); }, {}});
        }
        if (count < 2) page.rows.push_back({Row::Header, QStringLiteral("Tracks")});
        int current = 0;
        for (int i = 0; i < tracks.size(); ++i) {
            const QVariantMap track = tracks[i].toMap();
            const int d = track.value("discNum").toInt();
            // An album of several discs heads each: "Disc 2 of 2", with the disc's own title
            // unless it's the album's.
            if (count > 1 && d != current) {
                current = d;
                QString heading = QStringLiteral("Disc %1 of %2").arg(d - disc + 1).arg(count);
                const QString title = track.value("discTitle").toString();
                if (!named.contains(d) && !title.isEmpty()) heading += QStringLiteral(": ") + title;
                page.rows.push_back({Row::Header, heading});
            }
            const QString by = track.value("artist").toString();
            QVariantMap from = args;
            from.insert("startIndex", i);
            Row row = trackRow(track, by != artist ? by : QString(),
                               std::function<void()>([this, from] { playCall(QStringLiteral("discsQueue"), from); }));
            row.title = QStringLiteral("%1  %2").arg(track.value("trackNum").toInt(), 2).arg(row.title);
            page.rows.push_back(row);
        }
    });
    return page;
}

Tofm::Row Tofm::albumRow(const QVariantMap &album, bool showArtist)
{
    Row row;
    row.title = album.value("name").toString();
    row.detail = showArtist ? album.value("artist").toString() : QString();
    row.right = album.value("year").toString();
    row.activate = [this, album] { push(albumPage(album)); };
    return row;
}

Tofm::Row Tofm::artistRow(const QVariantMap &artist)
{
    Row row;
    row.title = artist.value("name").toString();
    row.detail = artist.value("genre").toString();
    row.activate = [this, artist] { push(artistPage(artist)); };
    return row;
}

Tofm::Row Tofm::trackRow(const QVariantMap &track, const QString &detail, std::function<void()> play)
{
    Row row;
    row.title = track.value("title").toString();
    row.detail = detail;
    row.etag = track.value("etag").toString();
    row.activate = std::move(play);
    const QString id = track.value("id").toString();
    row.trackId = id;
    row.enqueue = [this, id](bool last) { enqueueTrack(id, last); };
    return row;
}

void Tofm::playCall(const QString &call, const QVariantMap &args, bool shuffled)
{
    m_core->call(call, args, [this, shuffled](const QVariant &queue, const QVariant &error) {
        if (!error.isValid() && !queue.toMap().value("items").toList().isEmpty()) {
            m_player->play(queue.toMap(), shuffled);
        } else if (error.toMap().value("kind").toString() != "network") {
            flash(QStringLiteral("Can't play that"));
        }
    });
}

void Tofm::enqueueTrack(const QString &trackId, bool last)
{
    // The track alone, from its play queue (which goes on with similar tracks).
    m_core->call("trackQueue", {{"trackId", trackId}}, [this, last](const QVariant &queue, const QVariant &) {
        const QVariantList items = queue.toMap().value("items").toList();
        if (items.isEmpty()) return flash(QStringLiteral("Couldn't add that"));
        m_player->enqueue({items.first()}, last);
        flash(last ? QStringLiteral("Added to the queue") : QStringLiteral("Playing next"));
    });
}

void Tofm::toggleFavorite(const QString &etag)
{
    if (etag.isEmpty()) return;
    const bool favorite = m_core->favoriteTracks().contains(etag);
    m_core->call("setTrackFavorite", {{"etag", etag}, {"favorite", !favorite}});
    flash(favorite ? QStringLiteral("Removed from favorites") : QStringLiteral("Added to favorites"));
}

// ---- Drawing ----

int Tofm::pageHeight() const
{
    // Top bar, page title and subtitle, separator, Now Playing bar (3), key hints.
    return std::max(3, rows() - 9 + (barHidden() ? 4 : 0));
}

Element Tofm::renderBrowse()
{
    Element content;
    if (m_help) content = renderHelp();
    else if (m_nowPlaying) content = renderNowPlaying(pageHeight() + 2);
    else if (Page *page = currentPage()) content = renderPage(*page, pageHeight());
    else content = text("");

    // A live station can't be skipped, sought or repeated; it can be rejoined.
    Elements hints = m_player->liveRadio()
        ? Elements{keyHint("⏎", "open/play"), keyHint("/", "find"), keyHint("␣", "pause"), keyHint("L", "jump to live"),
                   keyHint("a/n", "queue"), keyHint("f", "♥"), keyHint("p", "playing"), keyHint("?", "help"), keyHint("q", "quit")}
        : Elements{keyHint("⏎", "open/play"), keyHint("/", "find"), keyHint("␣", "pause"), keyHint("<>", "skip"),
                   keyHint("[]", "seek"), keyHint("a/n", "queue"), keyHint("f", "♥"), keyHint("r", "repeat"),
                   keyHint("p", "playing"), keyHint("?", "help"), keyHint("q", "quit")};

    return vbox({
        hbox({renderSidebar() | size(WIDTH, EQUAL, SidebarWidth), separator(), content | flex}) | flex,
        barHidden() ? text("") | size(HEIGHT, EQUAL, 0) : separator(),
        barHidden() ? text("") | size(HEIGHT, EQUAL, 0) : renderBar(),
        m_prompt ? renderPrompt() : hbox(hints) | dim,
    });
}

Element Tofm::renderSidebar()
{
    Elements items;
    Section previous = Section::Recent;
    for (Section section : sections()) {
        // Gaps between the groups: history and search, music, podcasts and video.
        if ((section == Section::RecentlyAdded && previous != section) || (section == Section::Podcasts)
            || (section == Section::Movies && previous != Section::Podcasts) || section == Section::Downloads)
            items.push_back(text(""));
        Element item = text(std::string(" ") + sectionName(int(section)));
        if (section == m_section && !m_nowPlaying) item = item | bold | (m_sidebarFocused ? inverted : color(Color::Cyan));
        items.push_back(item);
        previous = section;
    }
    items.push_back(text(""));
    Element nowPlaying = text(" Now Playing");
    if (m_nowPlaying) nowPlaying = nowPlaying | bold | (m_sidebarFocused ? inverted : color(Color::Cyan));
    items.push_back(m_player->hasQueue() ? nowPlaying : nowPlaying | dim);
    if (m_video.process) items.push_back(text(" ▶ video open") | color(Color::Green));
    return vbox(items);
}

Element Tofm::renderPage(const Page &page, int height)
{
    // An album's or artist's cover beside its title; the rows below get less room.
    if (!page.coverUri.isEmpty() && art() != Art::Off && height > 14) {
        // About 40% of the page's height, at least 6 rows, so it grows with the window.
        const int CoverRows = std::clamp(height * 2 / 5, 6, 18);
        Page rest = page;
        rest.coverUri.clear();
        rest.title.clear();
        rest.subtitle.clear();
        Element list = renderPage(rest, height - CoverRows + 1);
        // The copy's scroll is the one that counts.
        const_cast<Page &>(page).scroll = rest.scroll;
        Element head = hbox({text(" "), m_cover->render(page.coverUri, CoverRows), text(" "),
                             vbox({text(str(page.title)) | bold, text(str(page.subtitle)) | dim, filler()}) | flex});
        return vbox({head, list});
    }
    Elements lines;
    if (!page.title.isEmpty() || !page.subtitle.isEmpty() || page.search || page.filtering || !page.filter.isEmpty())
        lines.push_back(hbox({text(" " + str(page.title)) | bold, filler()}));
    Element subtitle = text(" " + str(page.subtitle)) | dim;
    if (page.search) {
        subtitle = hbox({text(" Search: ") | bold, text(str(page.filter)), page.filtering ? text("▏") | blink : text(""),
                         text(page.filtering ? "   Enter: search · Esc: done" : "   / or s: new search") | dim});
    } else if (page.filtering || !page.filter.isEmpty()) {
        subtitle = hbox({text(" / ") | bold, text(str(page.filter)), page.filtering ? text("▏") | blink : text(""),
                         text(page.filtering ? "   Enter: done · Esc: clear" : "   Esc: clear") | dim});
    }
    lines.push_back(subtitle);

    if (page.loading) {
        lines.push_back(text(" Loading…") | dim);
        return vbox(lines);
    }
    if (!page.error.isEmpty() && page.rows.empty()) {
        lines.push_back(text(" " + str(page.error)) | dim);
        return vbox(lines);
    }

    const std::vector<int> shown = page.visibleRows();
    if (shown.empty()) lines.push_back(text(" Nothing matches.") | dim);
    // Keep the selection in view (a const page draws; scrolling is remembered on the page).
    auto &scroll = const_cast<Page &>(page).scroll;
    if (page.selected < scroll) scroll = page.selected;
    if (page.selected >= scroll + height) scroll = page.selected - height + 1;
    scroll = std::clamp(scroll, 0, std::max(0, int(shown.size()) - height));

    const QStringList favorites = m_core->favoriteTracks();
    // The track playing (paused too), by ETag as its URL differs by queue (PLAY-13): ♪ before
    // it and its title in green. Streams and live radio have none, so mark nothing.
    const QString playingEtag = m_player->current().value("etag").toString();
    auto width = [](const QString &text) { return text.isEmpty() ? 0 : string_width(str(text)); };
    // An artist's ♥ row says what the shared favorite artists say now.
    const QStringList favoriteArtists = m_core->favoriteArtists();
    auto shownTitle = [&favoriteArtists](const Row &row) {
        if (row.favoriteArtist.isEmpty()) return row.title;
        return favoriteArtists.contains(row.favoriteArtist) ? QStringLiteral("♥ Favorite artist") : QStringLiteral("♡ Add to favorites");
    };
    auto trimmedEnd = [](QString text) {
        while (text.endsWith(' ')) text.chop(1);
        return text;
    };
    auto cut = [width](const QString &text, int room) {
        if (width(text) <= room) return text;
        if (room <= 1) return QString();
        QString kept = text;
        while (!kept.isEmpty() && width(kept) > room - 1) kept.chop(1);
        while (kept.endsWith(' ')) kept.chop(1);
        return kept + QStringLiteral("…");
    };
    // Secondary text gets at most this much, so one long description doesn't set the layout.
    constexpr int DetailMax = 48;
    // Each row: a 3-column heart, the title, 2 spaces, the detail, then the right column and the
    // download mark. The right column sits just after the widest row (up to the page's width), so
    // on a wide terminal the times stay near what they belong to.
    struct Fitted {
        QString right, mark;
    };
    auto fitted = [&](const Row &row) {
        const QString mark = downloadMark(row.etag);
        return Fitted{row.right.isEmpty() ? QString() : "  " + row.right + " ",
                      mark.isEmpty() ? QString() : (row.right.isEmpty() ? "  " : "") + mark + " "};
    };
    const int pageWidth = std::max(20, columns() - SidebarWidth - 1);
    int listWidth = 0;
    for (int index : shown) {
        const Row &row = page.rows[index];
        if (!selectable(row)) continue;
        const Fitted f = fitted(row);
        const int detail = row.detail.trimmed().isEmpty() ? 0 : 2 + std::min(DetailMax, width(row.detail.trimmed()));
        listWidth = std::max(listWidth, 3 + width(trimmedEnd(shownTitle(row))) + detail + width(f.right) + width(f.mark) + 1);
    }
    listWidth = std::min(pageWidth, listWidth);

    for (int i = scroll; i < std::min(int(shown.size()), scroll + height); ++i) {
        const Row &row = page.rows[shown[i]];
        const bool selected = i == page.selected && !m_sidebarFocused;
        Element line;
        if (row.kind == Row::Header) {
            line = text(" " + str(row.title)) | bold | color(Color::Yellow);
        } else if (row.kind == Row::Note) {
            line = text("   " + str(row.title)) | dim;
        } else {
            const bool playing = !row.etag.isEmpty() && row.etag == playingEtag;
            const std::string heart = favorites.contains(row.etag) && !row.etag.isEmpty() ? "♥ " : "  ";
            Element heartText = text(heart) | size(WIDTH, EQUAL, 2);
            if (heart != "  ") heartText = heartText | color(Color::Red); // else selecting the row would show a red block
            Element playMark = playing ? text("♪") | color(Color::Green) : text(" ");
            Element heartMark = hbox({playMark | size(WIDTH, EQUAL, 1), heartText}) | size(WIDTH, EQUAL, 3);
            // Fitted by hand: the marks always show, the title gets what's left, the detail the rest.
            const Fitted f = fitted(row);
            const int room = std::max(10, listWidth - 3 - width(f.right) - width(f.mark) - 1);
            const QString titleText = cut(trimmedEnd(shownTitle(row)), room);
            const int detailRoom = std::min(DetailMax, room - width(titleText) - 2);
            const QString detail0 = row.detail.trimmed();
            const QString detailText = detail0.isEmpty() || detailRoom < 4 ? QString() : cut(detail0, detailRoom);
            Element title = text(str(titleText));
            title = row.kind == Row::Action ? title | color(Color::Cyan) : title | bold;
            if (playing) title = title | color(Color::Green);
            Element detail = detailText.isEmpty() ? text("") : text("  " + str(detailText)) | dim;
            Element right = text(str(f.right)) | dim;
            line = hbox({hbox({heartMark, title, detail, filler(), right,
                               text(str(f.mark)) | color(f.mark.contains("✗") ? Color::Red : Color::Green)})
                             | size(WIDTH, EQUAL, listWidth),
                         filler()});
        }
        if (selected) line = line | inverted;
        lines.push_back(line);
    }
    return vbox(lines);
}

// ---- Keys ----

bool Tofm::onBrowseEvent(const Event &event)
{
    if (m_prompt) return onPromptEvent(event);
    Page *page = currentPage();
    // Typing a filter takes every key.
    if (page && page->filtering && !m_nowPlaying) return onPageEvent(*page, event);
    if (onPlayerKey(event)) return true;
    if (event == Event::Character('q')) {
        quit();
        return true;
    }
    if (event == Event::Character('S')) {
        ask({QStringLiteral("Sign out of %1?").arg(m_core->endpoint()), {}, false, true,
             [this](const QString &) { m_core->call("signOut"); }});
        return true;
    }
    if (event == Event::Character('?')) {
        m_help = !m_help;
        redraw();
        return true;
    }
    if (m_help) {
        if (event == Event::Escape || event == Event::Character('q') || event == Event::ArrowLeft) m_help = false;
        redraw();
        return true;
    }
    if (m_sidebarFocused) {
        // The sections, then Now Playing.
        const std::vector<Section> shown = sections();
        auto at = std::find(shown.begin(), shown.end(), m_section);
        const int nowPlaying = int(shown.size());
        int index = m_nowPlaying ? nowPlaying : at == shown.end() ? 0 : int(at - shown.begin());
        const int before = index;
        if (event == Event::ArrowUp || event == Event::Character('k')) index = std::max(0, index - 1);
        else if (event == Event::ArrowDown || event == Event::Character('j')) index = std::min(nowPlaying, index + 1);
        else if (event == Event::ArrowRight || event == Event::Character('l') || event == Event::Return || event == Event::Tab)
            m_sidebarFocused = false;
        if (index != before) {
            m_nowPlaying = index == nowPlaying;
            if (m_nowPlaying) m_queueSelected = std::max(0, m_player->index());
            else showSection(shown[index]);
        }
        // Search starts typing straight away.
        if (!m_sidebarFocused && !m_nowPlaying && m_section == Section::Search && page && page->rows.empty()) page->filtering = true;
        redraw();
        return true;
    }
    if (event == Event::Tab) {
        m_sidebarFocused = true;
        redraw();
        return true;
    }
    if (m_nowPlaying) return onNowPlayingEvent(event);
    return page ? onPageEvent(*page, event) : true;
}

bool Tofm::onPageEvent(Page &page, const Event &event)
{
    if (page.filtering && page.search) {
        if (event == Event::Return) {
            page.filtering = false;
            if (!page.filter.trimmed().isEmpty()) page.search(page.filter.trimmed());
        } else if (event == Event::Escape) {
            page.filtering = false;
        } else if (event == Event::Backspace) {
            page.filter.chop(1);
        } else if (event.is_character()) {
            page.filter += QString::fromStdString(event.character());
        }
        redraw();
        return true;
    }
    if (page.filtering) {
        if (event == Event::Return) {
            page.filtering = false;
        } else if (event == Event::Escape) {
            page.filtering = false;
            page.filter.clear();
            selectFirst(page);
        } else if (event == Event::Backspace) {
            page.filter.chop(1);
            selectFirst(page);
        } else if (event == Event::ArrowDown || event == Event::ArrowUp) {
            moveSelection(page, event == Event::ArrowDown ? 1 : -1);
        } else if (event.is_character()) {
            page.filter += QString::fromStdString(event.character());
            selectFirst(page);
        }
        redraw();
        return true;
    }

    const std::vector<int> shown = page.visibleRows();
    const Row *row = shown.empty() || page.selected >= int(shown.size()) ? nullptr : &page.rows[shown[page.selected]];
    const int height = pageHeight();
    if (event == Event::ArrowDown || event == Event::Character('j')) moveSelection(page, 1);
    else if (event == Event::ArrowUp || event == Event::Character('k')) moveSelection(page, -1);
    else if (event == Event::PageDown) moveSelection(page, height - 1);
    else if (event == Event::PageUp) moveSelection(page, -(height - 1));
    else if (event == Event::Home || event == Event::Character('g')) moveSelection(page, -int(shown.size()));
    else if (event == Event::End || event == Event::Character('G')) moveSelection(page, int(shown.size()));
    else if (wheel(event)) moveSelection(page, 3 * wheel(event));
    else if (row && row->open && (event == Event::ArrowRight || event == Event::Character('l'))) {
        row->open();
    } else if (event == Event::Return || event == Event::ArrowRight || event == Event::Character('l')) {
        if (row && row->activate) row->activate();
    } else if (event == Event::ArrowLeft || event == Event::Character('h') || event == Event::Backspace) {
        back();
    } else if (event == Event::Escape) {
        if (!page.filter.isEmpty() && !page.search) {
            page.filter.clear();
            selectFirst(page);
        } else {
            back();
        }
    } else if (event == Event::Character('/') || (page.search && event == Event::Character('s'))) {
        page.filtering = true;
    } else if (event == Event::Character('a') || event == Event::Character('n')) {
        if (row && row->enqueue) row->enqueue(event == Event::Character('a'));
    } else if (event == Event::Character('f')) {
        if (row && row->enqueue) toggleFavorite(row->etag); // tracks only

    } else if (event == Event::Character('+')) {
        if (row && !row->trackId.isEmpty()) addToPlaylist(row->trackId, row->title.trimmed());
    } else if (event == Event::Character('D') || event == Event::Delete) {
        if (row && row->remove) row->remove();
    } else if (event == Event::Character('m')) {
        if (row && row->mark) row->mark();
    } else if (event == Event::Character('d')) {
        if (row && row->download) row->download();
    } else if (event == Event::Character('x')) {
        if (row && !downloadMark(row->etag).isEmpty()) removeDownloads({row->etag}, row->title);
    } else if (event == Event::Character('R')) {
        if (row && downloadMark(row->etag) == "✗") {
            m_core->call("retryDownload", {{"etag", row->etag}});
            flash(QStringLiteral("Trying again"));
        }
    } else {
        return false;
    }
    redraw();
    return true;
}

bool Tofm::barHidden() const
{
    // A station's page, while that station is the one playing: its page shows what's on, and
    // the bar would only say it again (RADIO-14).
    if (m_help || m_nowPlaying) return false;
    const Page *page = m_stack.empty() ? nullptr : m_stack.back().get();
    if (!page || page->station.isEmpty()) return false;
    const QString id = page->station.value("station").toMap().value("id").toString();
    return !id.isEmpty() && m_player->current().value("live").toMap().value("stationId").toString() == id;
}
