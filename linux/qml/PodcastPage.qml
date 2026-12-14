pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls as QQC2
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import TakeoutFM
import org.kde.ki18n

/** A podcast: its cover and description, subscribe, and episodes that resume where they were left. */
AppPage {
    id: page

    required property string seriesId
    /** What the tile already knew, shown while the details load. */
    property var series: null
    property var details: null
    property bool loading: false
    property var error: null

    readonly property var shown: details?.series ?? series
    // Following the core (decision 017): Subscribe and playback change these without a reload.
    readonly property bool subscribed: Core.podcastSubscriptions
        ? Core.podcastSubscriptions.some(s => s.id === seriesId) : (details?.subscribed ?? false)
    title: shown?.title ?? ""

    function load() {
        loading = true
        error = null
        Core.call("podcastDetails", {seriesId: seriesId}, (result, failure) => {
            loading = false
            error = failure
            if (result) details = result
        }, page)
    }
    Component.onCompleted: load()

    /** A feed's HTML description as plain text (rendering it would also fetch its images). */
    function plain(html) {
        const entities = {amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'", nbsp: " "}
        return html.replace(/<\/p>|<br\s*\/?>/gi, "\n").replace(/<[^>]*>/g, "")
            .replace(/&(#\d+|\w+);/g, (m, e) => e[0] === "#" ? String.fromCharCode(parseInt(e.slice(1))) : (entities[e] ?? m))
            .trim()
    }

    /** "12 min left", "Played", or the date. */
    function status(episode) {
        const progress = Core.episodeProgress[episode.eid]
        if (progress?.type === "Complete") return KI18n.i18n("Played")
        if (progress?.type === "Started") return KI18n.i18n("%1 min left", progress.minutesLeft)
        return ""
    }

    actions: [
        Kirigami.Action {
            visible: !!page.details
            text: page.subscribed ? KI18n.i18n("Unsubscribe") : KI18n.i18n("Subscribe")
            icon.name: page.subscribed ? "list-remove" : "list-add"
            onTriggered: Core.call("setSubscribed", {seriesId: page.seriesId, subscribed: !page.subscribed})
        }
    ]

    ColumnLayout {
        spacing: Kirigami.Units.largeSpacing

        RowLayout {
            Layout.fillWidth: true
            spacing: Kirigami.Units.largeSpacing * 2

            Art {
                Layout.preferredWidth: Kirigami.Units.gridUnit * 10
                Layout.preferredHeight: Kirigami.Units.gridUnit * 10
                Layout.alignment: Qt.AlignTop
                url: page.shown?.imageUri ?? ""
                fillMode: Image.PreserveAspectFit
            }
            ColumnLayout {
                Layout.fillWidth: true
                Kirigami.Heading {
                    Layout.fillWidth: true
                    text: page.shown?.title ?? ""
                    wrapMode: Text.Wrap
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.shown?.author ?? ""
                    opacity: 0.8
                }
                QQC2.Label {
                    Layout.fillWidth: true
                    text: page.plain(page.shown?.description ?? "")
                    wrapMode: Text.Wrap
                    maximumLineCount: 6
                    elide: Text.ElideRight
                    textFormat: Text.PlainText
                    opacity: 0.8
                }
            }
        }

        LoadState {
            Layout.alignment: Qt.AlignHCenter
            loading: page.loading && !page.details
            error: page.details ? null : page.error
            onRetry: page.load()
        }

        Repeater {
            model: page.details?.episodes ?? []
            TrackRow {
                id: episodeRow
                required property var modelData
                required property int index
                title: modelData.title
                subtitle: [modelData.date.slice(0, 10), page.status(modelData)].filter(s => s.length > 0).join(" · ")
                readonly property var queueArgs: ({
                    title: page.shown?.title ?? "", imageUri: page.shown?.imageUri ?? "",
                    episodes: page.details.episodes, startIndex: index})
                onClicked: App.window.open("PodcastEpisodePage", {
                    seriesId: page.seriesId, episodeId: modelData.id, details: page.details})
                // Episodes' progress and downloads are keyed by their GUID.
                etag: modelData.eid
                trailing: RowLayout {
                    QQC2.ToolButton {
                        visible: !episodeRow.download
                        icon.name: "download"
                        text: KI18n.i18n("Download")
                        display: QQC2.AbstractButton.IconOnly
                        QQC2.ToolTip.text: text
                        QQC2.ToolTip.visible: hovered
                        onClicked: App.window.downloadCall("episodesQueue", episodeRow.queueArgs, episodeRow.index)
                    }
                    QQC2.ToolButton {
                        icon.name: "media-playback-start"
                        text: KI18n.i18n("Play")
                        display: QQC2.AbstractButton.IconOnly
                        QQC2.ToolTip.text: text
                        QQC2.ToolTip.visible: hovered
                        onClicked: App.window.playCall("episodesQueue", episodeRow.queueArgs)
                    }
                }
            }
        }
    }
}
