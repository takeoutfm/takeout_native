import QtQuick
import org.kde.kirigami as Kirigami
import TakeoutFM

/**
 * A scrollable page with the Now Playing bar as its footer (Kirigami's Page.footer), shown
 * while something is queued. The window's own footer can't hold it: Kirigami moves that left
 * by the sidebar's width.
 */
Kirigami.ScrollablePage {
    /** A page that is the player itself (a station's, while it's the one playing) hides the bar. */
    property bool hidesPlayerBar: false

    footer: MiniPlayer {
        visible: Player.hasQueue && !hidesPlayerBar
        onOpen: applicationWindow().showNowPlaying()
    }
}
