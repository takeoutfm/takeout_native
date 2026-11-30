import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import QtQuick.Window
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * A live station's page (RADIO-14): Listen and what's on now, the shows coming up, then the
 * schedule by hour and show, loading more as it scrolls to the end. Its tracks have the usual
 * track menu; the station itself can only be tuned in to.
 */
AppPage {
    id: page

    required property string stationId
    /** The station as its tile knew it, shown while the page loads. */
    property var station: null
    property var data: null
    property var tracks: []
    property var shows: []
    property var rows: []
    property bool loading: false
    property bool fetchingMore: false
    property bool noMore: false
    property var error: null

    readonly property var shown: data?.station ?? station
    readonly property real skew: data?.schedule?.skewMs ?? 0
    readonly property var onNow: rows.find(r => r.kind === "Track")?.track ?? null
    readonly property var comingUp: (data?.comingUp ?? []).filter(s => s.startMs > Date.now() + skew)
    title: shown?.name ?? ""

    function load() {
        loading = true
        error = null
        Core.call("stationPage", {stationId: stationId}, (result, failure) => {
            loading = false
            error = failure
            if (!result) return
            data = result
            tracks = result.schedule.tracks
            shows = result.schedule.shows
            redraw()
        })
    }
    Component.onCompleted: load()

    /** The rows for now: tracks that have ended drop off. */
    function redraw() {
        Core.call("scheduleRows", {tracks: tracks, shows: shows, nowMs: Date.now() + skew}, result => {
            rows = result ?? []
            following.restart()
        })
    }

    /** The next hours, when the end of the list comes into view. */
    function more() {
        if (fetchingMore || noMore || tracks.length === 0) return
        fetchingMore = true
        Core.call("stationMore", {stationId: stationId, afterMs: tracks[tracks.length - 1].endMs}, (result, failure) => {
            fetchingMore = false
            if (failure) return // asked again as it scrolls
            if (!result || result.tracks.length === 0) {
                noMore = true
                return
            }
            tracks = tracks.concat(result.tracks)
            shows = shows.concat(result.shows.filter(s => !shows.some(o => o.name === s.name)))
            redraw()
        })
    }

    Connections {
        target: page.flickable
        function onContentYChanged() {
            const f = page.flickable
            if (f.contentY + f.height > f.contentHeight - Kirigami.Units.gridUnit * 20) page.more()
        }
    }

    // "On now" moves on as the track ends, only while the page can be seen; repeating, and
    // checking the clock, since a QML Timer can fire a little early.
    Timer {
        id: following
        repeat: true
        running: page.visible && !!page.onNow && applicationWindow().visibility !== Window.Minimized
        interval: Math.max(1000, (page.onNow?.endMs ?? 0) - page.skew - Date.now() + 500)
        onTriggered: if (page.onNow && page.onNow.endMs - page.skew <= Date.now()) page.redraw()
    }
    Connections {
        target: Core
        function onWoke() { page.redraw() }
    }

    function time(serverMs) { return new Date(serverMs - skew).toLocaleTimeString(Qt.locale(), Locale.ShortFormat) }
    function hour(ms) {
        const d = new Date(ms)
        const today = d.toDateString() === new Date().toDateString()
        return (today ? "" : Qt.locale().dayName(d.getDay(), Locale.ShortFormat) + " ") + d.toLocaleTimeString(Qt.locale(), Locale.ShortFormat)
    }
    function airing(show) {
        const start = new Date(show.startMs - skew)
        const today = start.toDateString() === new Date().toDateString()
        return (today ? "" : Qt.locale().dayName(start.getDay(), Locale.ShortFormat) + " ")
            + start.toLocaleTimeString(Qt.locale(), Locale.ShortFormat) + " – " + time(show.endMs)
    }

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        RowLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.largeSpacing * 2

            Art {
                Layout.preferredWidth: Kirigami.Units.gridUnit * 10
                Layout.preferredHeight: Kirigami.Units.gridUnit * 10
                Layout.alignment: Qt.AlignTop
                url: page.onNow?.imageUri || (page.shown?.imageUri ?? "")
                fillMode: Image.PreserveAspectFit
            }
            ColumnLayout {
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignTop
                QQC2.Label {
                    visible: !!page.onNow
                    text: KI18n.i18n("On now")
                    color: Kirigami.Theme.highlightColor
                    font.weight: Font.DemiBold
                }
                Kirigami.Heading {
                    Layout.fillWidth: true
                    visible: !!page.onNow
                    level: 2
                    text: page.onNow?.title ?? ""
                    elide: Text.ElideRight
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    visible: !!page.onNow
                    text: page.onNow?.artist ?? ""
                    elide: Text.ElideRight
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    visible: !!page.onNow
                    text: [page.onNow?.show ?? "", page.onNow ? KI18n.i18n("until %1", page.time(page.onNow.endMs)) : ""]
                        .filter(s => s).join(" · ")
                    opacity: 0.7
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.shown?.description ?? ""
                    visible: text.length > 0
                    wrapMode: Text.Wrap
                    opacity: 0.7
                }
                QQC2.Button {
                    Layout.topMargin: Kirigami.Units.smallSpacing
                    text: KI18n.i18n("Listen")
                    icon.name: "media-playback-start"
                    onClicked: applicationWindow().playCall("stationQueue", {stationId: page.stationId})
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.data
            error: page.data ? null : page.error
            onRetry: page.load()
        }

        SectionHeading {
            visible: page.comingUp.length > 0
            text: KI18n.i18n("Coming up")
        }
        Repeater {
            model: page.comingUp
            ShowRow {
                required property var modelData
                show: modelData
                when: page.airing(modelData)
            }
        }

        SectionHeading {
            visible: page.rows.length > 0
            text: KI18n.i18n("Later today")
        }
        Repeater {
            model: page.rows
            Loader {
                id: entry
                required property var modelData
                Layout.fillWidth: true
                sourceComponent: modelData.kind === "Hour" ? hourRow : modelData.kind === "Show" ? showRow : trackRow
                Component {
                    id: hourRow
                    Kirigami.Heading {
                        level: 4
                        topPadding: Kirigami.Units.largeSpacing
                        text: page.hour(entry.modelData.startMs)
                        color: Kirigami.Theme.highlightColor
                    }
                }
                Component {
                    id: showRow
                    ShowRow { show: entry.modelData.show; when: page.airing(entry.modelData.show) }
                }
                Component {
                    id: trackRow
                    TrackRow {
                        readonly property bool now: entry.modelData.track === page.onNow
                        number: now ? KI18n.i18n("Now") : page.time(entry.modelData.track.startMs)
                        numberWidth: Kirigami.Units.gridUnit * 4
                        title: entry.modelData.track.title
                        subtitle: entry.modelData.track.artist
                        imageUri: entry.modelData.track.imageUri
                        trackId: entry.modelData.track.trackId
                        etag: entry.modelData.track.etag
                        font.bold: now
                    }
                }
            }
        }
        QQC2.BusyIndicator {
            Layout.alignment: Qt.AlignHCenter
            visible: page.fetchingMore
            running: visible
        }
    }

    /** A show: its image, name, when it airs and what it is. */
    component ShowRow: RowLayout {
        property var show
        property string when
        Layout.fillWidth: true
        Layout.topMargin: Kirigami.Units.smallSpacing
        spacing: Kirigami.Units.largeSpacing
        Art {
            visible: (show?.imageUri ?? "").length > 0
            Layout.preferredWidth: Kirigami.Units.iconSizes.huge
            Layout.preferredHeight: Kirigami.Units.iconSizes.huge
            url: show?.imageUri ?? ""
        }
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 0
            QQC2.Label {
                Layout.fillWidth: true
                text: show?.name ?? ""
                font.weight: Font.DemiBold
                color: Kirigami.Theme.highlightColor
                elide: Text.ElideRight
            }
            QQC2.Label {
                Layout.fillWidth: true
                text: [when, show?.description ?? ""].filter(s => s).join(" · ")
                wrapMode: Text.Wrap
                maximumLineCount: 2
                elide: Text.ElideRight
                opacity: 0.7
            }
        }
    }
}
