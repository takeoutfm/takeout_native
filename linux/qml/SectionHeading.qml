pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Layouts
import org.kde.kirigami as Kirigami

Kirigami.Heading {
    level: 2
    Layout.fillWidth: true
    Layout.topMargin: Kirigami.Units.largeSpacing
    elide: Text.ElideRight
}
