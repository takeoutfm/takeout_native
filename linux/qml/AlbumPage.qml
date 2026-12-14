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

    /** A compilation's albums (LIB-18), in disc order; empty for anything else. */
    readonly property var albums: details?.albums ?? []

    /** The compilation album [disc] is part of, or null. */
    function albumOf(disc) {
        return albums.find(a => disc >= a.disc && disc < a.disc + a.discCount) ?? null
    }

    /** Plays discs [first] to [last]: one album within the compilation, or one disc. */
    function playDiscs(first, last, startIndex, shuffled) {
        App.window.playCall("discsQueue", {albumId: albumId, firstDisc: first, lastDisc: last, startIndex: startIndex ?? 0}, shuffled)
    }

    function enqueueDiscs(first, last) {
        Core.call("discsQueue", {albumId: albumId, firstDisc: first, lastDisc: last}, queue => {
            if (!queue?.items.length) return
            Player.enqueue(queue.items, true)
            App.window.showPassiveNotification(KI18n.i18n("Added to Queue"))
        }, page)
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

        // A compilation's albums: each tile opens the album's own page, made from the
        // compilation's discs; its menu (right-click) plays, shuffles or queues it.
        ColumnLayout {
            id: albumFlow
            visible: page.albums.length > 0
            Layout.fillWidth: true
            spacing: Kirigami.Units.smallSpacing

            SectionHeading { text: KI18n.i18n("Albums") }
            Flow {
                id: albumTiles
                Layout.fillWidth: true
                readonly property int columns: Math.max(1, Math.floor(albumFlow.width / (Kirigami.Units.gridUnit * 9)))
                Repeater {
                    model: page.albums
                    AlbumTile {
                        id: albumTile
                        required property var modelData
                        readonly property int last: modelData.disc + modelData.discCount - 1
                        album: modelData.album
                        subtitle: modelData.album.year
                        width: albumFlow.width / albumTiles.columns
                        opensAlbum: false
                        onClicked: App.window.open("CompilationAlbumPage",
                                                   {albumId: page.albumId, disc: modelData.disc, compilationAlbum: modelData})

                        TapHandler {
                            acceptedButtons: Qt.RightButton
                            onTapped: albumMenu.popup()
                        }
                        Keys.onMenuPressed: albumMenu.popup()
                        QQC2.Menu {
                            id: albumMenu
                            QQC2.MenuItem {
                                text: KI18n.i18n("Play")
                                icon.name: "media-playback-start"
                                onTriggered: page.playDiscs(albumTile.modelData.disc, albumTile.last)
                            }
                            QQC2.MenuItem {
                                text: KI18n.i18n("Shuffle")
                                icon.name: "media-playlist-shuffle"
                                onTriggered: page.playDiscs(albumTile.modelData.disc, albumTile.last, 0, true)
                            }
                            QQC2.MenuItem {
                                text: KI18n.i18n("Add to Queue")
                                icon.name: "media-playlist-append"
                                onTriggered: page.enqueueDiscs(albumTile.modelData.disc, albumTile.last)
                            }
                        }
                    }
                }
            }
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

                readonly property int disc: modelData.discNum
                readonly property var inAlbum: page.albumOf(disc)
                /** The disc's title is its album's (or it has none): the heading carries the album, with no line under it. */
                readonly property bool named: inAlbum !== null && (inAlbum.namedDiscs ?? []).includes(disc)
                readonly property bool compilation: page.albums.length > 0
                /** Where this track's album (or disc) starts in the list. */
                readonly property int from: page.details.tracks.findIndex(t => t.discNum === (inAlbum ? inAlbum.disc : disc))

                RowLayout {
                    visible: track.newDisc
                    Layout.fillWidth: true
                    SectionHeading {
                        level: 4
                        text: {
                            if (track.named) {
                                const a = track.inAlbum
                                const base = KI18n.i18n("Disc %1: %2", track.disc, track.modelData.discTitle || a.album.name)
                                if (a.discCount > 1)
                                    return KI18n.i18n("%1 · disc %2 of %3", base, track.disc - a.disc + 1, a.discCount)
                                return a.album.year ? base + " · " + a.album.year : base
                            }
                            return track.modelData.discTitle
                                ? KI18n.i18n("Disc %1: %2", track.disc, track.modelData.discTitle)
                                : KI18n.i18n("Disc %1", track.disc)
                        }
                    }
                    // A compilation's disc plays on its own, unless it's a whole one-disc album.
                    QQC2.ToolButton {
                        visible: track.compilation && (!track.inAlbum || track.inAlbum.discCount > 1)
                        Layout.topMargin: Kirigami.Units.largeSpacing
                        text: KI18n.i18n("Play Disc")
                        icon.name: "media-playback-start"
                        onClicked: page.playDiscs(track.disc, track.disc)
                    }
                }
                // The album a compilation's disc is part of; Play, Shuffle and Add to Queue on its first disc.
                RowLayout {
                    visible: track.newDisc && track.inAlbum !== null && (!track.named || track.inAlbum.disc === track.disc)
                    Layout.fillWidth: true
                    QQC2.Label {
                        visible: !track.named
                        Layout.fillWidth: true
                        readonly property string name: track.inAlbum
                            ? [track.inAlbum.album.name, track.inAlbum.album.year].filter(s => s.length > 0).join(" · ") : ""
                        text: !track.inAlbum ? "" : track.inAlbum.discCount > 1
                            ? KI18n.i18n("%1 · disc %2 of %3", name, track.disc - track.inAlbum.disc + 1, track.inAlbum.discCount)
                            : name
                        opacity: 0.7
                        elide: Text.ElideRight
                    }
                    Repeater {
                        model: track.inAlbum && track.inAlbum.disc === track.disc ? [
                            {text: KI18n.i18n("Play"), icon: "media-playback-start", act: "play"},
                            {text: KI18n.i18n("Shuffle"), icon: "media-playlist-shuffle", act: "shuffle"},
                            {text: KI18n.i18n("Add to Queue"), icon: "media-playlist-append", act: "queue"},
                        ] : []
                        QQC2.ToolButton {
                            required property var modelData
                            text: modelData.text
                            icon.name: modelData.icon
                            onClicked: {
                                const a = track.inAlbum
                                const last = a.disc + a.discCount - 1
                                if (modelData.act === "queue") page.enqueueDiscs(a.disc, last)
                                else page.playDiscs(a.disc, last, 0, modelData.act === "shuffle")
                            }
                        }
                    }
                }
                TrackRow {
                    // In a compilation a track plays on to the end of its album (or disc), not into the next.
                    onClicked: track.compilation
                        ? page.playDiscs(track.inAlbum ? track.inAlbum.disc : track.disc,
                                         track.inAlbum ? track.inAlbum.disc + track.inAlbum.discCount - 1 : track.disc,
                                         track.index - track.from)
                        : App.window.playCall("albumQueue", {albumId: page.albumId, startIndex: track.index})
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
