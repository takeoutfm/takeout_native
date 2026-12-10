pragma Singleton
import QtQuick

/**
 * The app's window for any page or item: what Kirigami's App.window gives, but typed,
 * so qmllint checks the calls (open, playCall, …). Main sets it before showing its first page.
 */
QtObject {
    property Main window: null
}
