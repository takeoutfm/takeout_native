import SwiftUI
import Shared

/// Why setlists couldn't be shown, from the server's status: setlist.fm failing (502), a bad
/// search (400), or anything else.
@MainActor
private func setlistProblem(_ error: Error, _ model: AppModel) -> String {
    let status = ((error as NSError).userInfo["KotlinException"] as? KotlinThrowable)
        .map { Int(model.calls.httpStatus(error: $0)) } ?? 0
    switch status {
    case 502: return "setlist.fm is unavailable right now."
    case 400: return "Check the search: a year is 1900 to next year."
    default: return "Couldn't load this."
    }
}

/// setlist.fm's terms ask for credit and a link to the source: [url], else the site.
private struct SetlistSource: View {
    let url: String
    let label: String

    var body: some View {
        if let link = URL(string: url.isEmpty ? "https://www.setlist.fm" : url) {
            Link(url.isEmpty ? "Source: setlist.fm" : "Source: \(label) on setlist.fm", destination: link)
                .font(.footnote)
        }
    }
}

/**
 * An artist's shows from setlist.fm (LIB-17, the server's /api/artists/{id}/setlists), newest
 * first: the current tour's setlist, a search by city, venue and year, then each show's date,
 * venue, place and tour and how many of its songs are in the library. More pages load only when
 * asked for: setlist.fm has a daily limit.
 */
struct SetlistsView: View {
    let artistId: String
    let artistName: String
    @EnvironmentObject private var model: AppModel
    @State private var shows: [SetlistShow] = []
    @State private var page: Int32 = 0
    @State private var pages: Int32 = 1
    @State private var url = ""
    @State private var loading = false
    @State private var problem: String?
    @State private var city = ""
    @State private var venue = ""
    @State private var year = ""
    /// The search the list shows.
    @State private var searched = SetlistSearch(city: "", venue: "", year: "")
    @State private var loaded = false
    /// The search fields, hidden on the iPhone until its search button shows them (as on the
    /// phone); always shown on the Mac.
    #if os(iOS)
    @State private var searching = false
    #else
    private let searching = true
    #endif

    var body: some View {
        List {
            PageLink(route: .tourSetlist(artistId: artistId, name: artistName), symbol: "music.mic",
                     title: "Tour Setlist", detail: "What the current tour usually plays", inList: true)
            if searching {
                Section { searchFields }
            } else if !searched.isEmpty {
                Section { searchChip }
            }
            Section {
                ForEach(shows, id: \.id) { show in
                    NavigationLink(value: Route.setlist(show.id)) { ShowRow(show: show) }
                }
                if loading {
                    ProgressView().frame(maxWidth: .infinity)
                } else if let problem {
                    Text(problem).foregroundStyle(.secondary)
                } else if shows.isEmpty {
                    Text(searched.isEmpty ? "No shows yet." : "No shows found.").foregroundStyle(.secondary)
                } else if page >= 1 && page < pages {
                    Button("More Shows") { Task { await load(searched, page: page + 1) } }
                }
            }
            SetlistSource(url: url, label: "\(artistName) setlists")
        }
        .navigationTitle(artistName)
        #if os(iOS)
        .toolbar {
            Button { searching.toggle() } label: {
                Image(systemName: searching ? "magnifyingglass.circle.fill" : "magnifyingglass")
            }
            .accessibilityLabel("Search shows")
        }
        #endif
        .task {
            // once: going back to the list keeps the shows (and the search) it had
            guard !loaded else { return }
            loaded = true
            await load(searched, page: 1)
        }
    }

    private var searchFields: some View {
        #if os(macOS)
        // One row: there's room, and the fields stay their own size.
        HStack(spacing: 8) {
            TextField("City", text: $city).frame(maxWidth: 200).onSubmit(search)
            TextField("Venue", text: $venue).frame(maxWidth: 200).onSubmit(search)
            yearField
            searchButtons
            Spacer(minLength: 0)
        }
        .textFieldStyle(.roundedBorder)
        #else
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                TextField("City", text: $city).onSubmit(search)
                TextField("Venue", text: $venue).onSubmit(search)
            }
            HStack {
                yearField
                searchButtons
            }
        }
        .textFieldStyle(.roundedBorder)
        #endif
    }

    private var yearField: some View {
        TextField("Year", text: $year)
            .frame(maxWidth: 90)
            .onSubmit(search)
            .onChange(of: year) { _, value in
                let digits = String(value.filter(\.isNumber).prefix(4))
                if digits != value { year = digits }
            }
            #if os(iOS)
            .keyboardType(.numberPad)
            #endif
    }

    @ViewBuilder
    private var searchButtons: some View {
        Button("Search", action: search).buttonStyle(.borderedProminent)
        if !searched.isEmpty {
            Button("Clear") {
                city = ""; venue = ""; year = ""
                search()
            }
            .buttonStyle(.bordered)
        }
    }

    /// The search shown when its fields are hidden: click it to change it, ✕ to clear it.
    private var searchChip: some View {
        HStack(spacing: 8) {
            Button {
                #if os(iOS)
                searching = true
                #endif
            } label: {
                Label([searched.city, searched.venue, searched.year].filter { !$0.isEmpty }.joined(separator: " · "),
                      systemImage: "magnifyingglass")
            }
            .buttonStyle(.plain)
            Button {
                city = ""; venue = ""; year = ""
                search()
            } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
            .buttonStyle(.plain)
            .accessibilityLabel("Clear search")
            Spacer(minLength: 0)
        }
    }

    private func search() {
        #if os(iOS)
        searching = false
        #endif
        let search = SetlistSearch(city: city.trimmingCharacters(in: .whitespaces),
                                   venue: venue.trimmingCharacters(in: .whitespaces),
                                   year: year)
        Task { await load(search, page: 1) }
    }

    private func load(_ search: SetlistSearch, page number: Int32) async {
        if number == 1 {
            searched = search
            shows = []
            url = ""
        }
        loading = true
        problem = nil
        do {
            let result = try await model.calls.setlists(artistId: artistId, page: number, search: search)
            guard search == searched else { return } // a newer search took its place
            shows = number == 1 ? result.shows : shows + result.shows
            page = result.page
            pages = result.pages
            if !result.url.isEmpty { url = result.url }
        } catch is CancellationError {
        } catch {
            guard search == searched else { return }
            let status = ((error as NSError).userInfo["KotlinException"] as? KotlinThrowable)
                .map { model.calls.httpStatus(error: $0) } ?? 0
            // 404: no shows for this artist, or none found
            problem = status == 404 ? nil : setlistProblem(error, model)
        }
        loading = false
    }
}

/// A show: its date, venue, place and tour, and how many of its songs are in the library.
private struct ShowRow: View {
    let show: SetlistShow

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(show.dateText).font(.caption).foregroundStyle(.secondary)
                Text(show.venue).font(.headline).lineLimit(1)
                Text([show.place, show.tour].filter { !$0.isEmpty }.joined(separator: " · "))
                    .font(.subheadline).foregroundStyle(.secondary).lineLimit(2)
            }
            Spacer(minLength: 8)
            Text(show.songs > 0 ? "\(show.matched) of \(show.songs)" : "No songs yet")
                .font(.caption).foregroundStyle(.secondary).monospacedDigit()
        }
    }
}

/// Loads a setlist page's data, showing why it couldn't (setlist.fm unavailable…).
private struct SetlistLoaded<Value, Content: View>: View {
    let load: @MainActor () async throws -> Value
    @ViewBuilder let content: (Value) -> Content
    @EnvironmentObject private var model: AppModel
    @State private var value: Value?
    @State private var problem: String?

    var body: some View {
        Group {
            if let value {
                content(value)
            } else if let problem {
                ContentUnavailableView(problem, systemImage: "music.mic")
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .task {
            guard value == nil else { return }
            do {
                value = try await load()
            } catch is CancellationError {
            } catch {
                NSLog("Setlist failed: \(error)")
                problem = setlistProblem(error, model)
            }
        }
    }
}

/** A show's songs, in order, with Play for those in the library (/api/setlists/{id}). */
struct SetlistView: View {
    let setlistId: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        SetlistLoaded(load: { try await model.calls.setlist(setlistId: setlistId) }) { setlist in
            let show = setlist.show
            SetlistPage(
                imageUri: setlist.imageUri,
                title: show.venue,
                lines: [
                    [setlist.artistName, show.dayText].filter { !$0.isEmpty }.joined(separator: " · "),
                    [show.place, show.tour].filter { !$0.isEmpty }.joined(separator: " · "),
                    setlist.info,
                ],
                empty: show.songs == 0 ? "No songs have been added for this show yet." : nil,
                matched: Int(show.matched),
                total: Int(show.songs),
                songs: setlist.songs,
                sourceUrl: show.url,
                sourceLabel: "\(setlist.artistName) setlist"
            ) { index in
                model.play { try await model.calls.setlistQueue(setlistId: setlistId, startIndex: Int32(index)) }
            }
            .navigationTitle(show.venue)
        }
    }
}

/**
 * The typical setlist of an artist's current tour (/api/artists/{id}/tour): the songs played at
 * half or more of its recent shows, in their usual order, with how many played each.
 */
struct TourSetlistView: View {
    let artistId: String
    let artistName: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        SetlistLoaded(load: { try await model.calls.tourSetlist(artistId: artistId) }) { tour in
            if let tour {
                SetlistPage(
                    imageUri: tour.imageUri,
                    title: tour.tour.isEmpty ? "Tour Setlist" : tour.tour,
                    lines: [
                        artistName,
                        tour.shows == 1
                            ? "Typical setlist from 1 show, \(tour.datesText)."
                            : "Typical setlist from \(tour.shows) shows, \(tour.datesText). Songs played at half or more of them, in their usual order.",
                    ],
                    empty: nil,
                    matched: Int(tour.matched),
                    total: Int(tour.total),
                    songs: tour.songs,
                    sourceUrl: tour.url,
                    sourceLabel: "\(artistName) setlists"
                ) { index in
                    model.play { try await model.calls.tourQueue(artistId: artistId, startIndex: Int32(index)) }
                }
            } else {
                ContentUnavailableView("No recent shows with setlists.", systemImage: "music.mic")
            }
        }
        .navigationTitle("Tour Setlist")
    }
}

/**
 * A setlist: the artist's picture, title and lines, Play, then the songs in order with each
 * encore under its heading. A song in the library is a row per track (a medley has several)
 * that plays the setlist from there; tape and songs not in the library are greyed out.
 */
private struct SetlistPage: View {
    let imageUri: String
    let title: String
    let lines: [String]
    let empty: String?
    let matched: Int
    let total: Int
    let songs: [SetlistSong]
    let sourceUrl: String
    let sourceLabel: String
    let play: (Int) -> Void
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 6) {
                HeaderStack(alignment: .bottom) {
                    Artwork(url: imageUri, symbol: "person.fill")
                        .frame(width: 140, height: 140)
                        .clipShape(Circle())
                    VStack(alignment: .leading, spacing: 6) {
                        Text(title).font(.largeTitle.bold())
                        ForEach(lines.filter { !$0.isEmpty }, id: \.self) { Text($0).foregroundStyle(.secondary) }
                        if total > 0 {
                            HStack(spacing: 12) {
                                if matched > 0 {
                                    Button { play(0) } label: { Label("Play", systemImage: "play.fill") }
                                        .buttonStyle(.borderedProminent)
                                        .labelStyle(.titleAndIcon)
                                }
                                Text("\(matched) of \(total) songs in your library")
                                    .font(.footnote).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
                .padding(.bottom, 16)
                if let empty { Text(empty).foregroundStyle(.secondary) }
                ForEach(Array(songs.enumerated()), id: \.offset) { index, song in
                    // One view per song: several (an encore's heading, a medley's tracks) in
                    // the lazy stack showed only the first song.
                    VStack(alignment: .leading, spacing: 6) {
                        if song.encore != (index > 0 ? songs[index - 1].encore : 0) {
                            Text(song.encore > 1 ? "Encore \(song.encore)" : "Encore")
                                .font(.headline).padding(.top, 12)
                        }
                        songRows(song)
                    }
                }
                SetlistSource(url: sourceUrl, label: sourceLabel).padding(.top, 16)
            }
            .padding(24)
        }
    }

    @ViewBuilder
    private func songRows(_ song: SetlistSong) -> some View {
        let number = song.num > 0 ? "\(song.num)" : ""
        if song.tracks.isEmpty {
            // Not played: tape, or not in the library.
            HStack(spacing: 12) {
                Text(number).monospacedDigit().foregroundStyle(.secondary).frame(width: 32, alignment: .trailing)
                Color.clear.frame(width: 36, height: 36)
                VStack(alignment: .leading, spacing: 2) {
                    Text(song.name).lineLimit(1)
                    Text([song.tape ? "Tape" : "Not in library", song.detail].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer()
            }
            .padding(.vertical, 4)
            .opacity(0.5)
        } else {
            ForEach(Array(song.tracks.enumerated()), id: \.offset) { t, track in
                TrackRow(
                    number: t == 0 ? number : "",
                    title: track.title,
                    detail: [track.album, song.detail].filter { !$0.isEmpty }.joined(separator: " · "),
                    imageUri: track.coverUri,
                    etag: track.etag,
                    enqueue: { model.enqueueTrack(track.id, last: $0) },
                    trackId: track.id
                ) { play(Int(song.queueIndex) + t) }
            }
        }
    }
}
