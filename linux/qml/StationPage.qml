pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import QtQuick.Window
import QtQuick.Effects
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * A live station's page (RADIO-14): what's on now as a band over its own cover blurred (the
 * cover, ON AIR with the station and the show on, the track, how far into it, Listen), the
 * shows coming up, then what's up next by hour and show, loading more as it scrolls to the end. Its tracks have the usual track menu; the station itself can only be tuned in to.
 */
AppPage {
    id: page

    required property string stationId
    /** The station as its tile knew it, shown while the page loads. */
    property var station: null
    property var details: null
    property var tracks: []
    property var shows: []
    property var rows: []
    property bool loading: false
    property bool fetchingMore: false
    property bool noMore: false
    property var error: null
    /** The server's time at the last catch-up (epoch ms), and when the schedule was fetched. */
    property real now: Date.now()
    property real fetchedAt: 0
    /** The device clock for the progress bar, moved every few seconds while the page is seen. */
    property real clock: Date.now()

    readonly property var shown: details?.station ?? station
    readonly property real skew: details?.schedule?.skewMs ?? 0
    /** The track on now, or null (off the air, or a gap), and the show on: set with the rows. */
    property var trackOn: null
    property var showOn: null
    /** This station is the one the player has. */
    readonly property bool tunedIn: Player.current.live?.stationId === stationId
    // Tuned in, the hero is the player: no Now Playing bar under it saying it again (RADIO-14).
    hidesPlayerBar: tunedIn
    readonly property var comingUp: (details?.comingUp ?? []).filter(s => s.startMs > now)
    title: shown?.name ?? ""

    function load() {
        loading = true
        error = null
        Core.call("stationPage", {stationId: stationId}, (result, failure) => {
            loading = false
            error = failure
            if (!result) return
            details = result
            fetchedAt = Date.now()
            tracks = result.schedule.tracks
            shows = result.schedule.shows
            noMore = false
            redraw()
        }, page)
    }
    Component.onCompleted: load()

    /**
     * Keeps up with the time (the timer, the page shown again, the computer waking, the app
     * brought back): a fresh page once the loaded schedule has less than 30 minutes left (left
     * open overnight it had ended, with nothing on), else the rows for now. Not more than once a
     * minute, so a station with nothing scheduled isn't asked again and again.
     */
    function catchUp() {
        now = Date.now() + skew
        const end = tracks.length > 0 ? tracks[tracks.length - 1].endMs : 0
        // Under the timer's minute (50 s), so its check after a failed fetch asks again: a QML
        // Timer can fire up to 5% early, and with a minute here it never did.
        if (!loading && end - now < 30 * 60 * 1000 && Date.now() - fetchedAt > 50 * 1000) load()
        else redraw()
    }

    /** What's on now and the rows after it: tracks that have ended drop off. */
    function redraw() {
        now = Date.now() + skew
        Core.call("laterRows", {tracks: tracks, shows: shows, comingUp: details?.comingUp ?? [], nowMs: now}, result => {
            trackOn = result?.on ?? null
            showOn = result?.show ?? null
            // Each track has its time, so no hour headings (tofm keeps them); a show's still
            // marks its start.
            rows = (result?.rows ?? []).filter(r => r.kind !== "Hour")
            following.arm()
        }, page)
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
        }, page)
    }

    Connections {
        target: page.flickable
        function onContentYChanged() {
            const f = page.flickable
            if (f.contentY + f.height > f.contentHeight - Kirigami.Units.gridUnit * 20) page.more()
        }
    }

    // "On now" moves on as the track ends (else each minute, with nothing on), only while the
    // page can be seen, catching up at once when it starts (the page shown again, the window
    // back from minimized); repeating, and checking the clock, since a QML Timer can fire a
    // little early.
    Timer {
        id: following
        repeat: true
        running: page.onScreen
        interval: 60000
        onRunningChanged: if (running && page.details) page.catchUp()
        onTriggered: if (!page.trackOn || page.trackOn.endMs - page.skew <= Date.now()) page.catchUp()
        function arm() {
            interval = page.trackOn ? Math.max(1000, Math.min(page.trackOn.endMs - page.skew - Date.now() + 500, 60000)) : 60000
        }
    }
    Timer {
        interval: 5000
        repeat: true
        running: following.running && !!page.trackOn
        triggeredOnStart: true
        onTriggered: page.clock = Date.now()
    }
    Connections {
        target: Core
        function onWoke() { page.catchUp() }
    }
    Connections {
        target: Application
        function onStateChanged() {
            if (Application.state === Qt.ApplicationActive && page.details) page.catchUp()
        }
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

        // What's on now, over its own cover blurred: the cover, ON AIR with the station and the
        // show on, the track and how far into it, and Listen (or what the player is doing).
        Item {
            id: hero
            Layout.fillWidth: true
            implicitHeight: heroRow.implicitHeight + Kirigami.Units.gridUnit * 2
            readonly property string cover: page.trackOn?.imageUri || (page.shown?.imageUri ?? "")
            // Sized by the page's width: the cover a quarter of it (5 to 12 grid units), the title
            // smaller in a narrow window.
            readonly property real coverSize: Math.round(Math.max(Kirigami.Units.gridUnit * 5,
                Math.min(Kirigami.Units.gridUnit * 12, width * 0.25)))
            readonly property bool narrow: width < Kirigami.Units.gridUnit * 34
            clip: true

            Art {
                id: backdrop
                anchors.fill: parent
                url: hero.cover
                visible: false
            }
            MultiEffect {
                anchors.fill: parent
                source: backdrop
                visible: hero.cover.length > 0
                blurEnabled: true
                blur: 1.0
                blurMax: 64
                saturation: 0.2
            }
            Rectangle {
                anchors.fill: parent
                gradient: Gradient {
                    GradientStop { position: 0; color: Qt.alpha(Kirigami.Theme.backgroundColor, 0.55) }
                    GradientStop { position: 1; color: Kirigami.Theme.backgroundColor }
                }
            }

            RowLayout {
                id: heroRow
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                anchors.margins: Kirigami.Units.gridUnit
                spacing: hero.narrow ? Kirigami.Units.largeSpacing : Kirigami.Units.gridUnit * 1.5

                Art {
                    Layout.preferredWidth: hero.coverSize
                    Layout.preferredHeight: hero.coverSize
                    Layout.alignment: Qt.AlignBottom
                    url: hero.cover
                }
                ColumnLayout {
                    Layout.fillWidth: true
                    Layout.minimumWidth: 0
                    Layout.alignment: Qt.AlignBottom
                    spacing: Kirigami.Units.smallSpacing
                    RowLayout {
                        Layout.fillWidth: true
                        spacing: Kirigami.Units.smallSpacing * 2
                        QQC2.Label {
                            visible: !!page.trackOn
                            text: KI18n.i18n("ON AIR")
                            color: Kirigami.Theme.highlightedTextColor
                            font.weight: Font.DemiBold
                            leftPadding: Kirigami.Units.smallSpacing * 1.5
                            rightPadding: leftPadding
                            background: Rectangle { color: Kirigami.Theme.highlightColor; radius: Kirigami.Units.cornerRadius }
                        }
                        QQC2.Label {
                            Layout.fillWidth: true
                            text: [page.shown?.name ?? "",
                                   page.showOn ? KI18n.i18n("%1 until %2", page.showOn.name, page.time(page.showOn.endMs)) : ""]
                                .filter(s => s).join(" · ")
                            elide: Text.ElideRight
                        }
                    }
                    Kirigami.Heading {
                        Layout.fillWidth: true
                        Layout.topMargin: Kirigami.Units.smallSpacing
                        level: 1
                        font.pointSize: Kirigami.Theme.defaultFont.pointSize * (hero.narrow ? 1.6 : 2.2)
                        text: page.trackOn?.title ?? (page.shown?.description ?? "")
                        wrapMode: Text.Wrap
                        maximumLineCount: 2
                        elide: Text.ElideRight
                    }
                    QQC2.Label {
                        Layout.fillWidth: true
                        visible: !!page.trackOn
                        text: page.trackOn?.artist ?? ""
                        font.pointSize: Kirigami.Theme.defaultFont.pointSize * (hero.narrow ? 1.1 : 1.4)
                        opacity: 0.8
                        elide: Text.ElideRight
                    }
                    RowLayout {
                        Layout.fillWidth: true
                        Layout.topMargin: Kirigami.Units.largeSpacing
                        visible: !!page.trackOn
                        spacing: Kirigami.Units.largeSpacing
                        QQC2.ProgressBar {
                            Layout.fillWidth: true
                            Layout.minimumWidth: Kirigami.Units.gridUnit * 3
                            Layout.maximumWidth: Kirigami.Units.gridUnit * 20
                            from: 0
                            to: 1
                            value: page.trackOn ? Math.max(0, Math.min(1, (page.clock + page.skew - page.trackOn.startMs) / (page.trackOn.endMs - page.trackOn.startMs))) : 0
                        }
                        QQC2.Label {
                            text: page.trackOn ? KI18n.i18n("until %1", page.time(page.trackOn.endMs)) : ""
                            opacity: 0.7
                        }
                    }
                    // Under what's on, so a narrow window keeps the text its room.
                    QQC2.Button {
                        Layout.topMargin: Kirigami.Units.smallSpacing
                        readonly property string mode: !page.tunedIn ? "listen"
                            : Player.behindLive ? "behind" : Player.playing ? "listening" : "paused"
                        text: mode === "behind" ? KI18n.i18n("Jump to Live")
                            : mode === "listening" ? KI18n.i18n("Listening")
                            : mode === "paused" ? KI18n.i18n("Resume") : KI18n.i18n("Listen")
                        icon.name: mode === "behind" ? "go-last" : mode === "listening" ? "media-playback-playing"
                            : "media-playback-start"
                        highlighted: mode !== "listening"
                        QQC2.ToolTip.text: KI18n.i18n("Pause")
                        QQC2.ToolTip.visible: mode === "listening" && hovered
                        QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                        onClicked: {
                            if (mode === "behind") Player.jumpToLive()
                            else if (mode === "listening") Player.pause()
                            else if (mode === "paused") Player.resume()
                            else App.window.playCall("stationQueue", {stationId: page.stationId})
                        }
                    }
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.details
            error: page.details ? null : page.error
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
            text: KI18n.i18n("Up next")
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
                        number: page.time(entry.modelData.track.startMs)
                        numberWidth: Kirigami.Units.gridUnit * 4
                        title: entry.modelData.track.title
                        subtitle: entry.modelData.track.artist
                        imageUri: entry.modelData.track.imageUri
                        trackId: entry.modelData.track.trackId
                        etag: entry.modelData.track.etag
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
        id: showLine
        property var show
        property string when
        Layout.fillWidth: true
        Layout.topMargin: Kirigami.Units.smallSpacing
        spacing: Kirigami.Units.largeSpacing
        Art {
            visible: (showLine.show?.imageUri ?? "").length > 0
            Layout.preferredWidth: Kirigami.Units.iconSizes.huge
            Layout.preferredHeight: Kirigami.Units.iconSizes.huge
            url: showLine.show?.imageUri ?? ""
        }
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 0
            QQC2.Label {
                Layout.fillWidth: true
                text: showLine.show?.name ?? ""
                font.weight: Font.DemiBold
                color: Kirigami.Theme.highlightColor
                elide: Text.ElideRight
            }
            QQC2.Label {
                Layout.fillWidth: true
                text: [showLine.when, showLine.show?.description ?? ""].filter(s => s).join(" · ")
                wrapMode: Text.Wrap
                maximumLineCount: 2
                elide: Text.ElideRight
                opacity: 0.7
            }
        }
    }
}
