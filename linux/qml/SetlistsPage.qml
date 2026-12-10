pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * An artist's shows from setlist.fm (LIB-17, the server's /api/artists/{id}/setlists), newest
 * first: a search by city, venue and year, then each show's date, venue, place and tour and how
 * many of its songs are in the library. Tour Setlist (the page's action) is what the current
 * tour usually plays. More pages load only when asked for: setlist.fm has a daily limit.
 */
AppPage {
    id: page

    required property string artistId
    property string artistName: ""
    property var shows: []
    property int pageNum: 0
    property int pages: 1
    property string url: ""
    /** The search shown (SetlistSearch); empty fields aren't searched. */
    property var search: ({city: "", venue: "", year: ""})
    readonly property bool searched: !!(search.city || search.venue || search.year)
    property bool loading: false
    property var error: null
    readonly property bool hasMore: pageNum >= 1 && pageNum < pages

    title: KI18n.i18n("Setlists")

    function load(newSearch, num) {
        if (num === 1) {
            search = newSearch
            shows = []
            url = ""
        }
        loading = true
        error = null
        const asked = search
        Core.call("setlists", {artistId: artistId, page: num, search: search}, (result, failure) => {
            if (asked !== page.search) return // a newer search took its place
            loading = false
            // 404: no shows for this artist, or none found
            error = failure?.status === 404 ? null : failure
            if (result) {
                shows = num === 1 ? result.shows : shows.concat(result.shows)
                pageNum = result.page
                pages = result.pages
                if (result.url) url = result.url
            }
        }, page)
    }
    function searchNow() {
        load({city: cityField.text.trim(), venue: venueField.text.trim(), year: yearField.text.trim()}, 1)
    }
    Component.onCompleted: load(search, 1)

    actions: [
        Kirigami.Action {
            text: KI18n.i18n("Tour Setlist")
            tooltip: KI18n.i18n("What the current tour usually plays")
            icon.name: "view-calendar-list"
            onTriggered: App.window.open("SetlistPage", {tourArtistId: page.artistId, artistName: page.artistName})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        Kirigami.Heading {
            Layout.fillWidth: true
            level: 2
            text: page.artistName
            visible: text.length > 0
            elide: Text.ElideRight
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.smallSpacing
            QQC2.TextField {
                id: cityField
                Layout.fillWidth: true
                placeholderText: KI18n.i18n("City")
                onAccepted: page.searchNow()
            }
            QQC2.TextField {
                id: venueField
                Layout.fillWidth: true
                placeholderText: KI18n.i18n("Venue")
                onAccepted: page.searchNow()
            }
            QQC2.TextField {
                id: yearField
                Layout.preferredWidth: Kirigami.Units.gridUnit * 5
                placeholderText: KI18n.i18n("Year")
                inputMethodHints: Qt.ImhDigitsOnly
                validator: RegularExpressionValidator { regularExpression: /[0-9]{0,4}/ }
                onAccepted: page.searchNow()
            }
            QQC2.Button {
                text: KI18n.i18n("Search")
                icon.name: "search"
                onClicked: page.searchNow()
            }
            QQC2.Button {
                visible: page.searched
                text: KI18n.i18n("Clear")
                icon.name: "edit-clear"
                onClicked: {
                    cityField.clear()
                    venueField.clear()
                    yearField.clear()
                    page.load({city: "", venue: "", year: ""}, 1)
                }
            }
        }

        Repeater {
            model: page.shows
            QQC2.ItemDelegate {
                id: row
                required property var modelData
                Layout.fillWidth: true
                onClicked: App.window.open("SetlistPage", {setlistId: modelData.id})
                contentItem: RowLayout {
                    spacing: Kirigami.Units.largeSpacing
                    QQC2.Label {
                        text: row.modelData.dateText
                        opacity: 0.7
                        Layout.preferredWidth: Kirigami.Units.gridUnit * 7
                    }
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 0
                        QQC2.Label {
                            Layout.fillWidth: true
                            text: row.modelData.venue
                            elide: Text.ElideRight
                        }
                        QQC2.Label {
                            Layout.fillWidth: true
                            text: [row.modelData.place, row.modelData.tour].filter(s => s).join(" · ")
                            opacity: 0.7
                            elide: Text.ElideRight
                        }
                    }
                    QQC2.Label {
                        text: row.modelData.songs > 0
                            ? KI18n.i18n("%1 of %2", row.modelData.matched, row.modelData.songs)
                            : KI18n.i18n("No songs yet")
                        opacity: 0.7
                    }
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading
            error: page.error?.status === 502 ? null : page.error
            onRetry: page.searchNow()
        }

        Kirigami.PlaceholderMessage {
            Layout.fillWidth: true
            visible: !page.loading && (page.error?.status === 502 || page.error?.status === 400
                || (!page.error && page.shows.length === 0))
            icon.name: "view-calendar-list"
            text: page.error?.status === 502 ? KI18n.i18n("setlist.fm is unavailable right now.")
                : page.error?.status === 400 ? KI18n.i18n("Check the search: a year is 1900 to next year.")
                : page.searched ? KI18n.i18n("No shows found.") : KI18n.i18n("No shows yet.")
        }

        QQC2.Button {
            Layout.alignment: Qt.AlignHCenter
            visible: page.hasMore && !page.loading
            text: KI18n.i18n("More Shows")
            onClicked: page.load(page.search, page.pageNum + 1)
        }

        // setlist.fm's terms ask for credit and a link to the source.
        Kirigami.UrlButton {
            text: page.url ? KI18n.i18n("Source: %1 setlists on setlist.fm", page.artistName) : KI18n.i18n("Source: setlist.fm")
            url: page.url || "https://www.setlist.fm"
        }
    }
}
