pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.ki18n
import TakeoutFM

/**
 * A radio station: its image (streams have one) or an icon, name and description. A live
 * station shows what's on instead: its cover, the show while one is on, "Artist – Title".
 */
QQC2.ItemDelegate {
    id: tile

    required property var station
    /** What's on, for a live station (OnNow), or null. */
    property var onNow: null
    readonly property string cover: onNow ? (onNow.track.imageUri || (onNow.show?.imageUri ?? "") || station.imageUri) : station.imageUri

    padding: Kirigami.Units.smallSpacing
    onClicked: App.window.playCall("stationQueue", {stationId: station.id})

    /** A live station's page: its schedule and the shows coming up. */
    function openPage() { App.window.open("StationPage", {stationId: station.id, station: station}) }

    // Right-click opens a live station's page too.
    TapHandler {
        acceptedButtons: Qt.RightButton
        enabled: tile.station.live
        onTapped: tile.openPage()
    }
    contentItem: ColumnLayout {
        spacing: Kirigami.Units.smallSpacing

        Kirigami.ShadowedRectangle {
            Layout.fillWidth: true
            Layout.preferredHeight: width
            radius: Kirigami.Units.cornerRadius
            color: Kirigami.Theme.alternateBackgroundColor

            Kirigami.Icon {
                anchors.centerIn: parent
                width: parent.width / 3
                height: width
                source: "radio"
                visible: image.status !== Image.Ready
                color: Kirigami.Theme.disabledTextColor
            }
            Image {
                id: image
                anchors.fill: parent
                anchors.margins: Kirigami.Units.smallSpacing
                source: tile.cover
                fillMode: Image.PreserveAspectFit
                asynchronous: true
            }
        }
        RowLayout {
            Layout.fillWidth: true
            spacing: 0
            QQC2.Label {
                Layout.fillWidth: true
                text: tile.onNow?.show ? `${tile.station.name} · ${tile.onNow.show.name}` : tile.station.name
                elide: Text.ElideRight
                font.weight: Font.DemiBold
            }
            // A live station's page: its schedule and the shows coming up.
            QQC2.ToolButton {
                visible: tile.station.live
                Layout.preferredWidth: Kirigami.Units.iconSizes.small + Kirigami.Units.smallSpacing * 2
                Layout.preferredHeight: Layout.preferredWidth
                padding: Kirigami.Units.smallSpacing
                icon.name: "help-about"
                icon.width: Kirigami.Units.iconSizes.small
                icon.height: Kirigami.Units.iconSizes.small
                text: KI18n.i18n("Schedule")
                display: QQC2.AbstractButton.IconOnly
                QQC2.ToolTip.text: text
                QQC2.ToolTip.visible: hovered
                QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                onClicked: tile.openPage()
            }
        }
        QQC2.Label {
            Layout.fillWidth: true
            text: tile.onNow ? (tile.onNow.track.artist ? `${tile.onNow.track.artist} – ${tile.onNow.track.title}` : tile.onNow.track.title) : tile.station.description
            elide: Text.ElideRight
            opacity: 0.7
            visible: text.length > 0
        }
    }
}
