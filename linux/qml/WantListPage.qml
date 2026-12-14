pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/**
 * An artist's Want List (LIB-16, the server's /api/artists/{id}/wantlist): the releases the
 * library doesn't have, newest first, each with where to look for it: Amazon and
 * CamelCamelCamel (when MusicBrainz has an ASIN), MusicBrainz and a web search. Clicking a
 * release opens Amazon, else MusicBrainz, else the search.
 */
AppPage {
    id: page

    required property string artistId
    property string artistName: ""
    property var releases: null
    property bool loading: false
    property var error: null

    title: KI18n.i18n("Want List")

    function load() {
        loading = true
        error = null
        Core.call("wantList", {artistId: artistId}, (result, failure) => {
            loading = false
            error = failure
            if (result) releases = result
        }, page)
    }
    Component.onCompleted: load()

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        Kirigami.Heading {
            Layout.fillWidth: true
            level: 2
            text: page.artistName
            visible: text.length > 0
            elide: Text.ElideRight
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.releases
            error: page.releases ? null : page.error
            onRetry: page.load()
        }

        Kirigami.PlaceholderMessage {
            Layout.fillWidth: true
            visible: !!page.releases && page.releases.length === 0
            icon.name: "media-optical-audio"
            text: KI18n.i18n("Your library has every release the server knows of.")
        }

        Repeater {
            model: page.releases ?? []
            Kirigami.AbstractCard {
                id: card
                required property var modelData
                Layout.fillWidth: true

                showClickFeedback: true
                onClicked: Qt.openUrlExternally(modelData.amazonUri || modelData.musicBrainzUri || modelData.searchUri)

                contentItem: RowLayout {
                    spacing: Kirigami.Units.largeSpacing
                    Item {
                        Layout.preferredWidth: Kirigami.Units.gridUnit * 4
                        Layout.preferredHeight: Kirigami.Units.gridUnit * 4
                        Layout.alignment: Qt.AlignTop
                        // A placeholder under the cover: a release without one leaves the icon.
                        Rectangle {
                            anchors.fill: parent
                            radius: Kirigami.Units.cornerRadius
                            color: Kirigami.Theme.alternateBackgroundColor
                            Kirigami.Icon {
                                anchors.centerIn: parent
                                width: Kirigami.Units.iconSizes.medium
                                height: width
                                source: "media-optical-audio"
                                opacity: 0.5
                            }
                        }
                        Art {
                            anchors.fill: parent
                            url: card.modelData.coverUri
                        }
                    }
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: Kirigami.Units.smallSpacing
                        Kirigami.Heading {
                            Layout.fillWidth: true
                            level: 4
                            text: card.modelData.name
                            wrapMode: Text.Wrap
                            maximumLineCount: 2
                            elide: Text.ElideRight
                        }
                        QQC2.Label {
                            Layout.fillWidth: true
                            text: [card.modelData.year, card.modelData.type, card.modelData.country].filter(s => s).join(" · ")
                            opacity: 0.7
                            elide: Text.ElideRight
                        }
                        // Where to look for it.
                        Flow {
                            Layout.fillWidth: true
                            spacing: Kirigami.Units.largeSpacing
                            Repeater {
                                model: [
                                    {label: KI18n.i18n("Amazon"), uri: card.modelData.amazonUri},
                                    {label: KI18n.i18n("CamelCamelCamel"), uri: card.modelData.amazonUri ? card.modelData.camelUri : ""},
                                    {label: KI18n.i18n("MusicBrainz"), uri: card.modelData.musicBrainzUri},
                                    {label: KI18n.i18n("Search"), uri: card.modelData.searchUri},
                                ].filter(l => l.uri)
                                Kirigami.UrlButton {
                                    required property var modelData
                                    text: modelData.label
                                    url: modelData.uri
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
