pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Window
import org.kde.kirigami as Kirigami
import TakeoutFM

/**
 * A scrollable page with the Now Playing bar as its footer (Kirigami's Page.footer), shown
 * while something is queued. The window's own footer can't hold it: Kirigami moves that left
 * by the sidebar's width.
 */
Kirigami.ScrollablePage {
    id: appPage

    /** A page that is the player itself (a station's, while it's the one playing) hides the bar. */
    property bool hidesPlayerBar: false

    /**
     * On screen: the page the stack shows, in a window that isn't minimized. A page under a
     * pushed one (Now Playing, a station) stays `visible` in Kirigami's single column, so a
     * timer that keeps the page current (keeping-current.md) runs on this instead.
     */
    readonly property bool onScreen: visible && isCurrentPage
        && (Window.window?.visibility ?? Window.Windowed) !== Window.Minimized

    footer: MiniPlayer {
        visible: Player.hasQueue && !appPage.hidesPlayerBar
        onOpen: App.window.showNowPlaying()
    }
}
