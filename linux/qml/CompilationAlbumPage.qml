pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * One album within a compilation (LIB-18): its own cover, name and year, "From <compilation>",
 * Play, Shuffle, Add to Queue and Download for just its discs, and their tracks. It's made from
 * the compilation, as the matched release usually isn't in the library; its download is a group
 * of its own on the Downloads page.
 */
AppPage {
    id: page

    /** The compilation's id. */
    required property string albumId
    /** The album's first disc in the compilation. */
    required property int disc
    /** What the tile already knew (a CompilationAlbum), shown while the details load. */
    property var compilationAlbum: null
    property var details: null
    property bool loading: false
    property var error: null

    /** The album, from the details once they're here (gone if a later sync no longer finds it). */
    readonly property var shown: details ? ((details.albums ?? []).find(a => a.disc === disc) ?? null) : compilationAlbum
    readonly property int lastDisc: shown ? shown.disc + shown.discCount - 1 : disc
    readonly property var tracks: (details?.tracks ?? []).filter(t => t.discNum >= disc && t.discNum <= lastDisc)
    title: shown?.album.name ?? ""

    function args(startIndex) {
        return {albumId: albumId, firstDisc: disc, lastDisc: lastDisc, startIndex: startIndex ?? 0, title: shown?.album.name ?? ""}
    }

    function play(startIndex, shuffled) {
        App.window.playCall("discsQueue", args(startIndex), shuffled)
    }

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
            enabled: page.shown !== null
            onTriggered: page.play(0, false)
        },
        Kirigami.Action {
            text: KI18n.i18n("Shuffle")
            icon.name: "media-playlist-shuffle"
            enabled: page.shown !== null
            onTriggered: page.play(0, true)
        },
        Kirigami.Action {
            text: KI18n.i18n("Add to Queue")
            icon.name: "media-playlist-append"
            enabled: page.shown !== null
            onTriggered: Core.call("discsQueue", page.args(0), queue => {
                if (!queue?.items.length) return App.window.showPassiveNotification(KI18n.i18n("Couldn't add that"))
                Player.enqueue(queue.items, true)
                App.window.showPassiveNotification(KI18n.i18n("Added to Queue"))
            }, page)
        },
        Kirigami.Action {
            // The album's tracks, whichever group they were downloaded in.
            readonly property var etags: page.tracks.map(t => t.etag).filter(e => e)
            readonly property bool all: etags.length > 0 && etags.every(e => Core.downloadsByEtag[e]?.state === "Done")
            text: all ? KI18n.i18n("Remove Download") : KI18n.i18n("Download")
            icon.name: all ? "edit-delete-remove" : "download"
            displayHint: Kirigami.DisplayHint.AlwaysHide
            enabled: etags.length > 0
            onTriggered: {
                if (all) return Core.call("removeDownloads", {etags: etags})
                // A group of its own, apart from the compilation's: <album id>/discs/<first>-<last>.
                Core.call("discsQueue", page.args(0), queue => {
                    if (!queue?.items.length) return App.window.showPassiveNotification(KI18n.i18n("Couldn't download that"))
                    queue.location = "%1/discs/%2-%3".arg(page.albumId).arg(page.disc).arg(page.lastDisc)
                    Core.call("downloadQueue", {queue: queue})
                    App.window.showPassiveNotification(KI18n.i18n("Downloading %1", queue.title))
                }, page)
            }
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
                url: page.shown?.album.coverUri ?? ""
                fillMode: Image.PreserveAspectFit
            }
            ColumnLayout {
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignBottom
                Kirigami.Heading {
                    Layout.fillWidth: true
                    text: page.shown?.album.name ?? ""
                    wrapMode: Text.Wrap
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    readonly property string artist: page.details?.album.artist ?? page.shown?.album.artist ?? ""
                    text: page.details?.artistId ? "<a href=\"artist\">%1</a>".arg(artist) : artist
                    textFormat: Text.StyledText
                    font.pointSize: Kirigami.Theme.defaultFont.pointSize * 1.2
                    onLinkActivated: App.window.open("ArtistPage", {artistId: page.details.artistId})
                    HoverHandler { cursorShape: parent.hoveredLink ? Qt.PointingHandCursor : Qt.ArrowCursor }
                }
                QQC2.Label {
                    text: page.shown?.album.year ?? ""
                    opacity: 0.7
                    visible: text.length > 0
                }
                // Not a link: the page opens only from the compilation, so Back goes there.
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.details ? KI18n.i18n("From %1", page.details.album.name) : ""
                    opacity: 0.7
                    elide: Text.ElideRight
                    visible: text.length > 0
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.details
            // An album a later sync no longer finds on these discs: Not found.
            error: page.details ? (page.shown ? null : {status: 404}) : page.error
            onRetry: page.load()
        }

        Repeater {
            model: page.tracks
            ColumnLayout {
                id: track
                required property var modelData
                required property int index
                readonly property int disc: modelData.discNum
                Layout.fillWidth: true
                spacing: 0

                // An album of several discs heads each: "Disc 2 of 2", with the disc's own title
                // unless it's the album's.
                SectionHeading {
                    visible: (page.shown?.discCount ?? 1) > 1
                        && (track.index === 0 || page.tracks[track.index - 1].discNum !== track.disc)
                    level: 4
                    text: {
                        const a = page.shown
                        if (!a) return ""
                        const number = KI18n.i18n("Disc %1 of %2", track.disc - a.disc + 1, a.discCount)
                        const title = track.modelData.discTitle
                        return (a.namedDiscs ?? []).includes(track.disc) || !title ? number : KI18n.i18n("%1: %2", number, title)
                    }
                }
                TrackRow {
                    onClicked: page.play(track.index, false)
                    etag: track.modelData.etag
                    trackId: track.modelData.id
                    number: String(track.modelData.trackNum)
                    title: track.modelData.title
                    subtitle: track.modelData.artist !== page.details?.album.artist ? track.modelData.artist : ""
                }
            }
        }
    }
}
