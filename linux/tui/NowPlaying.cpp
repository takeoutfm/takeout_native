// tofm: the Now Playing bar under every page, the full Now Playing view with the queue, and
// the playback keys that work everywhere.

#include "Tofm.h"

#include "Cover.h"
#include "Player.h"
#include "TakeoutCore.h"
#include "Text.h"

using namespace ftxui;

namespace {
/** Columns [text] takes, counting each character as one (titles are mostly Latin). */
int textColumns(const QString &text) { return int(text.toUcs4().size()); }

/** A live station's track: "Jazz FM", or "Jazz FM · Jazz at Night" while a show is on. */
QString liveLabel(const QVariantMap &item)
{
    const QVariantMap live = item.value("live").toMap();
    const QString show = live.value("show").toString();
    return show.isEmpty() ? live.value("stationName").toString()
                          : live.value("stationName").toString() + QStringLiteral(" · ") + show;
}

/** A queue item on one line: "Artist – Title", or the title alone (PLAY-16). */
QString artistTitle(const QVariantMap &item)
{
    const QString artist = item.value("artist").toString(), title = item.value("title").toString();
    return artist.isEmpty() ? title : artist + QStringLiteral(" – ") + title;
}
}

QString Tofm::marquee(const QString &text, int width) const
{
    const QList<uint> chars = text.toUcs4();
    if (width <= 0 || chars.size() <= width) return text;
    m_marqueeScrolling = true;
    // As the other apps: wait at the start, then slide at about 7 columns a second with a
    // second copy following after a gap, and repeat.
    constexpr int Gap = 6;
    constexpr qint64 PauseMs = 1500;
    constexpr qint64 StepMs = 150;
    const int cycle = int(chars.size()) + Gap;
    const qint64 elapsed = m_marqueeStart.msecsTo(QDateTime::currentDateTimeUtc());
    const qint64 period = PauseMs + cycle * StepMs;
    const qint64 into = elapsed % period;
    const int offset = into < PauseMs ? 0 : int((into - PauseMs) / StepMs) % cycle;
    QList<uint> strip = chars;
    for (int i = 0; i < Gap; ++i) strip << ' ';
    strip += chars;
    return QString::fromUcs4(reinterpret_cast<const char32_t *>(strip.constData()) + offset, width);
}

Element Tofm::renderBar()
{
    if (!m_player->hasQueue()) return vbox({text(" Nothing playing") | dim, text(""), text("")});
    const QVariantMap item = m_player->current();
    const QString etag = item.value("etag").toString();
    const bool favorite = !etag.isEmpty() && m_core->favoriteTracks().contains(etag);
    const QString repeat = m_player->liveRadio() ? QString()
        : m_player->repeatMode() == Player::RepeatOne ? QStringLiteral("↻1")
        : m_player->repeatMode() == Player::RepeatAll ? QStringLiteral("↻ ") : QString();
    QString station;
    const QString playing = playingLine(&station);

    // Artist – Title gets what's left of the line after the state, a stream's station and the marks.
    const int width = columns() - 4 - textColumns(station) - 3 - 6 - (barCover() ? m_cover->columnsFor(3) + 1 : 0);
    const QString title = marquee(playing, std::max(12, width));

    Element line1 = hbox({
        text(m_player->playing() ? " ▶ " : " ⏸ ") | color(Color::Green),
        text(str(title)) | bold,
        text(station.isEmpty() ? "" : "  " + str(station)) | dim,
        filler(),
        text(favorite ? "♥ " : "  ") | color(Color::Red),
        text(str(repeat) + " ") | color(Color::Cyan),
    });
    Element line2;
    if (m_player->live()) {
        line2 = hbox({text(" ● LIVE") | color(Color::Red) | bold, filler()});
    } else if (m_player->liveRadio()) {
        // A live station: LIVE or behind it, the track's progress and the time it has left.
        const double duration = m_player->duration();
        const double position = m_player->position();
        Element state = m_player->behindLive()
            ? hbox({text(" Behind live") | dim, text(" (L: jump to live) ") | dim})
            : text(" ● LIVE ") | color(Color::Red) | bold;
        line2 = hbox({
            state,
            gauge(duration > 0 ? float(position / duration) : 0.f) | flex | color(Color::Cyan),
            text(" −" + str(clock(qint64(std::max(0.0, duration - position)))) + " "),
        });
    } else {
        const double duration = m_player->duration();
        const double position = m_player->position();
        line2 = hbox({
            text(" " + str(clock(qint64(position))) + " "),
            gauge(duration > 0 ? float(position / duration) : 0.f) | flex | color(Color::Cyan),
            text(" " + str(clock(qint64(duration))) + " "),
        });
    }
    // What's next in the queue, on the third line.
    const QVariantList items = m_player->items();
    const int next = m_player->index() + 1;
    Element line3 = text("");
    if (next > 0 && next < items.size()) {
        line3 = hbox({text(" Next: ") | dim, text(str(artistTitle(items[next].toMap()))) | flex_shrink, filler()});
    }
    if (!barCover()) return vbox({line1, line2, line3});
    // A small cover beside the bar's three lines.
    return hbox({text(" "), m_cover->render(item.value("imageUri").toString(), 3), vbox({line1, line2, line3}) | flex});
}

Element Tofm::renderNowPlaying(int height)
{
    if (!m_player->hasQueue()) {
        return vbox({text(" Now Playing") | bold, text(""), text(" Nothing playing. Pick something from the sidebar.") | dim});
    }
    const QVariantMap item = m_player->current();
    const QVariantList items = m_player->items();

    // The cover as big as the view allows: its full height, up to a bit over half its width;
    // what's playing and the queue in a column beside it.
    const int width = columns() - 19;
    int coverRows = art() == Art::Off ? 0 : std::max(4, height);
    int coverCols = coverRows ? m_cover->columnsFor(coverRows) : 0;
    const int maxCols = width * 11 / 20;
    if (coverRows && coverCols > maxCols) {
        coverRows = std::max(4, coverRows * maxCols / coverCols);
        coverCols = m_cover->columnsFor(coverRows);
    }
    const int columnWidth = std::max(10, width - coverCols - 3);

    Elements column = {
        text(" " + str(marquee(m_player->displayTitle(), columnWidth - 1))) | bold,
        text(" " + str(m_player->displaySubtitle())),
        text(" " + str(m_player->live() ? QString() : m_player->liveRadio() ? liveLabel(item) : item.value("album").toString())) | dim,
        text(""),
        // A live station's queue is its schedule.
        m_player->liveRadio()
            ? text(" Up next on " + str(item.value("live").toMap().value("stationName").toString())) | bold
            : hbox({text(" Queue") | bold, text(QStringLiteral("  %1 of %2").arg(m_player->index() + 1).arg(items.size()).toStdString()) | dim}),
    };
    const int rows = std::max(1, height - int(column.size()));
    // A live station's schedule starts at what's on: the tracks it has played are gone.
    const int first = m_player->liveRadio() ? std::max(0, m_player->index()) : 0;
    m_queueSelected = std::clamp(m_queueSelected, first, std::max(first, int(items.size()) - 1));
    if (m_queueSelected < m_queueScroll) m_queueScroll = m_queueSelected;
    if (m_queueSelected >= m_queueScroll + rows) m_queueScroll = m_queueSelected - rows + 1;
    m_queueScroll = std::clamp(m_queueScroll, first, std::max(first, int(items.size()) - rows));
    for (int i = m_queueScroll; i < std::min(int(items.size()), m_queueScroll + rows); ++i) {
        const QVariantMap entry = items[i].toMap();
        const bool playing = i == m_player->index();
        Element line = hbox({
            text(playing ? " ▶ " : "   ") | color(Color::Green) | size(WIDTH, EQUAL, 3),
            text(str(artistTitle(entry))) | (playing ? bold : nothing) | flex_shrink,
            filler(),
        });
        if (i == m_queueSelected) line = line | inverted;
        column.push_back(line);
    }
    if (!coverRows) return hbox({text(" "), vbox(column) | flex});
    return hbox({
        text(" "),
        m_cover->render(item.value("imageUri").toString(), coverRows),
        text("  "),
        vbox(column) | flex,
    });
}

bool Tofm::onPlayerKey(const Event &event)
{
    if (event == Event::Character(' ')) m_player->togglePlay();
    else if (event == Event::Character('>')) m_player->next();
    else if (event == Event::Character('<')) m_player->previous();
    else if (event == Event::Character('[')) m_player->seek(m_player->position() - 10);
    else if (event == Event::Character(']')) m_player->seek(m_player->position() + 30);
    else if (event == Event::Character('r') && !m_player->liveRadio()) m_player->cycleRepeat();
    else if (event == Event::Character('L')) m_player->jumpToLive();
    else if (event == Event::Character('p')) {
        m_nowPlaying = !m_nowPlaying;
        m_sidebarFocused = false;
        m_queueSelected = std::max(0, m_player->index());
    } else {
        return false;
    }
    redraw();
    return true;
}

bool Tofm::onNowPlayingEvent(const Event &event)
{
    const int count = m_player->items().size();
    if (event == Event::ArrowDown || event == Event::Character('j')) ++m_queueSelected;
    else if (event == Event::ArrowUp || event == Event::Character('k')) --m_queueSelected;
    else if (event == Event::PageDown) m_queueSelected += pageHeight() - 1;
    else if (event == Event::PageUp) m_queueSelected -= pageHeight() - 1;
    else if (event == Event::Home || event == Event::Character('g')) m_queueSelected = 0;
    else if (event == Event::End || event == Event::Character('G')) m_queueSelected = count - 1;
    else if (wheel(event)) m_queueSelected += 3 * wheel(event);
    else if (event == Event::Return) m_player->skipTo(m_queueSelected);
    else if (event == Event::Character('f')) toggleFavorite(m_player->current().value("etag").toString());
    // Back to the sidebar, Now Playing selected there (as the other pages).
    else if (event == Event::Escape || event == Event::ArrowLeft || event == Event::Character('h')) m_sidebarFocused = true;
    else return true;
    m_queueSelected = std::clamp(m_queueSelected, 0, std::max(0, count - 1));
    redraw();
    return true;
}
