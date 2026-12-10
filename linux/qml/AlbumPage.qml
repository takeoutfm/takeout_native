pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/** An album: cover, artist and year, its tracks by disc, and similar albums. */
AppPage {
    id: page

    required property string albumId
    /** What the tile already knew, shown while the details load. */
    property var album: null
    property var details: null
    property bool loading: false
    property var error: null

    readonly property var shown: details?.album ?? album
    title: shown?.name ?? ""

    function load() {
        loading = true
        error = null
        Core.call("albumDetails", {albumId: albumId}, (result, failure) => {
            loading = false
            error = failure
            if (result) details = result
        }, page)
    }
    Component.onCompleted: load()

    actions: [
        Kirigami.Action {
            text: KI18n.i18n("Play")
            icon.name: "media-playback-start"
            onTriggered: App.window.playCall("albumQueue", {albumId: page.albumId})
        },
        Kirigami.Action {
            text: KI18n.i18n("Shuffle")
            icon.name: "media-playlist-shuffle"
            onTriggered: App.window.playCall("albumQueue", {albumId: page.albumId}, true)
        },
        Kirigami.Action {
            readonly property var etags: (page.details?.tracks ?? []).map(t => t.etag).filter(e => e)
            readonly property bool all: etags.length > 0 && etags.every(e => Core.downloadsByEtag[e]?.state === "Done")
            text: all ? KI18n.i18n("Remove Download") : KI18n.i18n("Download")
            icon.name: all ? "edit-delete-remove" : "download"
            displayHint: Kirigami.DisplayHint.AlwaysHide
            enabled: etags.length > 0
            onTriggered: all ? Core.call("removeDownloads", {etags: etags}) : App.window.downloadCall("albumQueue", {albumId: page.albumId})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        RowLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.largeSpacing * 2

            Art {
                Layout.preferredWidth: Kirigami.Units.gridUnit * 12
                Layout.preferredHeight: Kirigami.Units.gridUnit * 12
                url: page.shown?.coverUri ?? ""
                fillMode: Image.PreserveAspectFit
            }
            ColumnLayout {
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignBottom
                Kirigami.Heading {
                    Layout.fillWidth: true
                    text: page.shown?.name ?? ""
                    wrapMode: Text.Wrap
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.details?.artistId ? "<a href=\"artist\">%1</a>".arg(page.shown.artist) : (page.shown?.artist ?? "")
                    textFormat: Text.StyledText
                    font.pointSize: Kirigami.Theme.defaultFont.pointSize * 1.2
                    onLinkActivated: App.window.open("ArtistPage", {artistId: page.details.artistId})
                    HoverHandler { cursorShape: parent.hoveredLink ? Qt.PointingHandCursor : Qt.ArrowCursor }
                }
                QQC2.Label {
                    text: [page.shown?.year ?? "", page.shown?.type ?? ""].filter(s => s.length > 0).join(" · ")
                    opacity: 0.7
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.details
            error: page.details ? null : page.error
            onRetry: page.load()
        }

        Repeater {
            model: page.details?.tracks ?? []
            ColumnLayout {
                id: track
                required property var modelData
                required property int index
                readonly property bool newDisc: page.details.discCount > 1
                    && (index === 0 || page.details.tracks[index - 1].discNum !== modelData.discNum)
                Layout.fillWidth: true
                spacing: 0

                SectionHeading {
                    visible: track.newDisc
                    level: 4
                    text: KI18n.i18n("Disc %1", track.modelData.discNum)
                }
                TrackRow {
                    onClicked: App.window.playCall("albumQueue", {albumId: page.albumId, startIndex: track.index})
                    etag: track.modelData.etag
                    trackId: track.modelData.id
                    number: String(track.modelData.trackNum)
                    title: track.modelData.title
                    subtitle: track.modelData.artist !== page.shown?.artist ? track.modelData.artist : ""
                }
            }
        }

        AlbumFlow { title: KI18n.i18n("Similar albums"); albums: page.details?.similar ?? [] }
    }
}
