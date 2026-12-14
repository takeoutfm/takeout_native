import SwiftUI
import Shared

/** A grid of album covers; selecting one opens its page. */
struct AlbumGrid: View {
    let title: String
    let load: @MainActor () async throws -> [Album]

    var body: some View {
        Loaded(load: load) { albums in
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 160), spacing: 20)], spacing: 24) {
                    ForEach(albums, id: \.id) { album in
                        NavigationLink(value: Route.album(album.id)) {
                            AlbumCard(album: album)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(20)
            }
        }
        .navigationTitle(title)
    }
}

struct AlbumCard: View {
    let album: Album

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Artwork(url: album.coverUri, symbol: "music.note")
                .aspectRatio(1, contentMode: .fit)
            Text(album.name).font(.headline).lineLimit(1)
            Text(album.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
        }
    }
}

/** An album: cover, Play / Shuffle, and its tracks (double-click plays from there). */
struct AlbumView: View {
    let albumId: String
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var cache: MediaCache

    var body: some View {
        Loaded(load: { try await model.calls.albumDetails(albumId: albumId) }) { details in
            List {
                HeaderStack(alignment: .bottom) {
                    Artwork(url: details.album.coverUri, symbol: "music.note").frame(width: 200, height: 200)
                    VStack(alignment: .leading, spacing: 8) {
                        Text(details.album.name).font(.largeTitle.bold())
                        NavigationLink(value: Route.artist(details.artistId)) {
                            Text(details.album.artist).font(.title2).foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                        Text(details.album.year).foregroundStyle(.secondary)
                        FlowRow {
                            Button { play(0) } label: { Label("Play", systemImage: "play.fill") }
                                .buttonStyle(.borderedProminent)
                            Button { play(0, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }
                            AddToPlaylistMenu(target: .album(albumId))
                            DownloadButton(etags: details.tracks.map(\.etag)) {
                                Task {
                                    guard let queue = try? await model.calls.albumQueue(albumId: albumId, startIndex: 0) else { return }
                                    cache.download(queue)
                                }
                            }
                        }
                        .buttonStyle(.bordered)
                        // In a List row a Label takes the row's look: a wide gap and an accent icon, unseen on Play.
                        .labelStyle(.titleAndIcon)
                    }
                }
                .padding(.vertical, 12)
                // A compilation's albums (LIB-18): each card opens the album's own page, made of the
                // compilation's discs (the matched release usually isn't in the library).
                if !details.albums.isEmpty {
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Albums")
                        ScrollView(.horizontal) {
                            LazyHStack(alignment: .top, spacing: 16) {
                                ForEach(details.albums, id: \.disc) { album in
                                    NavigationLink(value: Route.compilationAlbum(albumId: albumId, disc: album.disc)) {
                                        VStack(alignment: .leading, spacing: 6) {
                                            Artwork(url: album.album.coverUri, symbol: "music.note").aspectRatio(1, contentMode: .fit)
                                            Text(album.album.name).font(.headline).lineLimit(1)
                                            Text(album.album.year).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                        .frame(width: 150)
                                    }
                                    .buttonStyle(.plain)
                                    .contextMenu {
                                        Button { playDiscs(album.disc, album.lastDisc, title: album.album.name) } label: { Label("Play", systemImage: "play.fill") }
                                        Button { playDiscs(album.disc, album.lastDisc, title: album.album.name, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }
                                        Button { enqueueDiscs(album.disc, album.lastDisc) } label: { Label("Add to Queue", systemImage: "text.badge.plus") }
                                    }
                                }
                            }
                            .padding(.bottom, 8)
                        }
                    }
                }
                ForEach(Array(details.tracks.enumerated()), id: \.offset) { index, track in
                    let compilation = !details.albums.isEmpty
                    let album = details.albumOf(disc: track.discNum)
                    if details.discCount > 1 && (index == 0 || details.tracks[index - 1].discNum != track.discNum) {
                        HStack {
                            Text(discHeading(track.discNum, track.discTitle, album))
                                .font(.headline)
                            Spacer()
                            // Each disc plays on its own, unless it's a whole one-disc album.
                            if compilation && (album == nil || album!.discCount > 1) {
                                Button { playDiscs(track.discNum, track.discNum) } label: { Label("Play Disc", systemImage: "play.fill") }
                                    .buttonStyle(.borderless)
                                    .labelStyle(.titleAndIcon)
                            }
                        }
                        .padding(.top, 12)
                        if let album {
                            CompilationAlbumLine(album: album, disc: track.discNum) { action in
                                switch action {
                                case .play: playDiscs(album.disc, album.lastDisc, title: album.album.name)
                                case .shuffle: playDiscs(album.disc, album.lastDisc, title: album.album.name, shuffled: true)
                                case .enqueue: enqueueDiscs(album.disc, album.lastDisc)
                                }
                            }
                        }
                    }
                    TrackRow(
                        number: "\(track.trackNum)",
                        title: track.title,
                        detail: track.artist != details.album.artist ? track.artist : "",
                        etag: track.etag,
                        enqueue: { model.enqueueTrack(track.id, last: $0) },
                        trackId: track.id
                    ) {
                        // In a compilation a track plays on to the end of its album (or disc), not into the next.
                        if !compilation {
                            play(index)
                        } else if let album {
                            playDiscs(album.disc, album.lastDisc, from: index - Int(details.discStart(disc: album.disc)), title: album.album.name)
                        } else {
                            playDiscs(track.discNum, track.discNum, from: index - Int(details.discStart(disc: track.discNum)))
                        }
                    }
                }
                AlbumRow(title: "Similar Albums", albums: details.similar)
                    .padding(.top, 16)
            }
            .navigationTitle(details.album.name)
        }
    }

    /**
     * A disc's heading: "Disc 2: Live". A compilation's disc whose title is its album's (or that
     * has none) carries the album, "Disc 2: Desperado · 1973", with no album line under it (LIB-18).
     */
    private func discHeading(_ disc: Int32, _ title: String, _ album: CompilationAlbum?) -> String {
        guard let album, album.names(disc: disc) else {
            return title.isEmpty ? "Disc \(disc)" : "Disc \(disc): \(title)"
        }
        let base = "Disc \(disc): \(title.isEmpty ? album.album.name : title)"
        if album.discCount > 1 { return "\(base) · disc \(disc - album.disc + 1) of \(album.discCount)" }
        return album.album.year.isEmpty ? base : "\(base) · \(album.album.year)"
    }

    private func play(_ index: Int, shuffled: Bool = false) {
        model.play(shuffled: shuffled) { try await model.calls.albumQueue(albumId: albumId, startIndex: Int32(index)) }
    }

    /** Discs [first] to [last]: one album within a compilation, or one disc. */
    private func playDiscs(_ first: Int32, _ last: Int32, from index: Int = 0, title: String = "", shuffled: Bool = false) {
        model.play(shuffled: shuffled) {
            try await model.calls.discsQueue(albumId: albumId, firstDisc: first, lastDisc: last, startIndex: Int32(index), title: title)
        }
    }

    private func enqueueDiscs(_ first: Int32, _ last: Int32) {
        Task {
            guard let queue = try? await model.calls.discsQueue(albumId: albumId, firstDisc: first, lastDisc: last, startIndex: 0, title: "") else {
                return model.show("Couldn't add that")
            }
            model.enqueue(queue.items, last: true)
        }
    }
}

/**
 * Under a compilation's disc heading (LIB-18), as the web has it: the album the disc is part of
 * (name, year, which of its discs), with Play, Shuffle and Add to Queue on its first disc.
 */
private struct CompilationAlbumLine: View {
    enum Action { case play, shuffle, enqueue }

    let album: CompilationAlbum
    let disc: Int32
    let act: (Action) -> Void

    var body: some View {
        let name = [album.album.name, album.album.year].filter { !$0.isEmpty }.joined(separator: " · ")
        VStack(alignment: .leading, spacing: 4) {
            if !album.names(disc: disc) {
                Text(album.discCount > 1 ? "\(name) · disc \(disc - album.disc + 1) of \(album.discCount)" : name)
                    .foregroundStyle(.secondary)
            }
            if disc == album.disc {
                HStack {
                    Button { act(.play) } label: { Label("Play", systemImage: "play.fill") }
                    Button { act(.shuffle) } label: { Label("Shuffle", systemImage: "shuffle") }
                    Button { act(.enqueue) } label: { Label("Add to Queue", systemImage: "text.badge.plus") }
                }
                .buttonStyle(.borderless)
                .labelStyle(.titleAndIcon)
            }
        }
    }
}

/**
 * One album within a compilation (LIB-18): its own cover, name and year, the compilation's
 * tracks on its discs, and Play, Shuffle, Add to Queue and Download for just those. It's made
 * from the compilation, as the matched release usually isn't in the library.
 */
struct CompilationAlbumView: View {
    let albumId: String
    /** The album's first disc in the compilation. */
    let disc: Int32
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var cache: MediaCache

    private struct NotFound: Error {}

    var body: some View {
        Loaded(load: {
            let details = try await model.calls.albumDetails(albumId: albumId)
            // Gone if a later sync no longer finds the album on these discs.
            guard let album = details.albums.first(where: { $0.disc == disc }) else { throw NotFound() }
            return (details, album)
        }) { loaded in
            let (details, album) = loaded
            let tracks = details.tracks.filter { $0.discNum >= album.disc && $0.discNum <= album.lastDisc }
            List {
                HeaderStack(alignment: .bottom) {
                    Artwork(url: album.album.coverUri, symbol: "music.note").frame(width: 200, height: 200)
                    VStack(alignment: .leading, spacing: 8) {
                        Text(album.album.name).font(.largeTitle.bold())
                        NavigationLink(value: Route.artist(details.artistId)) {
                            Text(details.album.artist).font(.title2).foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                        Text(album.album.year).foregroundStyle(.secondary)
                        // Not a link: the page opens only from the compilation, so Back goes there (and a
                        // List row's link to a page already in the stack shows as selected).
                        Text("From \(details.album.name)").foregroundStyle(.secondary)
                        FlowRow {
                            Button { play(album) } label: { Label("Play", systemImage: "play.fill") }
                                .buttonStyle(.borderedProminent)
                            Button { play(album, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }
                            Button { enqueue(album) } label: { Label("Add to Queue", systemImage: "text.badge.plus") }
                            DownloadButton(etags: tracks.map(\.etag)) { download(album) }
                        }
                        .buttonStyle(.bordered)
                        .labelStyle(.titleAndIcon)
                    }
                }
                .padding(.vertical, 12)
                ForEach(Array(tracks.enumerated()), id: \.offset) { index, track in
                    // An album of several discs heads each: "Disc 2 of 2", with the disc's own title.
                    if album.discCount > 1 && (index == 0 || tracks[index - 1].discNum != track.discNum) {
                        let number = "Disc \(track.discNum - album.disc + 1) of \(album.discCount)"
                        Text(album.names(disc: track.discNum) || track.discTitle.isEmpty ? number : "\(number): \(track.discTitle)")
                            .font(.headline)
                            .padding(.top, 12)
                    }
                    TrackRow(
                        number: "\(track.trackNum)",
                        title: track.title,
                        detail: track.artist != details.album.artist ? track.artist : "",
                        etag: track.etag,
                        enqueue: { model.enqueueTrack(track.id, last: $0) },
                        trackId: track.id
                    ) {
                        play(album, from: index)
                    }
                }
            }
            .navigationTitle(album.album.name)
        }
    }

    private func queue(_ album: CompilationAlbum, from index: Int = 0) async throws -> MusicQueue {
        try await model.calls.discsQueue(albumId: albumId, firstDisc: album.disc, lastDisc: album.lastDisc,
                                         startIndex: Int32(index), title: album.album.name)
    }

    private func play(_ album: CompilationAlbum, from index: Int = 0, shuffled: Bool = false) {
        model.play(shuffled: shuffled) { try await queue(album, from: index) }
    }

    private func enqueue(_ album: CompilationAlbum) {
        Task {
            guard let queue = try? await queue(album) else { return model.show("Couldn't add that") }
            model.enqueue(queue.items, last: true)
        }
    }

    /** Its tracks, as a group of their own on the Downloads page, named and covered as the album. */
    private func download(_ album: CompilationAlbum) {
        Task {
            guard let queue = try? await queue(album) else { return model.show("Couldn't download that") }
            cache.download(queue.items, group: "\(albumId)/discs/\(album.disc)-\(album.lastDisc)", groupTitle: album.album.name)
        }
    }
}
