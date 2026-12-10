pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/** Favorite artists (a row) and tracks, as the Mac's Favorites. */
AppPage {
    id: page

    title: KI18n.i18n("Favorites")

    property var favorites: null
    property bool loading: false
    property var error: null

    // Following the core's favorites (decision 017): a track unfavorited anywhere drops out.
    readonly property var tracks: (favorites?.tracks ?? []).filter(t => !t.etag || Core.favoriteTracks.includes(t.etag))
    // and an artist unfavorited on its page drops out too.
    readonly property var artists: (favorites?.artists ?? []).filter(a => !a.arid || Core.favoriteArtists.includes(a.arid))
    readonly property var etags: tracks.map(t => t.etag).filter(e => e)
    readonly property bool allDownloaded: etags.length > 0 && etags.every(e => Core.downloadsByEtag[e]?.state === "Done")

    function load() {
        loading = true
        error = null
        Core.call("favorites", {}, (result, failure) => {
            loading = false
            error = failure
            if (result) favorites = result
        }, page)
    }
    Component.onCompleted: load()

    // A track favorited elsewhere (Now Playing's ♥): only the server has its details.
    Connections {
        target: Core
        function onFavoriteTracksChanged() {
            const shown = (page.favorites?.tracks ?? []).map(t => t.etag)
            if (Core.favoriteTracks.some(e => !shown.includes(e))) page.load()
        }
        // an artist favorited on its page: only the server has the card's details
        function onFavoriteArtistsChanged() {
            const shown = (page.favorites?.artists ?? []).map(a => a.arid)
            if (Core.favoriteArtists.some(id => !shown.includes(id))) page.load()
        }
    }

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing * 2

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.favorites
            error: page.favorites ? null : page.error
            onRetry: page.load()
        }
        Kirigami.PlaceholderMessage {
            Layout.fillWidth: true
            Layout.topMargin: Kirigami.Units.gridUnit * 4
            visible: !!page.favorites && page.artists.length === 0 && page.tracks.length === 0
            icon.name: "emblem-favorite"
            text: KI18n.i18n("No favorites")
        }

        CardRow {
            title: KI18n.i18n("Artists")
            model: page.artists
            delegate: ArtistCard {
                required property var modelData
                artist: modelData
            }
        }

        ColumnLayout {
            visible: page.tracks.length > 0
            spacing: 0

            RowLayout {
                Layout.fillWidth: true
                SectionHeading { text: KI18n.i18n("Tracks") }
                Item { Layout.fillWidth: true }
                QQC2.Button {
                    icon.name: "media-playback-start"
                    text: KI18n.i18n("Play All")
                    onClicked: App.window.playCall("favoritesQueue", {startIndex: 0})
                }
                QQC2.Button {
                    icon.name: page.allDownloaded ? "edit-delete-remove" : "download"
                    text: page.allDownloaded ? KI18n.i18n("Remove Download") : KI18n.i18n("Download")
                    onClicked: page.allDownloaded ? Core.call("removeDownloads", {etags: page.etags})
                                                  : App.window.downloadCall("favoritesQueue", {startIndex: 0})
                }
            }
            Repeater {
                model: page.tracks
                TrackRow {
                    required property var modelData
                    required property int index
                    title: modelData.title
                    subtitle: [modelData.artist, modelData.album].join(" · ")
                    imageUri: modelData.coverUri
                    etag: modelData.etag
                    trackId: modelData.id
                    onClicked: App.window.playCall("favoritesQueue", {startIndex: index})
                }
            }
        }
    }
}
