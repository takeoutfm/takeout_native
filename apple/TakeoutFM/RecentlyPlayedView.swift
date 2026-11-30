import SwiftUI
import Shared

/**
 * The queues played on this device, newest first (clicking one resumes it where it was left;
 * a live station tunes in again),
 * then Stream History (RADIO-5): the songs heard on live streams, as the phone lists them.
 */
struct RecentlyPlayedView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var player: AudioPlayer
    @State private var confirmClear = false

    var body: some View {
        Group {
            if model.recentlyPlayed.isEmpty && model.streamSongs.isEmpty {
                ContentUnavailableView("Nothing Played Yet", systemImage: "clock.arrow.circlepath")
            } else {
                List {
                    if !model.recentlyPlayed.isEmpty {
                        Section("Recently Played") {
                            ForEach(model.recentlyPlayed, id: \.id) { entry in
                                Button { model.play { [calls = model.calls] in try await calls.replayQueue(entry: entry) } } label: {
                                    HStack(spacing: 12) {
                                        Artwork(url: entry.coverUri, symbol: "music.note").frame(width: 44, height: 44)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(entry.title).lineLimit(1)
                                            Text(detail(entry)).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                        Spacer()
                                        TimelineView(.everyMinute) { t in
                                            Text(ago(entry.playedAt, now: t.date)).foregroundStyle(.secondary)
                                        }
                                    }
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    if !model.streamSongs.isEmpty {
                        Section("Stream History") {
                            ForEach(Array(model.streamSongs.enumerated()), id: \.offset) { _, song in
                                StreamSongRow(song: song)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("Recently Played")
        .toolbar {
            Button("Clear") { confirmClear = true }
                .disabled(model.recentlyPlayed.isEmpty && model.streamSongs.isEmpty)
        }
        .confirmationDialog("Clear Recently Played and Stream History on this device?",
                            isPresented: $confirmClear, titleVisibility: .visible) {
            Button("Clear", role: .destructive) { model.calls.clearHistory() }
        }
    }

    private func detail(_ entry: PlayedQueue) -> String {
        let tracks = entry.items.count == 1 ? "1 track" : "\(entry.items.count) tracks"
        return entry.creator.isEmpty || entry.creator == entry.title ? tracks : "\(entry.creator) · \(tracks)"
    }
}

/** A song heard on a stream: its title, then artist · station · when, with the station's art. */
private struct StreamSongRow: View {
    let song: StreamSong

    var body: some View {
        let parsed = ListenRulesKt.parseStreamTitle(icy: song.title)
        HStack(spacing: 12) {
            Artwork(url: song.imageUri, symbol: "dot.radiowaves.left.and.right").frame(width: 44, height: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(parsed?.second as String? ?? song.title).lineLimit(1)
                TimelineView(.everyMinute) { t in
                    Text([parsed?.first as String?, song.station, ago(song.heardAt, now: t.date)]
                            .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
        .textSelection(.enabled)
    }
}

/**
 * "3 minutes ago", "yesterday", from epoch ms, as of [now]: within a minute it's "now", since the
 * text moves on each minute (FRESH-6) and "9 seconds ago" would stand for a minute.
 */
private func ago(_ epochMs: Int64, now: Date) -> String {
    let date = Date(timeIntervalSince1970: Double(epochMs) / 1000)
    let formatter = RelativeDateTimeFormatter()
    formatter.dateTimeStyle = .named
    return formatter.localizedString(for: now.timeIntervalSince(date) < 60 ? now : date, relativeTo: now)
}
