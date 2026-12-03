import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * A setlist (LIB-17): a show's songs ([setlistId], /api/setlists/{id}) or the typical setlist
 * of an artist's current tour ([tourArtistId], /api/artists/{id}/tour: the songs played at half
 * or more of its recent shows, with how many played each). Songs in the library play the
 * setlist from there (a medley is a row per track); tape and songs not in the library are
 * greyed out. Encores have their own headings.
 */
AppPage {
    id: page

    property string setlistId: ""
    property string tourArtistId: ""
    property string artistName: ""
    readonly property bool isTour: tourArtistId.length > 0
    /** SetlistDetails, or TourSetlist for the tour. */
    property var setlist: null
    /** The tour has no recent shows with setlists. */
    property bool noTour: false
    property bool loading: false
    property var error: null

    readonly property var show: isTour ? null : setlist?.show
    title: isTour ? (setlist?.tour || KI18n.i18n("Tour Setlist")) : (show?.venue ?? KI18n.i18n("Setlist"))

    function load() {
        loading = true
        error = null
        const name = isTour ? "tourSetlist" : "setlist"
        const args = isTour ? {artistId: tourArtistId} : {setlistId: setlistId}
        Core.call(name, args, (result, failure) => {
            loading = false
            error = failure
            setlist = result ?? null
            noTour = isTour && !failure && !result
        })
    }
    Component.onCompleted: load()

    function play(index) {
        if (isTour) applicationWindow().playCall("tourQueue", {artistId: tourArtistId, startIndex: index})
        else applicationWindow().playCall("setlistQueue", {setlistId: setlistId, startIndex: index})
    }

    readonly property int matched: (isTour ? setlist?.matched : show?.matched) ?? 0
    readonly property int total: (isTour ? setlist?.total : show?.songs) ?? 0

    actions: [
        Kirigami.Action {
            visible: page.matched > 0
            text: KI18n.i18n("Play")
            icon.name: "media-playback-start"
            onTriggered: page.play(0)
        },
        Kirigami.Action {
            visible: !page.isTour && !!page.setlist?.artistId
            text: KI18n.i18n("Tour Setlist")
            icon.name: "view-calendar-list"
            displayHint: Kirigami.DisplayHint.AlwaysHide
            onTriggered: applicationWindow().open("SetlistPage", {tourArtistId: page.setlist.artistId, artistName: page.setlist.artistName})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        Image {
            Layout.fillWidth: true
            Layout.preferredHeight: status === Image.Ready ? Math.min(width * 9 / 16, Kirigami.Units.gridUnit * 14) : 0
            source: page.setlist ? (page.setlist.backgroundUri || page.setlist.imageUri) : ""
            fillMode: Image.PreserveAspectCrop
            verticalAlignment: Image.AlignTop
            asynchronous: true
            visible: status === Image.Ready
        }

        ColumnLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.smallSpacing
            visible: !!page.setlist
            Kirigami.Heading {
                Layout.fillWidth: true
                level: 1
                text: page.title
                wrapMode: Text.Wrap
            }
            QQC2.Label {
                Layout.fillWidth: true
                text: page.isTour
                    ? (page.setlist?.shows === 1
                        ? KI18n.i18n("%1 · typical setlist from 1 show, %2", page.setlist?.artistName ?? "", page.setlist?.datesText ?? "")
                        : KI18n.i18n("%1 · typical setlist from %2 shows, %3. Songs played at half or more of them, in their usual order.",
                            page.setlist?.artistName ?? "", page.setlist?.shows ?? 0, page.setlist?.datesText ?? ""))
                    : [page.setlist?.artistName, page.show?.dayText].filter(s => s).join(" · ")
                wrapMode: Text.Wrap
            }
            QQC2.Label {
                Layout.fillWidth: true
                visible: text.length > 0
                text: page.isTour ? "" : [page.show?.place, page.show?.tour].filter(s => s).join(" · ")
                opacity: 0.7
                wrapMode: Text.Wrap
            }
            QQC2.Label {
                Layout.fillWidth: true
                visible: text.length > 0
                text: page.isTour ? "" : (page.setlist?.info ?? "")
                opacity: 0.7
                wrapMode: Text.Wrap
            }
            QQC2.Label {
                visible: page.total > 0
                text: KI18n.i18n("%1 of %2 songs in your library", page.matched, page.total)
                opacity: 0.7
                font: Kirigami.Theme.smallFont
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.setlist
            error: page.setlist || page.error?.status === 502 ? null : page.error
            onRetry: page.load()
        }

        Kirigami.PlaceholderMessage {
            Layout.fillWidth: true
            visible: !page.loading && (page.noTour || page.error?.status === 502
                || (!!page.setlist && !page.isTour && page.total === 0))
            icon.name: "view-calendar-list"
            text: page.error?.status === 502 ? KI18n.i18n("setlist.fm is unavailable right now.")
                : page.noTour ? KI18n.i18n("No recent shows with setlists.")
                : KI18n.i18n("No songs have been added for this show yet.")
        }

        Repeater {
            model: page.setlist?.songs ?? []
            ColumnLayout {
                id: song
                required property var modelData
                required property int index
                readonly property var previous: index > 0 ? page.setlist.songs[index - 1] : null
                Layout.fillWidth: true
                spacing: 0

                SectionHeading {
                    visible: song.modelData.encore !== (song.previous?.encore ?? 0)
                    level: 4
                    text: song.modelData.encore > 1 ? KI18n.i18n("Encore %1", song.modelData.encore) : KI18n.i18n("Encore")
                }
                // Not played: tape, or not in the library.
                TrackRow {
                    visible: song.modelData.tracks.length === 0
                    enabled: false
                    number: song.modelData.num > 0 ? String(song.modelData.num) : ""
                    title: song.modelData.name
                    subtitle: [song.modelData.tape ? KI18n.i18n("Tape") : KI18n.i18n("Not in library"), song.modelData.detail]
                        .filter(s => s).join(" · ")
                }
                Repeater {
                    model: song.modelData.tracks
                    TrackRow {
                        required property var modelData
                        required property int index
                        onClicked: page.play(song.modelData.queueIndex + index)
                        number: index === 0 && song.modelData.num > 0 ? String(song.modelData.num) : " "
                        imageUri: modelData.coverUri
                        etag: modelData.etag
                        trackId: modelData.id
                        title: modelData.title
                        subtitle: [modelData.album, song.modelData.detail].filter(s => s).join(" · ")
                    }
                }
            }
        }

        // setlist.fm's terms ask for credit and a link to the source.
        Kirigami.UrlButton {
            visible: !!page.setlist
            readonly property string source: (page.isTour ? page.setlist?.url : page.show?.url) ?? ""
            text: source ? KI18n.i18n("Source: %1 on setlist.fm", page.setlist?.artistName ?? "") : KI18n.i18n("Source: setlist.fm")
            url: source || "https://www.setlist.fm"
        }
    }
}
