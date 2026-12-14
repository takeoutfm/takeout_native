import SwiftUI
import Shared

// Podcasts "ps-", episodes "pe-". Episodes play in the music player and resume where they were
// left (progress keyed by the episode's GUID, synced like video). Kotlin's `description` is
// `description_` here.

/**
 * Subscribed podcasts, or every podcast on the server. The subscribed ones are the shared
 * core's current list, so subscribing on a podcast's page shows here at once.
 */
struct PodcastsView: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage("podcastsShowAll") private var showAll = false
    /** The first load of the subscriptions failed, with nothing to show. */
    @State private var failed = false

    var body: some View {
        Group {
            if showAll {
                Loaded(load: { try await model.calls.podcasts(subscribedOnly: false) }) { grid($0) }
            } else if let series = model.subscribedPodcasts {
                grid(series)
            } else if failed {
                ContentUnavailableView("Couldn't load this", systemImage: "wifi.exclamationmark")
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // Each visit asks the server again (another app may have changed them).
        .task(id: showAll) {
            guard !showAll else { return }
            do {
                _ = try await model.calls.podcasts(subscribedOnly: true)
                failed = false
            } catch {
                failed = model.subscribedPodcasts == nil
            }
        }
        .navigationTitle("Podcasts")
        .toolbar {
            Picker("Show", selection: $showAll) {
                Text("Subscribed").tag(false)
                Text("All").tag(true)
            }
            .pickerStyle(.segmented)
        }
    }

    @ViewBuilder
    private func grid(_ series: [PodcastSeries]) -> some View {
        if series.isEmpty {
            ContentUnavailableView {
                Label(showAll ? "No Podcasts" : "No Subscriptions", systemImage: "antenna.radiowaves.left.and.right")
            } actions: {
                if !showAll { Button("Show All Podcasts") { showAll = true }.buttonStyle(.bordered) }
            }
        } else {
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 160), spacing: 20)], spacing: 24) {
                    ForEach(series, id: \.id) { s in
                        NavigationLink(value: Route.podcast(s.id)) { PodcastCard(series: s) }
                            .buttonStyle(.plain)
                    }
                }
                .padding(20)
            }
        }
    }
}

/**
 * Where each episode stands (`TakeoutProgress.offsets`): playing and marking played update it
 * in the shared core, and the episode views watching this redraw. Its own object, not
 * AppModel's, as it changes every few seconds while an episode plays.
 */
@MainActor
final class EpisodeOffsets: ObservableObject {
    @Published var offsets: [String: ApiOffset] = [:]
    private let calls: SwiftCalls

    init(calls: SwiftCalls) { self.calls = calls }

    /** The episode with GUID [eid]: not started, "N min left", or played. */
    func progress(_ eid: String) -> EpisodeProgress { calls.episodeProgress(offset: offsets[eid]) }
}

struct PodcastCard: View {
    let series: PodcastSeries

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Artwork(url: series.imageUri, symbol: "antenna.radiowaves.left.and.right")
                .aspectRatio(1, contentMode: .fit)
            Text(series.title).font(.headline).lineLimit(1)
            Text(series.author).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
        }
    }
}

/**
 * A podcast: Subscribe, and its episodes newest first with where you are in each. Whether it's
 * subscribed and where each episode stands come from the shared core's state, so they change
 * as you subscribe, play or mark episodes, without loading the page again.
 */
struct PodcastView: View {
    let seriesId: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Loaded(id: seriesId, load: { try await model.calls.podcastDetails(seriesId: seriesId) }) { details in
            PodcastPage(details: details, offsets: model.episodeOffsets)
        }
    }
}

private struct PodcastPage: View {
    let details: PodcastDetails
    @ObservedObject var offsets: EpisodeOffsets
    @EnvironmentObject private var model: AppModel

    private var subscribed: Bool {
        model.subscribedPodcasts.map { list in list.contains { $0.id == details.series.id } } ?? details.subscribed
    }

    var body: some View {
        List {
            HeaderStack(alignment: .top) {
                Artwork(url: details.series.imageUri, symbol: "antenna.radiowaves.left.and.right")
                    .frame(width: 180, height: 180)
                VStack(alignment: .leading, spacing: 8) {
                    Text(details.series.title).font(.largeTitle.bold())
                    Text(details.series.author).font(.title3).foregroundStyle(.secondary)
                    // Feeds often give HTML here, as in episodes' notes.
                    Text(ShowNotes.plain(details.series.description_)).lineLimit(5).foregroundStyle(.secondary)
                    FlowRow {
                        Button { play(0) } label: { Label("Play Latest", systemImage: "play.fill") }
                            .buttonStyle(.borderedProminent)
                            .disabled(details.episodes.isEmpty)
                        Button(subscribed ? "Unsubscribe" : "Subscribe", action: toggleSubscribed)
                    }
                    .buttonStyle(.bordered)
                    // In a List row a Label takes the row's look: a wide gap and an accent icon, unseen on Play.
                    .labelStyle(.titleAndIcon)
                    .padding(.top, 4)
                }
            }
            .padding(.vertical, 12)
            ForEach(Array(details.episodes.enumerated()), id: \.offset) { index, episode in
                HStack(alignment: .top) {
                    NavigationLink(value: Route.podcastEpisode(seriesId: details.series.id, episodeId: episode.id)) {
                        EpisodeRow(episode: episode, progress: offsets.progress(episode.eid)).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    Button { play(index) } label: { Image(systemName: "play.circle").font(.title) }
                        .buttonStyle(.borderless)
                        .help("Play")
                }
                .contextMenu {
                    Button("Play") { play(index) }
                    let played = offsets.progress(episode.eid) is EpisodeProgressComplete
                    Button(played ? "Mark as Not Played" : "Mark as Played") { mark(episode, played: !played) }
                }
            }
        }
        .navigationTitle(details.series.title)
    }

    private func play(_ index: Int) {
        let d = details
        model.play {
            try await model.calls.episodesQueue(title: d.series.title, imageUri: d.series.imageUri, episodes: d.episodes, startIndex: Int32(index))
        }
    }

    private func mark(_ episode: PodcastEpisode, played: Bool) {
        Task {
            do {
                try await model.calls.markPlayed(eid: episode.eid, played: played)
            } catch {
                NSLog("Mark played failed: \(error)")
            }
        }
    }

    /** The shared core shows the change at once, and undoes it if the server refuses. */
    private func toggleSubscribed() {
        let wanted = !subscribed
        Task {
            do {
                try await model.calls.setSubscribed(seriesId: details.series.id, subscribed: wanted)
            } catch {
                model.show(wanted ? "Couldn't subscribe" : "Couldn't unsubscribe")
            }
        }
    }
}

private struct EpisodeRow: View {
    let episode: PodcastEpisode
    let progress: EpisodeProgress

    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var sizeClass
    private var narrow: Bool { sizeClass == .compact }
    #else
    private let narrow = false
    #endif

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if narrow {
                // The iPhone: the title gets the width, the progress goes by the date.
                Text(episode.title).font(.headline).lineLimit(2)
                HStack {
                    Text(date).font(.subheadline).foregroundStyle(.secondary)
                    Spacer()
                    status.font(.subheadline)
                    DownloadBadge(etag: episode.eid)
                }
            } else {
                HStack {
                    Text(episode.title).font(.headline).lineLimit(1)
                    Spacer()
                    status
                    DownloadBadge(etag: episode.eid)
                }
                Text(date).font(.subheadline).foregroundStyle(.secondary)
            }
            Text(ShowNotes.plain(episode.description_)).foregroundStyle(.secondary).lineLimit(2)
        }
        .padding(.vertical, 4)
    }

    private var status: some View { EpisodeStatus(progress: progress) }
    private var date: String { published(episode.date) }
}

/** "12 min left" with a bar, "Played", or nothing when not started. */
private struct EpisodeStatus: View {
    let progress: EpisodeProgress

    var body: some View {
        if let started = progress as? EpisodeProgressStarted {
            HStack(spacing: 6) {
                ProgressView(value: Double(started.fraction)).frame(width: 60)
                Text("\(started.minutesLeft) min left").foregroundStyle(.secondary)
            }
        } else if progress is EpisodeProgressComplete {
            Label("Played", systemImage: "checkmark.circle").foregroundStyle(.secondary)
        }
    }
}

/** An episode's ISO publish date, e.g. "Oct 27, 2026". */
private func published(_ iso: String) -> String {
    let parsed = ISO8601DateFormatter().date(from: iso)
        ?? ISO8601DateFormatter().date(from: String(iso.prefix(10)) + "T00:00:00Z")
    return parsed?.formatted(date: .abbreviated, time: .omitted) ?? iso
}

/**
 * An episode: its art, title, podcast (a link back), date and progress; Play / Resume and
 * Start Over, Mark as Played; the show notes (links open in the browser); then the older and
 * newer episode. As the phone's episode page, without downloads.
 */
struct PodcastEpisodeView: View {
    let seriesId: String
    let episodeId: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Loaded(id: episodeId, load: { try await model.calls.podcastDetails(seriesId: seriesId) }) { details in
            if let index = details.episodes.firstIndex(where: { $0.id == episodeId }) {
                EpisodePage(details: details, index: index, offsets: model.episodeOffsets)
            } else {
                ContentUnavailableView("Episode not found", systemImage: "antenna.radiowaves.left.and.right")
            }
        }
    }
}

/** Where the episode stands follows the shared core's progress: playing and marking show at once. */
private struct EpisodePage: View {
    let details: PodcastDetails
    let index: Int
    @ObservedObject var offsets: EpisodeOffsets
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var cache: MediaCache

    var body: some View { page(details, index) }

    private func page(_ details: PodcastDetails, _ index: Int) -> some View {
        let series = details.series
        let episode = details.episodes[index]
        let progress = offsets.progress(episode.eid)
        let started = progress as? EpisodeProgressStarted
        let played = progress is EpisodeProgressComplete
        // Listed newest first: the previous episode is the older one.
        let older = details.episodes.indices.contains(index + 1) ? details.episodes[index + 1] : nil
        let newer = index > 0 ? details.episodes[index - 1] : nil
        return ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HeaderStack(alignment: .top) {
                    // Episode art is often wide (a video still): shown whole.
                    Artwork(url: episode.imageUri.isEmpty ? series.imageUri : episode.imageUri,
                            symbol: "antenna.radiowaves.left.and.right", fit: true)
                        .frame(width: 260)
                        .frame(maxHeight: 260)
                    VStack(alignment: .leading, spacing: 8) {
                        Text(episode.title).font(.title.bold()).lineLimit(4)
                            .fixedSize(horizontal: false, vertical: true)
                        NavigationLink(value: Route.podcast(series.id)) {
                            Text(series.title).font(.title2).foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                        HStack {
                            Text(published(episode.date)).foregroundStyle(.secondary)
                            EpisodeStatus(progress: progress)
                        }
                        FlowRow {
                            Button { play(details, index, fromStart: false) } label: {
                                Label(started != nil ? "Resume" : "Play", systemImage: "play.fill")
                            }
                            .buttonStyle(.borderedProminent)
                            if started != nil {
                                Button { play(details, index, fromStart: true) } label: {
                                    Label("Start Over", systemImage: "arrow.counterclockwise")
                                }
                            }
                            Button { mark(episode, played: !played) } label: {
                                Label(played ? "Mark as Not Played" : "Mark as Played",
                                      systemImage: played ? "circle" : "checkmark.circle")
                            }
                            DownloadButton(etags: [episode.eid]) {
                                Task {
                                    guard let queue = try? await model.calls.episodesQueue(
                                        title: series.title, imageUri: series.imageUri,
                                        episodes: details.episodes, startIndex: Int32(index)
                                    ) else { return }
                                    cache.download(queue, only: [queue.items[index]])
                                }
                            }
                        }
                        .buttonStyle(.bordered)
                        .controlSize(.large)
                        .padding(.top, 4)
                    }
                }
                if !episode.description_.isEmpty {
                    Text(ShowNotes.attributed(episode.description_))
                        .textSelection(.enabled)
                        .frame(maxWidth: 760, alignment: .leading)
                }
                FlowRow {
                    if let older {
                        NavigationLink(value: Route.podcastEpisode(seriesId: series.id, episodeId: older.id)) {
                            Label("Previous Episode", systemImage: "chevron.left")
                        }
                    }
                    if let newer {
                        NavigationLink(value: Route.podcastEpisode(seriesId: series.id, episodeId: newer.id)) {
                            Label("Next Episode", systemImage: "chevron.right")
                        }
                    }
                }
                .buttonStyle(.bordered)
            }
            .padding(24)
        }
        .navigationTitle(series.title)
    }

    private func play(_ details: PodcastDetails, _ index: Int, fromStart: Bool) {
        model.play(from: fromStart ? index : nil) {
            try await model.calls.episodesQueue(
                title: details.series.title, imageUri: details.series.imageUri,
                episodes: details.episodes, startIndex: Int32(index)
            )
        }
    }

    private func mark(_ episode: PodcastEpisode, played: Bool) {
        Task {
            do {
                try await model.calls.markPlayed(eid: episode.eid, played: played)
            } catch {
                NSLog("Mark played failed: \(error)")
            }
        }
    }
}

/** A feed's show notes: HTML (or plain text with line breaks) as styled text, or plain text. */
enum ShowNotes {
    @MainActor private static var cache: [String: AttributedString] = [:]

    /** With paragraphs and links (which open in the browser), in the system font. */
    @MainActor
    static func attributed(_ notes: String) -> AttributedString {
        if let cached = cache[notes] { return cached }
        let html = notes.contains("<") ? notes : notes
            .replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: "\n", with: "<br>")
        // Sized like body text (13 pt on the Mac, 17 on iOS), in the system font and colour.
        #if os(macOS)
        let size = 13
        #else
        let size = 17
        #endif
        let styled = "<div style=\"font-family: -apple-system; font-size: \(size)px\">\(html)</div>"
        var result = AttributedString(notes)
        if let data = styled.data(using: .utf8),
           let parsed = try? NSAttributedString(
               data: data,
               options: [.documentType: NSAttributedString.DocumentType.html, .characterEncoding: String.Encoding.utf8.rawValue],
               documentAttributes: nil
           ),
           var converted = try? Self.convert(parsed) {
            // The parser sets black text (and its font); drop them to follow light / dark mode.
            #if os(macOS)
            converted.appKit.foregroundColor = nil
            #else
            converted.uiKit.foregroundColor = nil
            #endif
            converted.foregroundColor = nil
            converted.font = nil
            result = converted
        }
        cache[notes] = result
        return result
    }

    private static func convert(_ parsed: NSAttributedString) throws -> AttributedString {
        #if os(macOS)
        try AttributedString(parsed, including: \.appKit)
        #else
        try AttributedString(parsed, including: \.uiKit)
        #endif
    }

    /** Tags dropped and entities decoded, for one- or two-line previews. */
    static func plain(_ notes: String) -> String {
        guard notes.contains("<") || notes.contains("&") else { return notes }
        var text = notes.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
        for (entity, char) in ["&amp;": "&", "&lt;": "<", "&gt;": ">", "&quot;": "\"", "&#39;": "'", "&nbsp;": " "] {
            text = text.replacingOccurrences(of: entity, with: char)
        }
        return text.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }
}
