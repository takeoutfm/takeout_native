import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * An artist (LIB-6): a header (their picture, never cropped, with the name and ♥ at its foot),
 * one row of actions (Shuffle, Radio, Setlists, Want List; those that don't fit go in the
 * toolbar's ⋯), popular tracks, albums, singles, other releases and similar artists.
 */
AppPage {
    id: page

    required property string artistId
    /** What the list already knew, shown while the details load. */
    property var artist: null
    property var details: null
    property bool loading: false
    property var error: null

    readonly property string name: details?.artist.name ?? artist?.name ?? ""
    // The name is on the header: the bar shows it only once the header has scrolled away.
    title: flickable.contentY > hero.height - Kirigami.Units.gridUnit * 2 ? name : ""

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
            text: KI18n.i18n("Shuffle")
            icon.name: "media-playlist-shuffle"
            onTriggered: applicationWindow().playCall("artistQueue", {artistId: page.artistId, mix: "Shuffle"})
        },
        Kirigami.Action {
            text: KI18n.i18n("Radio")
            icon.name: "radio"
            onTriggered: applicationWindow().playCall("artistQueue", {artistId: page.artistId, mix: "Radio"})
        },
        // Concerts from setlist.fm (LIB-17), when the server has them and the artist an ARID.
        Kirigami.Action {
            visible: page.arid.length > 0 && (Core.library?.hasSetlists ?? false)
            text: KI18n.i18n("Setlists")
            tooltip: KI18n.i18n("Concerts and what was played, from setlist.fm")
            icon.name: "view-calendar-list"
            onTriggered: applicationWindow().open("SetlistsPage", {artistId: page.artistId, artistName: page.name})
        },
        // The releases the library doesn't have (LIB-16).
        Kirigami.Action {
            text: KI18n.i18n("Want List")
            tooltip: KI18n.i18n("Releases not in your library")
            icon.name: "media-optical-audio"
            onTriggered: applicationWindow().open("WantListPage", {artistId: page.artistId, artistName: page.name})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        // The background image (else their photo) full width, the name and ♥ over a fade at its foot.
        Item {
            id: hero
            Layout.fillWidth: true
            Layout.preferredHeight: Math.min(width * 9 / 16, Kirigami.Units.gridUnit * 16)
            readonly property string image: page.details ? (page.details.backgroundUri || page.details.artist.imageUri) : ""

            Rectangle {
                anchors.fill: parent
                color: Kirigami.Theme.alternateBackgroundColor
            }
            HeroImage {
                anchors.fill: parent
                url: hero.image
            }
            Rectangle {
                anchors.fill: parent
                gradient: Gradient {
                    GradientStop { position: 0.5; color: "transparent" }
                    GradientStop { position: 1; color: Qt.rgba(0, 0, 0, 0.75) }
                }
            }
            RowLayout {
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                anchors.margins: Kirigami.Units.gridUnit
                spacing: Kirigami.Units.largeSpacing
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0
                    Kirigami.Heading {
                        Layout.fillWidth: true
                        level: 1
                        text: page.name
                        color: "white"
                        wrapMode: Text.Wrap
                        maximumLineCount: 2
                        elide: Text.ElideRight
                    }
                    QQC2.Label {
                        Layout.fillWidth: true
                        visible: text.length > 0
                        text: page.details?.artist.genre ?? ""
                        color: "white"
                        opacity: 0.85
                    }
                }
                // ♥ on the artist itself, by its name
                QQC2.ToolButton {
                    visible: page.arid.length > 0
                    icon.name: page.isFavorite ? "emblem-favorite" : "emblem-favorite-symbolic"
                    icon.color: "white"
                    icon.width: Kirigami.Units.iconSizes.medium
                    icon.height: Kirigami.Units.iconSizes.medium
                    display: QQC2.AbstractButton.IconOnly
                    text: page.isFavorite ? KI18n.i18n("Remove from Favorites") : KI18n.i18n("Add to Favorites")
                    QQC2.ToolTip.text: text
                    QQC2.ToolTip.visible: hovered
                    QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                    onClicked: Core.call("setArtistFavorite", {arid: page.arid, favorite: !page.isFavorite})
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
