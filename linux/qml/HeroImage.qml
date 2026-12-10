pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Effects

/**
 * A header's picture, never cropped (LIB-6): the whole image fitted to the space, over a
 * blurred, dimmed copy of itself filling the rest (the sides in a wide window, above and below
 * in a narrow one), its sides faded into the blur so there's no hard seam. A fixed crop (top or
 * centre) cut off heads whenever the window and the picture were different shapes.
 */
Item {
    id: hero

    property string url: ""
    readonly property bool ready: picture.status === Image.Ready

    clip: true

    // the fill: the same picture, cropped to the space, blurred and dimmed
    Image {
        id: fill
        anchors.fill: parent
        source: hero.url
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        visible: false
    }
    MultiEffect {
        anchors.fill: parent
        source: fill
        visible: fill.status === Image.Ready
        blurEnabled: true
        blur: 1.0
        blurMax: 64
        brightness: -0.25
    }

    // the whole picture, its sides faded by the mask
    Image {
        id: picture
        anchors.fill: parent
        source: hero.url
        fillMode: Image.PreserveAspectFit
        asynchronous: true
        visible: false
    }
    Item {
        id: fade
        anchors.fill: parent
        visible: false
        layer.enabled: true
        Rectangle {
            x: (picture.width - picture.paintedWidth) / 2
            width: picture.paintedWidth
            height: parent.height
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0; color: "transparent" }
                GradientStop { position: 0.06; color: "white" }
                GradientStop { position: 0.94; color: "white" }
                GradientStop { position: 1; color: "transparent" }
            }
        }
    }
    MultiEffect {
        anchors.fill: parent
        source: picture
        visible: hero.ready
        maskEnabled: true
        maskSource: fade
    }
}
