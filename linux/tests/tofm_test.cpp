// tofm's screens rendered off-screen (FTXUI's Screen) and compared as text, and its plain
// helpers. No server: the shared core isn't started, so the screens show what they're given.

#include "CoverCells.h"
#include "Player.h"
#include <QEventLoop>
#include <QTimer>
#include "Requests.h"
#include "TakeoutCore.h"
#include "Text.h"
#include "Tofm.h"

#include <QCoreApplication>
#include <array>
#include <clocale>
#include <cstdio>
#include <ftxui/dom/elements.hpp>
#include <ftxui/screen/screen.hpp>
#include <string>
#include <vector>

using namespace ftxui;

namespace {
int failures = 0;

#define CHECK(condition) \
    do { \
        if (!(condition)) { \
            std::fprintf(stderr, "%s:%d: CHECK failed: %s\n", __FILE__, __LINE__, #condition); \
            ++failures; \
        } \
    } while (false)

/** [element] drawn [width] × [height], as lines of text (styles dropped, ends trimmed). */
std::vector<std::string> lines(const Element &element, int width, int height)
{
    Screen screen(width, height);
    Render(screen, element);
    std::vector<std::string> out;
    for (int y = 0; y < height; ++y) {
        std::string line;
        for (int x = 0; x < width; ++x) {
            // FTXUI 6 leaves cells nothing drew empty; a terminal shows them as spaces.
            const std::string &c = screen.PixelAt(x, y).character;
            line += c.empty() ? " " : c;
        }
        while (!line.empty() && line.back() == ' ') line.pop_back();
        out.push_back(line);
    }
    return out;
}

void checkLines(const std::vector<std::string> &got, const std::vector<std::string> &want, int line)
{
    if (got == want) return;
    std::fprintf(stderr, "tofm_test.cpp:%d: the screen differs. Got:\n", line);
    for (const std::string &l : got) std::fprintf(stderr, "  |%s|\n", l.c_str());
    std::fprintf(stderr, "Wanted:\n");
    for (const std::string &l : want) std::fprintf(stderr, "  |%s|\n", l.c_str());
    ++failures;
}

bool contains(const std::vector<std::string> &got, const std::string &text)
{
    for (const std::string &line : got)
        if (line.find(text) != std::string::npos) return true;
    return false;
}
}

class TofmTest
{
public:
    explicit TofmTest(Tofm &tofm)
        : t(tofm)
    {
        t.m_size = {80, 24};
    }

    /** A page with a heading, actions, items (detail, right column, a long title) and a note. */
    Element page(int height, int selected)
    {
        Tofm::Page p;
        p.title = QStringLiteral("At War With the Mystics");
        p.subtitle = QStringLiteral("The Flaming Lips · 2006 · Album");
        p.rows.push_back({Tofm::Row::Action, QStringLiteral("▶ Play")});
        p.rows.push_back({Tofm::Row::Header, QStringLiteral("Tracks")});
        p.rows.push_back({Tofm::Row::Item, QStringLiteral(" 1  Free Radicals"), QStringLiteral("The Flaming Lips"), QStringLiteral("3:41")});
        p.rows.push_back({Tofm::Row::Item, QStringLiteral(" 2  My Cosmic Autumn Rebellion (The Inner Life as Blazing Shield of Defiance)"),
                          QStringLiteral("The Flaming Lips")});
        p.rows.push_back({Tofm::Row::Note, QStringLiteral("A note, not selectable.")});
        p.selected = selected;
        return t.renderPage(p, height);
    }

    /** Items [rows] (title, detail, right) on a terminal [columns] wide. */
    Element items(const std::vector<std::array<QString, 3>> &rows, int columns)
    {
        t.m_size = {columns, 24};
        Tofm::Page p;
        for (const auto &[title, detail, right] : rows) p.rows.push_back({Tofm::Row::Item, title, detail, right});
        p.selected = int(rows.size()); // none
        Element shown = t.renderPage(p, int(rows.size()));
        t.m_size = {80, 24};
        return shown;
    }

    /** The visible rows of a page filtered by [filter] (headings and actions drop out). */
    std::vector<QString> filtered(const QString &filter)
    {
        Tofm::Page p;
        p.rows.push_back({Tofm::Row::Header, QStringLiteral("Artists")});
        p.rows.push_back({Tofm::Row::Item, QStringLiteral("Beck"), QStringLiteral("alternative rock")});
        p.rows.push_back({Tofm::Row::Item, QStringLiteral("The Flaming Lips"), QStringLiteral("alternative rock")});
        p.rows.push_back({Tofm::Row::Item, QStringLiteral("Pavement"), QStringLiteral("indie rock")});
        p.filter = filter;
        std::vector<QString> titles;
        for (int i : p.visibleRows()) titles.push_back(p.rows[i].title);
        return titles;
    }

    Element code(const QString &code, int seconds, bool expired)
    {
        t.m_code = code;
        t.m_link = QStringLiteral("https://takeout.example/link");
        t.m_expiresAt = QDateTime::currentDateTimeUtc().addSecs(seconds);
        t.m_expired = expired;
        return t.renderCode();
    }

    Element help() { return t.renderHelp(); }

    std::vector<QString> settingsRows()
    {
        std::vector<QString> titles;
        // kept while looping: a temporary's rows would be freed first
        const auto page = t.settingsPage();
        for (const auto &row : page->rows) titles.push_back(row.title);
        return titles;
    }

    /** What the shared core would report for watch [name]. */
    void feed(const char *name, const QVariant &value) { t.m_core->updated(name, value); }

    /** The Downloads page's rows: "title | detail". */
    std::vector<QString> downloadsRows()
    {
        std::vector<QString> rows;
        const auto page = t.downloadsPage();
        for (const auto &row : page->rows) rows.push_back(row.title + " | " + row.detail);
        return rows;
    }

    /** The title as shown [elapsedMs] after the scrolling started. */
    QString marquee(const QString &text, int width, qint64 elapsedMs)
    {
        t.m_marqueeStart = QDateTime::currentDateTimeUtc().addMSecs(-elapsedMs);
        return t.marquee(text, width);
    }

    /** Whether drawing [text] in [width] needs the marquee's ticker (only a title that scrolls). */
    bool scrolls(const QString &text, int width)
    {
        t.m_marqueeScrolling = false;
        t.marquee(text, width);
        return t.m_marqueeScrolling;
    }

    Element bar() { return t.renderBar(); }

    /** The Recently Played page's rows: "title | detail". */
    std::vector<QString> recentRows()
    {
        std::vector<QString> rows;
        const auto page = t.recentPage();
        for (const auto &row : page->rows) rows.push_back(row.title + " | " + row.detail);
        return rows;
    }

    /** An artist's ♥ row, drawn as the shared favorite artists say. */
    Element favoriteArtistRow(const QString &arid)
    {
        Tofm::Page p;
        Tofm::Row row{Tofm::Row::Action};
        row.favoriteArtist = arid;
        p.rows.push_back(row);
        return t.renderPage(p, 1);
    }

private:
    Tofm &t;
};

int main(int argc, char *argv[])
{
    QCoreApplication app(argc, argv);
    QCoreApplication::setApplicationVersion(QStringLiteral("9.9"));
    // libmpv (the Player) needs C number formatting, as tofm's main() sets.
    std::setlocale(LC_NUMERIC, "C");

    // ---- Plain helpers ----
    CHECK(clock(0) == "0:00");
    CHECK(clock(75) == "1:15");
    CHECK(clock(3725) == "1:02:05");
    CHECK(clock(-5) == "0:00");

    auto play = [](const QStringList &args) {
        const auto request = requests::parse(args);
        return request ? request->kind + "|" + request->words : QStringLiteral("none");
    };
    CHECK(play({"artist", "Beck"}) == "artist|Beck");
    CHECK(play({"radio", "Beck"}) == "radio|Beck");
    CHECK(play({"album", "Yoshimi", "Battles", "the", "Pink", "Robots"}) == "album|Yoshimi Battles the Pink Robots");
    CHECK(play({"song", "Loser"}) == "song|Loser");
    CHECK(play({"track", "Loser"}) == "song|Loser");
    CHECK(play({"odelay"}) == "|odelay");
    CHECK(play({"guitar:jack"}) == "|guitar:jack");
    CHECK(play({"artist"}) == "|artist"); // a kind alone is just a word
    CHECK(play({}) == "none");

    // A 4×4 all-red picture: every cell red, as foreground or background.
    {
        std::vector<uint8_t> red(4 * 4 * 4);
        for (size_t i = 0; i < red.size(); i += 4) red[i] = 255, red[i + 1] = 0, red[i + 2] = 0, red[i + 3] = 255;
        const std::vector<CoverCell> cells = coverCells(red.data(), 4, 4, 16, 3, 2, 8, 16);
        CHECK(cells.size() == 6);
        for (const CoverCell &cell : cells) {
            const int shown = cell.glyph == " " ? cell.bg : (cell.fg >= 0 ? cell.fg : cell.bg);
            CHECK(shown >= 0 && ((shown >> 16) & 0xff) > 200 && ((shown >> 8) & 0xff) < 50 && (shown & 0xff) < 50);
        }
    }

    // ---- Screens ----
    TakeoutCore core; // not started: no server, no data
    Player player(&core, QStringLiteral("tofm-test"), QStringLiteral("tofm-test"));
    Tofm tofm(&core, &player);
    TofmTest test(tofm);

    // Item 2 selected: the long title is cut with "…" and its detail gives way; the
    // heading and note show as text.
    checkLines(lines(test.page(8, 2), 61, 9), {
        " At War With the Mystics",
        " The Flaming Lips · 2006 · Album",
        "   ▶ Play",
        " Tracks",
        "    1  Free Radicals  The Flaming Lips                  3:41",
        "    2  My Cosmic Autumn Rebellion (The Inner Life as Blazin…",
        "   A note, not selectable.",
        "",
        "",
    }, __LINE__);

    // Recently Played's secondary text: a long artist list shortened, streams and podcasts named.
    CHECK(recentDetail("ZIRP!", "DIIV", 11, false, false) == "DIIV · 11 tracks");
    CHECK(recentDetail("Loser", "", 2, false, false) == "2 tracks");
    CHECK(recentDetail("Favorite Tracks", "A Perfect Circle • Beck • Gary Numan • Tool", 52, false, false)
          == "A Perfect Circle, Beck + 2 more · 52 tracks");
    CHECK(recentDetail("Mix", "Beck • Tool", 1, false, false) == "Beck, Tool · 1 track");
    CHECK(recentDetail("BAGeL Radio", "BAGeL Radio", 1, false, true) == "radio");
    CHECK(recentDetail("Groove Salad", "SomaFM", 1, false, true) == "SomaFM · radio");
    CHECK(recentDetail("NPR Music", "", 52, true, false) == "52 episodes");

    // On a wide terminal the right column follows the widest row, not the screen's edge; a
    // long detail is cut.
    checkLines(lines(test.items({{{"ZIRP!", "DIIV · 11 tracks", "2d ago"},
                                  {"Odelay", "Beck · 13 tracks", "2d ago"},
                                  {"Station", "A description far too long to show in full on any single row, really", "4d ago"}}}, 200),
                     181, 5), {
        "",
        "   ZIRP!  DIIV · 11 tracks                                     2d ago",
        "   Odelay  Beck · 13 tracks                                    2d ago",
        "   Station  A description far too long to show in full on a…   4d ago",
        "",
    }, __LINE__);

    // Finding: only matching items, by title or detail.
    CHECK((test.filtered({}) == std::vector<QString>{"Artists", "Beck", "The Flaming Lips", "Pavement"}));
    CHECK((test.filtered("flaming") == std::vector<QString>{"The Flaming Lips"}));
    CHECK((test.filtered("ROCK") == std::vector<QString>{"Beck", "The Flaming Lips", "Pavement"}));
    CHECK((test.filtered("indie") == std::vector<QString>{"Pavement"}));
    CHECK(test.filtered("zzz").empty());

    // The sign-in code with its countdown, then expired.
    {
        const auto waiting = lines(test.code("AB12CD", 300, false), 60, 10);
        CHECK(contains(waiting, "https://takeout.example/link"));
        CHECK(contains(waiting, "│ AB12CD │"));
        CHECK(contains(waiting, "expires in 5:00") || contains(waiting, "expires in 4:59"));
        const auto expired = lines(test.code("AB12CD", 0, true), 60, 10);
        CHECK(contains(expired, "This code has expired."));
        CHECK(!contains(expired, "expires in"));
    }

    // Help lists the keys.
    {
        const auto help = lines(test.help(), 100, 30);
        CHECK(contains(help, "Moving around"));
        CHECK(contains(help, "back 10 s / ahead 30 s"));
        CHECK(contains(help, "remove a download"));
    }

    // Settings, signed out of everything: the rows there are.
    {
        const std::vector<QString> rows = test.settingsRows();
        auto has = [&rows](const QString &title) { return std::find(rows.begin(), rows.end(), title) != rows.end(); };
        CHECK(has("Track Activity: On"));
        CHECK(has("Connect…"));
        CHECK(has("Album art: On"));
        CHECK(has("Video player: mpv"));
        CHECK(has("tofm 9.9 — TakeoutFM in the terminal"));
    }

    // Playback Caching's share: the cache size, Clear cached and the warning in Settings;
    // largest first, cached marked and watched offered for removal on Downloads.
    {
        const qint64 gb = qint64(1) << 30;
        auto download = [](const QString &etag, const QString &title, qint64 bytes, bool cached, bool video, const QString &group) {
            return QVariantMap{{"state", "Done"}, {"entry", QVariantMap{
                {"etag", etag}, {"title", title}, {"artist", video ? "" : "Wilco"}, {"bytes", bytes}, {"cached", cached},
                {"video", video}, {"group", group}, {"groupTitle", group}}}};
        };
        test.feed("downloads", QVariantList{download("t1", "Jesus, Etc.", gb + gb / 2, true, false, "Yankee Hotel Foxtrot"),
                                           download("v1", "Godzilla", 4 * gb, false, true, "Godzilla")});
        test.feed("cacheUsage", QVariantMap{
            {"cachedBytes", gb + gb / 2}, {"limitBytes", 0}, {"lowSpace", true}, {"watched", QVariantList{"v1"}},
            {"choices", QVariantList{QVariantMap{{"limitBytes", 0}, {"bytes", 10 * gb}}, QVariantMap{{"limitBytes", gb}, {"bytes", gb}}}}});
        const std::vector<QString> settings = test.settingsRows();
        auto has = [&settings](const QString &title) { return std::find(settings.begin(), settings.end(), title) != settings.end(); };
        CHECK(has("Playback Caching: Off"));
        CHECK(has("Cache size: Auto (10.0 GB)"));
        CHECK(has("Clear cached (1.5 GB)"));
        CHECK(has("⚠ Your downloads leave little free space. Remove some on the Downloads page."));

        const std::vector<QString> downloads = test.downloadsRows();
        auto at = [&downloads](const QString &text) {
            return int(std::find_if(downloads.begin(), downloads.end(), [&](const QString &r) { return r.startsWith(text); }) - downloads.begin());
        };
        CHECK(at("⚠ Your downloads leave little free space") < int(downloads.size()));
        CHECK(at("✕ Remove watched: 1 · 4.0 GB") < int(downloads.size()));
        CHECK(at("Godzilla |") < at("Yankee Hotel Foxtrot |")); // the largest group first
        CHECK(at("Jesus, Etc. | cached · Wilco") < int(downloads.size()));
    }

    // The scrolling title: short ones stay; long ones wait 1.5 s, then move a column per 150 ms.
    CHECK(test.marquee("Vein of Stars", 20, 5000) == "Vein of Stars");
    // the ticker runs only for a title that scrolls
    CHECK(!test.scrolls("Vein of Stars", 20));
    CHECK(test.scrolls("Yoshimi Battles the Pink Robots", 10));
    CHECK(test.marquee("Yoshimi Battles the Pink Robots", 10, 0) == "Yoshimi Ba");
    CHECK(test.marquee("Yoshimi Battles the Pink Robots", 10, 1400) == "Yoshimi Ba");
    CHECK(test.marquee("Yoshimi Battles the Pink Robots", 10, 1500 + 3 * 150 + 10) == "himi Battl");

    // Nothing playing.
    CHECK(contains(lines(test.bar(), 60, 3), "Nothing playing"));

    // Stream History below the queues (RADIO-5), the stream's title split into song and artist.
    {
        test.feed("recentlyPlayed", QVariantList{QVariantMap{{"id", "h1"}, {"title", "Odelay"}, {"creator", "Beck"},
                                                             {"items", QVariantList{QVariantMap{{"title", "Devils Haircut"}}}},
                                                             {"playedAt", QDateTime::currentMSecsSinceEpoch()}}});
        test.feed("streamHistory", QVariantList{QVariantMap{{"station", "BAGeL Radio"}, {"artist", "Pixies"},
                                                            {"song", "In Heaven"}, {"heardAt", QDateTime::currentMSecsSinceEpoch()}}});
        const std::vector<QString> recent = test.recentRows();
        auto at = [&recent](const QString &text) {
            return int(std::find_if(recent.begin(), recent.end(), [&](const QString &r) { return r.startsWith(text); }) - recent.begin());
        };
        CHECK(at("Odelay |") < at("Stream History |"));
        CHECK(at("Stream History |") < at("In Heaven | Pixies · BAGeL Radio"));
        CHECK(at("In Heaven | Pixies · BAGeL Radio") < int(recent.size()));
        CHECK(at("✕ Clear |") < int(recent.size()));
    }

    // The artist's ♥ follows the shared favorite artists (LIB-6), not the page as loaded.
    test.feed("favoriteArtists", QStringList{});
    CHECK(contains(lines(test.favoriteArtistRow("a1"), 60, 2), "♡ Add to favorites"));
    test.feed("favoriteArtists", QStringList{"a1"});
    CHECK(contains(lines(test.favoriteArtistRow("a1"), 60, 2), "♥ Favorite artist"));

    // PLAY-12: an item that can't play stops playback there; mpv doesn't go on with the next.
    {
        int couldNot = 0;
        QString failedTitle;
        QObject::connect(&player, &Player::couldNotPlay, [&](const QString &title, const QString &, const QString &) {
            ++couldNot;
            failedTitle = title;
        });
        auto missing = [](const QString &n) {
            return QVariantMap{{"title", n}, {"artist", "Test"}, {"uri", "file:///nonexistent/tofm-test-" + n + ".mp3"},
                               {"etag", "missing-" + n}};
        };
        player.play(QVariantMap{{"title", "Missing"}, {"items", QVariantList{missing("one"), missing("two")}}});
        QEventLoop wait;
        QTimer::singleShot(3000, &wait, &QEventLoop::quit);
        wait.exec();
        CHECK(couldNot == 1);
        CHECK(failedTitle == "one");
        CHECK(player.index() == 0);
        CHECK(!player.playing());
    }

    if (failures) std::fprintf(stderr, "%d failed\n", failures);
    else std::printf("tofm_test: all passed\n");
    return failures ? 1 : 0;
}
