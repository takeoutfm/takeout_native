pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/** Someone in the library: photo, life and biography, then their films and shows by role. */
AppPage {
    id: page

    required property string personId
    property string name: ""
    property var person: null
    property bool loading: false
    property var error: null

    title: person?.name ?? name

    readonly property var kindNames: ({
        MoviesActing: KI18n.i18n("Movies"),
        MoviesDirecting: KI18n.i18n("Directed"),
        MoviesWriting: KI18n.i18n("Written"),
        ShowsActing: KI18n.i18n("TV"),
        ShowsDirecting: KI18n.i18n("TV, directed"),
        ShowsWriting: KI18n.i18n("TV, written"),
    })

    function load() {
        loading = true
        error = null
        Core.call("person", {personId: personId}, (result, failure) => {
            loading = false
            error = failure
            if (result) person = result
        }, page)
    }
    Component.onCompleted: load()

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.person
            error: page.person ? null : page.error
            onRetry: page.load()
        }

        RowLayout {
            Layout.fillWidth: true
            visible: !!page.person
            spacing: Kirigami.Units.largeSpacing * 2

            // Always laid out: Art loads only once it has a size, so hiding it until it had
            // loaded meant it never did. The person icon shows while loading or with no photo.
            Kirigami.ShadowedRectangle {
                Layout.preferredWidth: Kirigami.Units.gridUnit * 9
                Layout.preferredHeight: Kirigami.Units.gridUnit * 13.5
                Layout.alignment: Qt.AlignTop
                color: Kirigami.Theme.alternateBackgroundColor
                radius: Kirigami.Units.cornerRadius
                Kirigami.Icon {
                    anchors.centerIn: parent
                    width: parent.width / 2
                    height: width
                    source: "user-identity"
                    visible: photo.status !== Image.Ready
                    color: Kirigami.Theme.disabledTextColor
                }
                Art {
                    id: photo
                    anchors.fill: parent
                    url: page.person?.photoUri ?? ""
                }
            }
            ColumnLayout {
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignTop
                Kirigami.Heading {
                    Layout.fillWidth: true
                    text: page.person?.name ?? ""
                    wrapMode: Text.Wrap
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.person?.lifeSummary ?? ""
                    visible: text.length > 0
                    opacity: 0.7
                    wrapMode: Text.Wrap
                }
                QQC2.Label {
                    id: bio
                    Layout.fillWidth: true
                    property bool expanded: false
                    text: page.person?.bio ?? ""
                    visible: text.length > 0
                    wrapMode: Text.Wrap
                    maximumLineCount: expanded ? 1000 : 8
                    elide: Text.ElideRight
                    TapHandler { onTapped: bio.expanded = !bio.expanded }
                }
            }
        }

        Repeater {
            model: page.person?.credits ?? []
            VideoFlow {
                required property var modelData
                title: page.kindNames[modelData.kind] ?? modelData.kind
                cards: modelData.titles
            }
        }
    }
}
