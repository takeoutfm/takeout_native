import SwiftUI
import Shared

/**
 * The stations by kind: live stations with what's on each (RADIO-1), then streams; clicking one
 * tunes in. What's on is fetched again as the first of those tracks ends, while shown
 * ([followOnNow]).
 */
struct RadioView: View {
    @EnvironmentObject private var model: AppModel
    @State private var onNow: RadioNow?

    var body: some View {
        Loaded(load: { try await model.calls.radio() }) { groups in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 28) {
                    ForEach(groups, id: \.kind) { group in
                        VStack(alignment: .leading, spacing: 10) {
                            SectionTitle(title(group.kind))
                            #if os(macOS)
                            // As the KDE app: live stations as tiles like the streams', each with
                            // what's on.
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 16)], spacing: 20) {
                                ForEach(group.stations, id: \.id) { StationCard(station: $0, on: onNow?.stations[$0.id]) }
                            }
                            #else
                            if group.kind == .live {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 12)], spacing: 12) {
                                    ForEach(group.stations, id: \.id) {
                                        LiveStationTile(station: $0, on: onNow?.stations[$0.id])
                                    }
                                }
                            } else {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 16)], spacing: 20) {
                                    ForEach(group.stations, id: \.id) { StationCard(station: $0) }
                                }
                            }
                            #endif
                        }
                    }
                }
                .padding(24)
            }
        }
        .navigationTitle("Radio")
        .task { await followOnNow(model.calls) { onNow = $0 } }
    }

    private func title(_ kind: StationKind) -> String {
        switch kind {
        case .live: return "Live"
        case .stream: return "Streams"
        default: return "Other"
        }
    }
}

/**
 * A live station on a colour picked from its id, as on the phone: the cover of what's on, the
 * station's name (and the show while one is on) and "Artist – Title"; its ⓘ opens the station's
 * page.
 */
struct LiveStationTile: View {
    let station: Station
    let on: OnNow_?
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Button {
            model.play { try await model.calls.stationQueue(stationId: station.id) }
        } label: {
            HStack(spacing: 10) {
                Artwork(url: cover, symbol: "dot.radiowaves.left.and.right")
                    .frame(width: 64, height: 64)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                VStack(alignment: .leading, spacing: 2) {
                    Text([station.name, on?.show?.name].compactMap { $0 }.joined(separator: " · "))
                        .font(.headline).lineLimit(1)
                    Text(on?.line ?? station.description_)
                        .font(.subheadline).lineLimit(2)
                }
                .foregroundStyle(.black.opacity(0.87))
                Spacer(minLength: 0)
            }
            .padding(8)
            .frame(maxWidth: .infinity, minHeight: 80, alignment: .leading)
            .background(Self.color(station.id), in: RoundedRectangle(cornerRadius: 8))
            .contentShape(RoundedRectangle(cornerRadius: 8))
        }
        .buttonStyle(.plain)
        // The station's page: its schedule and the shows coming up (RADIO-14).
        .overlay(alignment: .topTrailing) {
            NavigationLink(value: Route.station(station.id)) {
                Image(systemName: "info.circle")
                    .font(.title3)
                    .foregroundStyle(.black.opacity(0.6))
                    .padding(8)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("Schedule")
            .accessibilityLabel("\(station.name) schedule")
        }
    }

    private var cover: String {
        if let image = on?.track.imageUri, !image.isEmpty { return image }
        if let image = on?.show?.imageUri, !image.isEmpty { return image }
        return station.imageUri
    }

    /// Material 300 tones, as the phone's tiles; dark text reads on all of them.
    private static let colors: [UInt32] = [
        0xE57373, 0xF06292, 0xBA68C8, 0x9575CD, 0x7986CB, 0x64B5F6, 0x4FC3F7, 0x4DD0E1,
        0x4DB6AC, 0x81C784, 0xAED581, 0xDCE775, 0xFFD54F, 0xFFB74D, 0xFF8A65, 0xA1887F,
    ]

    /// The same colour each launch (Swift's hashValue changes per run).
    private static func color(_ id: String) -> Color {
        let hash = id.unicodeScalars.reduce(UInt32(0)) { $0 &* 31 &+ $1.value }
        let rgb = colors[Int(hash % UInt32(colors.count))]
        return Color(red: Double(rgb >> 16 & 0xFF) / 255, green: Double(rgb >> 8 & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255)
    }
}

/**
 * A station as a square tile, as the KDE app's: its image (streams have one) or the cover of
 * what's on, its name (with the show while one is on) and ⓘ for a live station's page, then
 * "Artist – Title" for a live one or the description for a stream. Clicking it tunes in.
 */
struct StationCard: View {
    let station: Station
    /// What's on, for a live station.
    var on: OnNow_? = nil
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Button {
                model.play { try await model.calls.stationQueue(stationId: station.id) }
            } label: {
                Artwork(url: cover, symbol: "dot.radiowaves.left.and.right")
                    .id(cover)  // AsyncImage kept the last cover as what's on moved on
                    .aspectRatio(1, contentMode: .fit)
            }
            .buttonStyle(.plain)
            HStack(spacing: 4) {
                Text([station.name, on?.show?.name].compactMap { $0 }.joined(separator: " · "))
                    .font(.headline).lineLimit(1)
                Spacer(minLength: 0)
                if station.live {
                    NavigationLink(value: Route.station(station.id)) {
                        Image(systemName: "info.circle").foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                    .help("Schedule")
                    .accessibilityLabel("\(station.name) schedule")
                }
            }
            let line = on?.line ?? station.description_
            if !line.isEmpty {
                Text(line).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
            }
        }
    }

    private var cover: String {
        if let image = on?.track.imageUri, !image.isEmpty { return image }
        if let image = on?.show?.imageUri, !image.isEmpty { return image }
        return station.imageUri
    }
}

/**
 * A titled, horizontally scrolling row of stations (search's), live ones with what's on, kept
 * current while shown; hidden when there are none.
 */
struct StationRow: View {
    let title: String
    let stations: [Station]
    @EnvironmentObject private var model: AppModel
    @State private var onNow: RadioNow?

    var body: some View {
        if !stations.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title)
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 16) {
                        ForEach(stations, id: \.id) { StationCard(station: $0, on: onNow?.stations[$0.id]).frame(width: 150) }
                    }
                    .padding(.bottom, 8)
                }
            }
            .task {
                if stations.contains(where: \.live) { await followOnNow(model.calls) { onNow = $0 } }
            }
        }
    }
}

/**
 * What's on each live station, passed to [update] now and again when the first of those tracks
 * ends (a minute after a failure), until the calling task ends: a page's `.task`, which ends
 * when the page goes and starts again when it's back (FRESH-1, FRESH-2). `Task.sleep` counts
 * time asleep, so a Mac waking catches up when the wait ends.
 */
@MainActor
func followOnNow(_ calls: SwiftCalls, _ update: (RadioNow) -> Void) async {
    while !Task.isCancelled {
        let now = try? await calls.radioNow()
        if let now { update(now) }
        let refreshAt = now.map { Double($0.refreshAtMs) / 1000 } ?? 0
        let wait = refreshAt > 0 ? refreshAt - Date().timeIntervalSince1970 : 60
        try? await Task.sleep(for: .seconds(min(max(wait, 2), 600)))
    }
}

private extension String {
    var nonEmpty: String? { isEmpty ? nil : self }
}
