pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Effects
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.kirigami.delegates as KD
import TakeoutFM
import org.kde.ki18n

/** What's playing: cover, title, seek bar and controls, beside (or over) the queue. */
Kirigami.Page {
    id: page

    objectName: "nowPlaying"
    title: KI18n.i18n("Now Playing")

    readonly property var item: Player.current
    readonly property string etag: item.etag ?? ""
    /** Tracks can be favorites; streams and podcast episodes can't. */
    readonly property bool isTrack: etag.length > 0 && !(item.podcast ?? false)
    readonly property bool favorite: Core.favoriteTracks.includes(etag)
    readonly property bool wide: width > Kirigami.Units.gridUnit * 40
    /** A live station's track: its station (and show), and the next on its schedule. */
    readonly property var live: item.live ?? null
    readonly property string liveLabel: live ? (live.show ? `${live.stationName} · ${live.show}` : live.stationName) : ""
    readonly property var nextLive: live ? (Player.items[Player.index + 1] ?? null) : null

    // The artist's background photo behind it all, as the Mac's and the phone's: faded and
    // only lightly blurred, so it keeps its detail and the text over it stays readable.
    background: Rectangle {
        color: Kirigami.Theme.backgroundColor

        Image {
            id: backdrop
            anchors.fill: parent
            source: page.item.backgroundUri ?? ""
            fillMode: Image.PreserveAspectCrop
            asynchronous: true
            visible: false
        }
        MultiEffect {
            anchors.fill: parent
            source: backdrop
            visible: backdrop.status === Image.Ready
            opacity: 0.35
            blurEnabled: true
            blur: 0.15
            blurMax: 32
            Behavior on opacity { NumberAnimation { duration: Kirigami.Units.longDuration } }
        }
    }

    function time(seconds) {
        const s = Math.max(0, Math.floor(seconds))
        const m = Math.floor(s / 60)
        const h = Math.floor(m / 60)
        const two = n => String(n).padStart(2, "0")
        return h > 0 ? `${h}:${two(m % 60)}:${two(s % 60)}` : `${m}:${two(s % 60)}`
    }

    actions: [
        Kirigami.Action {
            visible: page.isTrack
            text: page.favorite ? KI18n.i18n("Unfavorite") : KI18n.i18n("Favorite")
            icon.name: page.favorite ? "emblem-favorite" : "emblem-favorite-symbolic"
            onTriggered: Core.call("setTrackFavorite", {etag: page.etag, favorite: !page.favorite})
        },
        Kirigami.Action {
            visible: !Player.liveRadio
            text: [KI18n.i18n("Repeat: off"), KI18n.i18n("Repeat: all"), KI18n.i18n("Repeat: one")][Player.repeatMode]
            icon.name: Player.repeatMode === Player.RepeatOne ? "media-repeat-single" : "media-repeat-all"
            checkable: true
            checked: Player.repeatMode !== Player.RepeatOff
            displayHint: Kirigami.DisplayHint.IconOnly
            onTriggered: Player.cycleRepeat()
        },
        Kirigami.Action {
            text: KI18n.i18n("Clear queue")
            icon.name: "edit-clear-all"
            displayHint: Kirigami.DisplayHint.AlwaysHide
            onTriggered: {
                Player.stop()
                App.window.pageStack.pop()
            }
        }
    ]

    GridLayout {
        anchors.fill: parent
        columns: page.wide ? 2 : 1
        columnSpacing: Kirigami.Units.gridUnit
        rowSpacing: Kirigami.Units.largeSpacing

        ColumnLayout {
            id: player
            // Wide: 60% of the page, the queue the rest.
            readonly property real columnWidth: page.wide ? page.width * 0.6 - Kirigami.Units.gridUnit * 2 : page.width - Kirigami.Units.gridUnit * 2
            Layout.preferredWidth: columnWidth
            Layout.maximumWidth: columnWidth
            Layout.fillHeight: page.wide
            spacing: Kirigami.Units.largeSpacing

            Image {
                Layout.alignment: Qt.AlignHCenter
                // A live station has two more lines under it (LIVE, and what's next).
                readonly property real side: page.wide
                    ? Math.min(player.columnWidth, page.height - Kirigami.Units.gridUnit * (Player.liveRadio ? 17 : 14))
                    : Math.min(player.columnWidth, page.height / 2.5)
                Layout.preferredWidth: side
                Layout.preferredHeight: side
                source: page.item.imageUri ?? ""
                fillMode: Image.PreserveAspectFit
                asynchronous: true
                sourceSize.width: side * Screen.devicePixelRatio
                sourceSize.height: side * Screen.devicePixelRatio
            }
            // One line, sliding sideways when it's too long, so the controls below stay put.
            Marquee {
                Layout.fillWidth: true
                text: Player.displayTitle
                horizontalAlignment: Text.AlignHCenter
            }
            QQC2.Label {
                Layout.fillWidth: true
                text: Player.displaySubtitle
                horizontalAlignment: Text.AlignHCenter
                elide: Text.ElideRight
                opacity: 0.8
            }
            QQC2.Label {
                Layout.fillWidth: true
                // A stream's song shows the station above; a track its album.
                visible: Player.streamTitle.length === 0 && text.length > 0
                text: page.live ? page.liveLabel : (page.item.album ?? "")
                horizontalAlignment: Text.AlignHCenter
                elide: Text.ElideRight
                opacity: 0.6
                // A live station's name opens its page (its schedule).
                font.underline: page.live && stationLink.hovered
                HoverHandler { id: stationLink; enabled: !!page.live; cursorShape: Qt.PointingHandCursor }
                TapHandler {
                    enabled: !!page.live
                    onTapped: App.window.open("StationPage", {stationId: page.live.stationId})
                }
            }

            // A live station: LIVE, or behind it after a pause; the track's progress and time left.
            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                visible: Player.liveRadio
                QQC2.Label {
                    visible: !Player.behindLive
                    text: KI18n.i18n("LIVE")
                    color: Kirigami.Theme.negativeTextColor
                    font.weight: Font.Bold
                    leftPadding: Kirigami.Units.largeSpacing
                    rightPadding: Kirigami.Units.largeSpacing
                    background: Rectangle { color: Kirigami.Theme.negativeBackgroundColor; radius: height / 2 }
                }
                QQC2.Label {
                    visible: Player.behindLive
                    text: KI18n.i18n("Behind live")
                    opacity: 0.7
                }
                QQC2.Button {
                    visible: Player.behindLive
                    flat: true
                    text: KI18n.i18n("Jump to live")
                    onClicked: Player.jumpToLive()
                }
            }
            RowLayout {
                Layout.fillWidth: true
                visible: Player.liveRadio
                QQC2.ProgressBar {
                    Layout.fillWidth: true
                    from: 0
                    to: Math.max(Player.duration, 1)
                    value: Player.position
                }
                QQC2.Label {
                    text: Player.duration > 0 ? "−" + page.time(Player.duration - Player.position) : ""
                    font.features: {"tnum": 1}
                    opacity: 0.7
                }
            }

            RowLayout {
                Layout.fillWidth: true
                visible: !Player.live && !Player.liveRadio
                QQC2.Label { text: page.time(seek.pressed ? seek.value : Player.position); opacity: 0.7 }
                QQC2.Slider {
                    id: seek
                    Layout.fillWidth: true
                    from: 0
                    to: Math.max(Player.duration, 1)
                    enabled: Player.duration > 0
                    // Follows playback, except while it's being dragged.
                    Binding on value { value: Player.position; when: !seek.pressed }
                    onPressedChanged: if (!pressed) Player.seek(value)
                }
                QQC2.Label { text: page.time(Player.duration); opacity: 0.7 }
            }
            QQC2.Label {
                Layout.alignment: Qt.AlignHCenter
                visible: Player.live
                text: KI18n.i18n("Live")
                color: Kirigami.Theme.negativeTextColor
                font.weight: Font.DemiBold
            }

            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                spacing: Kirigami.Units.largeSpacing
                QQC2.ToolButton {
                    visible: !Player.liveRadio
                    icon.name: "media-skip-backward"
                    icon.width: Kirigami.Units.iconSizes.medium
                    icon.height: Kirigami.Units.iconSizes.medium
                    display: QQC2.AbstractButton.IconOnly
                    text: KI18n.i18n("Previous")
                    onClicked: Player.previous()
                }
                // Back 10 s and ahead 30 s, as the other apps' Now Playing (PLAY-9); a stream has no time to move in.
                QQC2.ToolButton {
                    visible: !Player.live && !Player.liveRadio
                    enabled: Player.duration > 0
                    icon.name: "media-seek-backward"
                    icon.width: Kirigami.Units.iconSizes.medium
                    icon.height: Kirigami.Units.iconSizes.medium
                    display: QQC2.AbstractButton.IconOnly
                    text: KI18n.i18n("Back 10 Seconds")
                    QQC2.ToolTip.text: text
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                    onClicked: Player.seek(Math.max(0, Player.position - 10))
                }
                QQC2.RoundButton {
                    icon.name: Player.playing ? "media-playback-pause" : "media-playback-start"
                    icon.width: Kirigami.Units.iconSizes.large
                    icon.height: Kirigami.Units.iconSizes.large
                    padding: Kirigami.Units.largeSpacing
                    display: QQC2.AbstractButton.IconOnly
                    text: Player.playing ? KI18n.i18n("Pause") : KI18n.i18n("Play")
                    onClicked: Player.togglePlay()
                }
                QQC2.ToolButton {
                    visible: !Player.live && !Player.liveRadio
                    enabled: Player.duration > 0
                    icon.name: "media-seek-forward"
                    icon.width: Kirigami.Units.iconSizes.medium
                    icon.height: Kirigami.Units.iconSizes.medium
                    display: QQC2.AbstractButton.IconOnly
                    text: KI18n.i18n("Ahead 30 Seconds")
                    QQC2.ToolTip.text: text
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                    // Not past the end: a moment before it, so the track still ends and the next one starts.
                    onClicked: Player.seek(Math.min(Player.position + 30, Math.max(0, Player.duration - 1)))
                }
                QQC2.ToolButton {
                    visible: !Player.liveRadio
                    icon.name: "media-skip-forward"
                    icon.width: Kirigami.Units.iconSizes.medium
                    icon.height: Kirigami.Units.iconSizes.medium
                    display: QQC2.AbstractButton.IconOnly
                    text: KI18n.i18n("Next")
                    enabled: Player.index + 1 < Player.items.length
                    onClicked: Player.next()
                }
            }
            QQC2.Label {
                Layout.fillWidth: true
                visible: page.nextLive !== null
                text: page.nextLive ? KI18n.i18n("Next: %1", [page.nextLive.artist, page.nextLive.title].filter(s => s).join(" – ")) : ""
                horizontalAlignment: Text.AlignHCenter
                elide: Text.ElideRight
                opacity: 0.7
            }
            Item { Layout.fillHeight: true; visible: page.wide }
        }

        // The queue.
        ColumnLayout {
            Layout.fillWidth: true
            Layout.fillHeight: true
            spacing: 0

            Kirigami.Heading {
                Layout.fillWidth: true
                level: 4
                // A live station's queue is its schedule.
                text: page.live ? KI18n.i18n("Up next on %1", page.live.stationName) : Player.queueTitle
                elide: Text.ElideRight
            }
            QQC2.ScrollView {
                Layout.fillWidth: true
                Layout.fillHeight: true
                ListView {
                    id: queue
                    // A live station's schedule from what's on: the tracks it has played are gone.
                    readonly property int first: Player.liveRadio ? Math.max(0, Player.index) : 0
                    clip: true
                    model: first > 0 ? Player.items.slice(first) : Player.items
                    currentIndex: Player.index - first
                    Component.onCompleted: positionViewAtIndex(currentIndex, ListView.Center)
                    delegate: KD.SubtitleDelegate {
                        required property var modelData
                        required property int index
                        readonly property bool current: index + queue.first === Player.index
                        width: ListView.view.width
                        text: modelData.title
                        subtitle: modelData.artist
                        highlighted: current
                        icon.name: current ? (Player.playing ? "media-playback-playing" : "media-playback-paused") : ""
                        hoverEnabled: !Player.liveRadio
                        onClicked: Player.skipTo(index + queue.first)
                    }
                }
            }
        }
    }
}
