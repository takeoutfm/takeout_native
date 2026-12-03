import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/** An artist: popular tracks, albums, singles, other releases and similar artists. */
AppPage {
    id: page

    required property string artistId
    /** What the list already knew, shown while the details load. */
    property var artist: null
    property var details: null
    property bool loading: false
    property var error: null

    title: details?.artist.name ?? artist?.name ?? ""

    /** Followed from the shared favorite artists, which ♥ here (or anywhere) updates at once (LIB-6). */
    readonly property string arid: details?.artist.arid ?? ""
    readonly property bool isFavorite: arid.length > 0 && Core.favoriteArtists.indexOf(arid) >= 0

    function load() {
        loading = true
        error = null
        Core.call("artistDetails", {artistId: artistId}, (result, failure) => {
            loading = false
            error = failure
            if (result) details = result
        })
    }
    Component.onCompleted: load()

    actions: [
        Kirigami.Action {
            text: KI18n.i18n("Play")
            icon.name: "media-playback-start"
            onTriggered: applicationWindow().playCall("artistQueue", {artistId: page.artistId, mix: "Popular"})
        },
        Kirigami.Action {
            text: KI18n.i18n("Shuffle")
            icon.name: "media-playlist-shuffle"
            onTriggered: applicationWindow().playCall("artistQueue", {artistId: page.artistId, mix: "Shuffle"})
        },
        Kirigami.Action {
            text: KI18n.i18n("Radio")
            icon.name: "radio"
            onTriggered: applicationWindow().playCall("artistQueue", {artistId: page.artistId, mix: "Radio"})
        },
        Kirigami.Action {
            visible: page.arid.length > 0
            text: page.isFavorite ? KI18n.i18n("Unfavorite") : KI18n.i18n("Favorite")
            icon.name: page.isFavorite ? "starred-symbolic" : "non-starred-symbolic"
            onTriggered: Core.call("setArtistFavorite", {arid: page.arid, favorite: !page.isFavorite})
        },
        // Concerts from setlist.fm (LIB-17), when the server has them and the artist an ARID.
        Kirigami.Action {
            visible: page.arid.length > 0 && (Core.library?.hasSetlists ?? false)
            text: KI18n.i18n("Setlists")
            tooltip: KI18n.i18n("Concerts and what was played, from setlist.fm")
            icon.name: "view-calendar-list"
            onTriggered: applicationWindow().open("SetlistsPage", {artistId: page.artistId, artistName: page.title})
        },
        // The releases the library doesn't have (LIB-16): in the menu, not the page.
        Kirigami.Action {
            text: KI18n.i18n("Want List")
            tooltip: KI18n.i18n("Releases not in your library")
            icon.name: "media-optical-audio"
            displayHint: Kirigami.DisplayHint.AlwaysHide
            onTriggered: applicationWindow().open("WantListPage", {artistId: page.artistId, artistName: page.title})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        Image {
            Layout.fillWidth: true
            Layout.preferredHeight: status === Image.Ready ? Math.min(width * 9 / 16, Kirigami.Units.gridUnit * 16) : 0
            source: page.details?.backgroundUri ?? ""
            fillMode: Image.PreserveAspectCrop
            // A banner of a wide photo: cut from the bottom, keeping the faces (usually up top).
            verticalAlignment: Image.AlignTop
            asynchronous: true
            visible: status === Image.Ready
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.details
            error: page.details ? null : page.error
            onRetry: page.load()
        }

        SectionHeading {
            text: KI18n.i18n("Popular")
            visible: (page.details?.popular.length ?? 0) > 0
        }
        Repeater {
            model: page.details?.popular.slice(0, 5) ?? []
            TrackRow {
                required property var modelData
                required property int index
                onClicked: applicationWindow().playCall("tracksQueue", {
                    title: page.details.artist.name, tracks: page.details.popular.slice(0, 5), startIndex: index})
                title: modelData.title
                subtitle: modelData.album
                imageUri: modelData.coverUri
                etag: modelData.etag
                trackId: modelData.id
            }
        }

        AlbumFlow { title: KI18n.i18n("Albums"); albums: page.details?.albums ?? []; showYear: true }
        AlbumFlow { title: KI18n.i18n("Singles and EPs"); albums: page.details?.singles ?? []; showYear: true }
        AlbumFlow { title: KI18n.i18n("Other releases"); albums: page.details?.otherReleases ?? []; showYear: true }

        SectionHeading {
            text: KI18n.i18n("Similar artists")
            visible: (page.details?.similar.length ?? 0) > 0
        }
        GridLayout {
            Layout.fillWidth: true
            columns: Math.max(1, Math.floor(width / (Kirigami.Units.gridUnit * 16)))
            columnSpacing: 0
            rowSpacing: 0
            Repeater {
                model: page.details?.similar ?? []
                ArtistRow {
                    required property var modelData
                    artist: modelData
                }
            }
        }
    }
}
