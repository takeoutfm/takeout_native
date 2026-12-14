pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.ki18n
import TakeoutFM

/**
 * A movie or show's poster (an episode's still when [wide]) and title; opens it. On Continue
 * Watching (a card with an ETag) it has a menu, by ⋮, right-click, a long press or the Menu key,
 * to remove it from the row (VIDEO-12).
 */
QQC2.ItemDelegate {
    id: tile

    /** A VideoCard. */
    required property var card
    property bool wide: false
    readonly property bool removable: (card.etag ?? "") !== ""

    /** Remove from Continue Watching was chosen. */
    signal removeRequested()

    TapHandler {
        acceptedButtons: Qt.RightButton
        enabled: tile.removable
        onTapped: menu.popup()
    }
    onPressAndHold: if (removable) menu.popup()
    Keys.onMenuPressed: if (removable) menu.popup()
    QQC2.Menu {
        id: menu
        QQC2.MenuItem {
            text: KI18n.i18n("Remove from Continue Watching")
            icon.name: "list-remove"
            onTriggered: tile.removeRequested()
        }
    }

    padding: Kirigami.Units.smallSpacing
    onClicked: App.window.open("VideoPage", {videoId: card.id, card: card})

    contentItem: ColumnLayout {
        spacing: Kirigami.Units.smallSpacing

        Kirigami.ShadowedRectangle {
            Layout.fillWidth: true
            Layout.preferredHeight: tile.wide ? width * 9 / 16 : width * 3 / 2
            radius: Kirigami.Units.cornerRadius
            color: Kirigami.Theme.alternateBackgroundColor
            shadow.size: Kirigami.Units.smallSpacing
            shadow.color: Qt.rgba(0, 0, 0, 0.2)
            clip: true

            Kirigami.Icon {
                anchors.centerIn: parent
                width: parent.width / 3
                height: width
                source: "video-x-generic"
                visible: poster.status !== Image.Ready
                color: Kirigami.Theme.disabledTextColor
            }
            Art {
                id: poster
                anchors.fill: parent
                url: tile.wide ? (tile.card.backdropUri || tile.card.posterUri) : (tile.card.posterUri || tile.card.backdropUri)
                fillMode: Image.PreserveAspectCrop
            }
            // How much has been watched (Continue Watching).
            Rectangle {
                visible: tile.card.progress !== null && tile.card.progress !== undefined
                anchors.left: parent.left
                anchors.bottom: parent.bottom
                height: Kirigami.Units.smallSpacing
                width: parent.width * (tile.card.progress ?? 0)
                color: Kirigami.Theme.highlightColor
            }
        }
        RowLayout {
            Layout.fillWidth: true
            QQC2.Label {
                Layout.fillWidth: true
                text: tile.card.title
                elide: Text.ElideRight
                font.weight: Font.DemiBold
            }
            QQC2.ToolButton {
                visible: tile.removable
                icon.name: "overflow-menu"
                display: QQC2.AbstractButton.IconOnly
                text: KI18n.i18n("More")
                QQC2.ToolTip.text: text
                QQC2.ToolTip.visible: hovered
                QQC2.ToolTip.delay: Kirigami.Units.toolTipDelay
                implicitHeight: Kirigami.Units.iconSizes.small + Kirigami.Units.smallSpacing * 2
                implicitWidth: implicitHeight
                onClicked: menu.popup(this, 0, height)
            }
        }
    }
}
