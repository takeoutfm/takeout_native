import SwiftUI
import Shared

/**
 * A live station's page (RADIO-14): the station (what it is, Listen), then what's on now, the
 * shows coming up in the next day, then the schedule after what's on now under hour or show
 * headings, three more hours each time the end comes into view. Its tracks play on their own,
 * next or last, or take a ♥, as any track.
 * "On now" moves along as each track ends, while the page is shown.
 */
struct StationPageView: View {
    let stationId: String
    @EnvironmentObject private var model: AppModel
    @State private var page: StationPage?
    @State private var tracks: [RadioTrack] = []
    @State private var shows: [RadioShow] = []
    @State private var rows: [ScheduleRow] = []
    /// The track on now, shown above the list (which starts after it); nil between tracks.
    @State private var trackOn: RadioTrack?
    @State private var failed = false
    @State private var fetchingMore = false
    @State private var noMore = false
    /// The server's time when the rows were last drawn (epoch ms).
    @State private var now: Int64 = 0
    @State private var fetchedAt = Date.distantPast

    private var skew: Int64 { page?.schedule.skewMs ?? 0 }
    /// When what's shown next changes: the track on now ends, else the next one starts.
    private var nextChangeMs: Int64? { trackOn?.endMs ?? rows.first { $0.kind == .track }?.track?.startMs }
    private var comingUp: [ShowAiring] { (page?.comingUp ?? []).filter { $0.startMs > now } }

    var body: some View {
        Group {
            if let page {
                content(page)
            } else if failed {
                ContentUnavailableView {
                    Label("Couldn't load this", systemImage: "wifi.exclamationmark")
                } actions: {
                    Button("Try Again") { Task { await load() } }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .navigationTitle(page?.station.name ?? "")
        #if os(iOS)
        .navigationBarTitleDisplayMode(.large)  // the page's heading (the Mac's is in the page)
        #endif
        // Runs while the page is shown: loads it, then catches up as each track ends (a minute
        // at most, so waking from sleep or a station with nothing on catches up too).
        .task { await follow() }
    }

    private func content(_ page: StationPage) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 4) {
                header(page)
                if let on = trackOn { onNow(on, page) }
                if !comingUp.isEmpty {
                    SectionTitle("Coming Up").padding(.top, 20).padding(.bottom, 6)
                    ForEach(comingUp, id: \.startMs) { show in
                        ShowRow(show: show, when: airing(show))
                    }
                }
                if !rows.isEmpty {
                    SectionTitle("Later Today").padding(.top, 20).padding(.bottom, 6)
                    ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                        self.row(row)
                    }
                    // The end of the list in view: the next hours.
                    Group {
                        if noMore {
                            EmptyView()
                        } else {
                            ProgressView().frame(maxWidth: .infinity).padding()
                                .onAppear { Task { await more() } }
                        }
                    }
                }
            }
            .padding(24)
        }
    }

    /// The station: its name, what it is, and Listen.
    private func header(_ page: StationPage) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            #if os(macOS)
            Text(page.station.name).font(.largeTitle.bold())  // the iPhone's large title has it
            #endif
            if !page.station.description_.isEmpty {
                Text(page.station.description_).font(.title3).foregroundStyle(.secondary)
            }
            ListenButton(stationId: stationId).padding(.top, 8)
        }
    }

    /// What's on now, as the schedule's first entry: its cover, the track, the show and until when.
    private func onNow(_ on: RadioTrack, _ page: StationPage) -> some View {
        let cover = on.imageUri.isEmpty ? page.station.imageUri : on.imageUri
        return VStack(alignment: .leading, spacing: 8) {
            SectionTitle("On Now").padding(.top, 20)
            HStack(alignment: .top, spacing: 16) {
                // A new view for each cover: AsyncImage kept the last one as "on now" moved on.
                Artwork(url: cover, symbol: "dot.radiowaves.left.and.right")
                    .id(cover)
                    .frame(width: 96, height: 96)
                    .clipShape(RoundedRectangle(cornerRadius: 8))
                VStack(alignment: .leading, spacing: 4) {
                    Text(on.title).font(.title3.bold()).lineLimit(2)
                    Text(on.artist).lineLimit(1)
                    Text([on.show, "until \(time(on.endMs))"].filter { !$0.isEmpty }.joined(separator: " · "))
                        .foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
    }

    @ViewBuilder
    private func row(_ row: ScheduleRow) -> some View {
        switch row.kind {
        case .hour:
            Text(hour(row.startMs))
                .font(.headline).foregroundStyle(.tint)
                .padding(.top, 12).padding(.bottom, 2)
        case .show:
            if let show = row.show { ShowRow(show: show, when: airing(show)).padding(.top, 8) }
        default:
            if let track = row.track {
                TrackRow(
                    number: time(track.startMs),
                    numberWidth: 84,
                    title: track.title,
                    detail: track.artist,
                    imageUri: track.imageUri,
                    etag: track.etag,
                    enqueue: { last in model.enqueueTrack(track.trackId, last: last) },
                    trackId: track.trackId
                ) {
                    model.play(from: 0) { try await model.calls.trackQueue(trackId: track.trackId) }
                }
            }
        }
    }

    // MARK: Loading and keeping up

    private func load() async {
        failed = false
        do {
            guard let result = try await model.calls.stationPage(stationId: stationId) else {
                failed = page == nil
                return
            }
            page = result
            tracks = result.schedule.tracks
            shows = result.schedule.shows
            noMore = false
            fetchedAt = Date()
            redraw()
        } catch is CancellationError {
        } catch {
            NSLog("Station page failed: \(error)")
            failed = page == nil
        }
    }

    private func follow() async {
        if page == nil { await load() } else { await catchUp() }
        while !Task.isCancelled {
            let end = nextChangeMs.map { Double($0 - skew) / 1000 - Date().timeIntervalSince1970 + 0.5 } ?? 60
            try? await Task.sleep(for: .seconds(min(max(end, 1), 60)))
            if Task.isCancelled { break }
            await catchUp()
        }
    }

    /**
     * A fresh page once the loaded schedule has less than 30 minutes left (left open overnight,
     * it had ended), not more than once a minute; else the rows for now.
     */
    private func catchUp() async {
        let serverNow = Int64(Date().timeIntervalSince1970 * 1000) + skew
        let end = tracks.last?.endMs ?? 0
        if end - serverNow < 30 * 60 * 1000 && Date().timeIntervalSince(fetchedAt) > 60 {
            await load()
        } else {
            redraw()
        }
    }

    /// What's on now, and the rows after it: tracks that have ended drop off.
    private func redraw() {
        now = Int64(Date().timeIntervalSince1970 * 1000) + skew
        trackOn = model.calls.trackOn(tracks: tracks, nowMs: now)
        rows = model.calls.laterRows(tracks: tracks, shows: shows, nowMs: now)
    }

    private func more() async {
        guard !fetchingMore, !noMore, let last = tracks.last else { return }
        fetchingMore = true
        defer { fetchingMore = false }
        do {
            let schedule = try await model.calls.stationMore(stationId: stationId, afterMs: last.endMs)
            guard let schedule, !schedule.tracks.isEmpty else {
                noMore = true
                return
            }
            tracks += schedule.tracks
            shows += schedule.shows.filter { s in !shows.contains { $0.name == s.name } }
            redraw()
        } catch {
            NSLog("Station schedule failed: \(error)")  // asked again as it scrolls
        }
    }

    // MARK: Times

    /// A server time on the device's clock ("9:41 PM").
    private func time(_ serverMs: Int64) -> String {
        Date(timeIntervalSince1970: Double(serverMs - skew) / 1000).formatted(date: .omitted, time: .shortened)
    }

    /// An hour's heading: "10:00 PM", with the day when it isn't today ("Sat 1:00 AM"). The hour
    /// is on the device's clock already.
    private func hour(_ ms: Int64) -> String {
        day(Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    /// When a show airs: "6:00 – 9:00 PM" today, else "Fri 6:00 PM – 9:00 PM".
    private func airing(_ show: ShowAiring) -> String {
        day(Date(timeIntervalSince1970: Double(show.startMs - skew) / 1000)) + " – " + time(show.endMs)
    }

    private func day(_ date: Date) -> String {
        let clock = date.formatted(date: .omitted, time: .shortened)
        return Calendar.current.isDateInToday(date) ? clock : date.formatted(.dateTime.weekday(.abbreviated)) + " " + clock
    }
}

/**
 * Listen, or what the player is doing with this station: Listening (a click pauses), Resume, or
 * Jump to Live once behind live.
 */
private struct ListenButton: View {
    let stationId: String
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var player: AudioPlayer

    var body: some View {
        if player.current?.live?.stationId != stationId {
            Button {
                model.play { try await model.calls.stationQueue(stationId: stationId) }
            } label: {
                Label("Listen", systemImage: "play.fill")
            }
            .buttonStyle(.borderedProminent)
        } else if player.behindLive {
            Button { player.jumpToLive() } label: {
                Label("Jump to Live", systemImage: "dot.radiowaves.left.and.right")
            }
            .buttonStyle(.borderedProminent)
        } else if !player.isPaused {
            // Playing, or filling to play: either way it's this station.
            Button { player.togglePlay() } label: {
                Label("Listening", systemImage: "waveform")
                    .symbolEffect(.variableColor.iterative)
            }
            .buttonStyle(.bordered)
            .help("Pause")
        } else {
            Button { player.togglePlay() } label: {
                Label("Resume", systemImage: "play.fill")
            }
            .buttonStyle(.borderedProminent)
        }
    }
}

/** A show: its image, name, when it airs and what it is. */
private struct ShowRow: View {
    let show: ShowAiring
    let when: String

    var body: some View {
        HStack(spacing: 12) {
            if !show.imageUri.isEmpty {
                Artwork(url: show.imageUri).frame(width: 56, height: 56).clipShape(RoundedRectangle(cornerRadius: 6))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(show.name).fontWeight(.semibold).foregroundStyle(.tint).lineLimit(1)
                Text([when, show.description_].filter { !$0.isEmpty }.joined(separator: " · "))
                    .font(.subheadline).foregroundStyle(.secondary).lineLimit(2)
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 4)
    }
}
