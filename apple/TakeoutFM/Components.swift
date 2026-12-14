import SwiftUI
import Shared

private struct CompactLayoutKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    /** A narrow screen (iPhone): page headers stack their art above the details. */
    var compactLayout: Bool {
        get { self[CompactLayoutKey.self] }
        set { self[CompactLayoutKey.self] = newValue }
    }
}

/**
 * A page's action buttons: each at its natural size, wrapping to the next line when they don't
 * fit (on a phone, "Resume from 8:27 · Start Over · Download · ♥" squeezed into one row and
 * wrapped their labels instead).
 */
struct FlowRow: Layout {
    var spacing: CGFloat = 10
    var lineSpacing: CGFloat = 10

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(subviews, width: proposal.width ?? .infinity)
        let height = rows.map(\.height).reduce(0, +) + lineSpacing * CGFloat(max(rows.count - 1, 0))
        let width = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width.map { min($0, width) } ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(subviews, width: bounds.width) {
            var x = bounds.minX
            for (index, size) in row.items {
                // Centred in the row's height, so a big Play and small icons line up.
                subviews[index].place(at: CGPoint(x: x, y: y + (row.height - size.height) / 2),
                                      proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + lineSpacing
        }
    }

    private struct Row {
        var items: [(Int, CGSize)] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        // Measured against the row's width, not .unspecified: inside a List row, a prominent
        // button asked for its "any size" answer comes back as a tall, label-less blob.
        let proposal = ProposedViewSize(width: width.isFinite ? width : nil, height: nil)
        for (index, subview) in subviews.enumerated() {
            let size = subview.sizeThatFits(proposal)
            let needed = row.items.isEmpty ? size.width : row.width + spacing + size.width
            if !row.items.isEmpty && needed > width {
                rows.append(row)
                row = Row()
            }
            row.width = row.items.isEmpty ? size.width : row.width + spacing + size.width
            row.height = max(row.height, size.height)
            row.items.append((index, size))
        }
        if !row.items.isEmpty { rows.append(row) }
        return rows
    }
}

/** A page header: the art beside the details, or above them on a narrow screen. */
struct HeaderStack<Content: View>: View {
    var alignment: VerticalAlignment = .bottom
    @ViewBuilder let content: () -> Content
    @Environment(\.compactLayout) private var compact

    var body: some View {
        if compact {
            VStack(alignment: .leading, spacing: 16, content: content)
        } else {
            HStack(alignment: alignment, spacing: 20, content: content)
        }
    }
}

/** The page a [Route] opens, in any NavigationStack (the Mac's and iPad's sidebar, the iPhone's tabs). */
struct RouteView: View {
    let route: Route

    var body: some View {
        switch route {
        case .album(let id): AlbumView(albumId: id)
        case .compilationAlbum(let id, let disc): CompilationAlbumView(albumId: id, disc: disc)
        case .artist(let id): ArtistView(artistId: id)
        case .playlist(let id, let name): PlaylistView(playlistId: id, name: name)
        case .video(let id): VideoView(videoId: id)
        case .person(let id): PersonView(personId: id)
        case .podcast(let id): PodcastView(seriesId: id)
        case .podcastEpisode(let seriesId, let episodeId): PodcastEpisodeView(seriesId: seriesId, episodeId: episodeId)
        case .list(let list): ListPage(list: list)
        case .station(let id): StationPageView(stationId: id)
        case .wantList(let artistId, let name): WantListView(artistId: artistId, artistName: name)
        case .setlists(let artistId, let name): SetlistsView(artistId: artistId, artistName: name)
        case .setlist(let id): SetlistView(setlistId: id)
        case .tourSetlist(let artistId, let name): TourSetlistView(artistId: artistId, artistName: name)
        }
    }
}

private struct ListPage: View {
    let list: LibraryList
    @EnvironmentObject private var model: AppModel

    var body: some View {
        switch list {
        case .recentlyAdded: AlbumGrid(title: "Recently Added") { try await model.calls.recentlyAdded() }
        case .newReleases: AlbumGrid(title: "New Releases") { try await model.calls.doNewReleases() }  // "do": Kotlin's prefix for "new…"
        case .favorites: FavoritesView()
        case .playlists: PlaylistList()
        case .podcasts: PodcastsView()
        case .live: LiveView()
        case .watch: WatchView()
        case .movies: PosterGrid(title: "Movies") { try await model.calls.movies() }
        case .shows: PosterGrid(title: "TV Shows") { try await model.calls.shows() }
        case .downloads: DownloadsView()
        case .activity: ActivityView()
        }
    }
}

/**
 * Plays a movie or episode: the Mac opens its video window, iOS presents the player full
 * screen. Each app's root view provides it.
 */
struct PlayVideoAction {
    let run: (VideoPlayRequest) -> Void
    func callAsFunction(_ request: VideoPlayRequest) { run(request) }
}

private struct PlayVideoKey: EnvironmentKey {
    static let defaultValue = PlayVideoAction { _ in }
}

extension EnvironmentValues {
    var playVideo: PlayVideoAction {
        get { self[PlayVideoKey.self] }
        set { self[PlayVideoKey.self] = newValue }
    }
}

/**
 * A page that shows what the player is doing itself (a live station's page while that station
 * is the one playing) asks for the player bar under it to go.
 */
struct HidesPlayerBarKey: PreferenceKey {
    static let defaultValue = false
    static func reduce(value: inout Bool, nextValue: () -> Bool) { value = value || nextValue() }
}

extension View {
    /** [bar] (the Now Playing bar, the mini player) under the page, unless the page hides it. */
    func playerBar<Bar: View>(@ViewBuilder _ bar: @escaping () -> Bar) -> some View {
        modifier(PlayerBarInset(bar: bar))
    }
}

private struct PlayerBarInset<Bar: View>: ViewModifier {
    let bar: () -> Bar
    @State private var hidden = false

    func body(content: Content) -> some View {
        content
            .onPreferenceChange(HidesPlayerBarKey.self) { hidden = $0 }
            .safeAreaInset(edge: .bottom) {
                if !hidden { bar() }
            }
    }
}

/** Where a page can link to; the main window's NavigationStack opens each. */
enum Route: Hashable {
    case album(String)
    /** One album within a compilation (LIB-18): the compilation's id and the album's first disc. */
    case compilationAlbum(albumId: String, disc: Int32)
    case artist(String)
    case playlist(id: String, name: String)
    /** A movie, series or episode ("m-", "s-", "e-"). */
    case video(String)
    case person(String)
    /** A podcast ("ps-"). */
    case podcast(String)
    /** One of a podcast's episodes ("pe-"); its page loads the podcast for the neighbours. */
    case podcastEpisode(seriesId: String, episodeId: String)
    /** A whole list page, for the iPhone's Library tab (the sidebar shows these directly). */
    case list(LibraryList)
    /** A live station's page ("st-"): its schedule (RADIO-14). */
    case station(String)
    /** An artist's Want List (LIB-16): the releases the library doesn't have. */
    case wantList(artistId: String, name: String)
    /** An artist's shows from setlist.fm (LIB-17). */
    case setlists(artistId: String, name: String)
    /** A show's setlist, by setlist.fm's id. */
    case setlist(String)
    /** The typical setlist of an artist's current tour. */
    case tourSetlist(artistId: String, name: String)
}

enum LibraryList: Hashable {
    case recentlyAdded, newReleases, favorites, playlists, podcasts, live, watch, movies, shows, downloads, activity
}

/**
 * A page loaded by [load]: a spinner, "Couldn't load this" on failure, else [content].
 * Loads again when [id] changes (e.g. a new search).
 */
struct Loaded<Value, Content: View>: View {
    let id: AnyHashable
    /** Keep showing the old value when [id] changes too, for a new look at the same page. */
    let keepContent: Bool
    let load: @MainActor () async throws -> Value
    let content: (Value) -> Content
    @State private var value: Value?
    @State private var loadedId: AnyHashable?
    @State private var failed = false

    init(
        id: AnyHashable = 0,
        keepContent: Bool = false,
        load: @escaping @MainActor () async throws -> Value,
        @ViewBuilder content: @escaping (Value) -> Content
    ) {
        self.id = id
        self.keepContent = keepContent
        self.load = load
        self.content = content
    }

    var body: some View {
        Group {
            if let value {
                content(value)
            } else if failed {
                ContentUnavailableView("Couldn't load this", systemImage: "wifi.exclamationmark")
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // Runs again each time the page reappears: that refreshes what's shown, without taking
        // it away (which would lose the scroll position and any tap in the meantime).
        .task(id: id) {
            if loadedId != id && !keepContent { value = nil }
            failed = false
            do {
                value = try await load()
                loadedId = id
            } catch is CancellationError {
            } catch {
                NSLog("Load failed: \(error)")
                failed = value == nil
            }
        }
    }
}

/**
 * A hero's picture, never cropped: the whole image, fitted to the space, over a blurred and
 * darkened copy of itself filling the rest (the sides in a wide window, above and below in a
 * narrow one). A fixed crop (top or centre) cut off heads whenever the space and the image were
 * different shapes. A placeholder [symbol] while it loads or when there's none.
 */
struct HeroImage: View {
    let url: String
    var symbol: String?

    var body: some View {
        Color.clear
            .overlay {
                // the fill: the same picture, blurred and dimmed, cropped to the space
                Artwork(url: url, symbol: symbol)
                    .blur(radius: 30)
                    .scaleEffect(1.2)
                    .overlay(Color.black.opacity(0.25))
            }
            .overlay {
                AsyncImage(url: URL(string: url)) { image in
                    image.resizable().scaledToFit()
                        // its sides fade into the blur, so no hard seam in a wide space
                        .mask(LinearGradient(stops: [.init(color: .clear, location: 0),
                                                     .init(color: .black, location: 0.06),
                                                     .init(color: .black, location: 0.94),
                                                     .init(color: .clear, location: 1)],
                                             startPoint: .leading, endPoint: .trailing))
                } placeholder: {
                    Color.clear
                }
            }
            .clipped()
    }
}

/**
 * Remote artwork filling exactly the space it's given (cropped to it), or with [fit] the whole
 * image at its own shape (as tall as it is for the width given; a square placeholder until it
 * loads); a plain placeholder (with [symbol], if given) while loading or when there's none.
 */
struct Artwork: View {
    let url: String
    var symbol: String?
    var fit = false

    var body: some View {
        if fit {
            AsyncImage(url: URL(string: url)) { image in
                image.resizable().scaledToFit()
            } placeholder: {
                placeholder.aspectRatio(1, contentMode: .fit)
            }
            .clipShape(RoundedRectangle(cornerRadius: 6))
        } else {
            // The clear base takes the proposed size, so a wide or tall image can't spill out of it.
            Color.clear
                .overlay {
                    AsyncImage(url: URL(string: url)) { image in
                        image.resizable().scaledToFill()
                    } placeholder: {
                        placeholder
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 6))
        }
    }

    private var placeholder: some View {
        Rectangle().fill(.quaternary).overlay {
            if let symbol {
                Image(systemName: symbol).font(.title).foregroundStyle(.secondary)
            }
        }
    }
}

/** A track in a list; a click or tap (or Play in its menu) plays from it. With an [etag], a ♥ button. */
/** The track playing, over its cover in a track list (PLAY-13): a speaker on a dimmed cover. */
struct PlayingMark: View {
    var body: some View {
        ZStack {
            Color.black.opacity(0.5)
            Image(systemName: "speaker.wave.2.fill").font(.caption).foregroundStyle(.white)
        }
        .clipShape(RoundedRectangle(cornerRadius: 6))
        .accessibilityLabel("Playing")
    }
}

struct TrackRow: View {
    var number: String?
    /// Room for [number] ("12", or a time on a station's page).
    var numberWidth: CGFloat = 32
    let title: String
    var detail = ""
    var imageUri: String?
    var etag = ""
    /// Play Next (false) / Add to Queue (true), when the row can be queued.
    var enqueue: ((Bool) -> Void)?
    /// The track's id, for Add to Playlist.
    var trackId: String?
    /// On a playlist's own page: removes this row from it.
    var removeFromPlaylist: (() -> Void)?
    let play: () -> Void
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var player: AudioPlayer
    @State private var hovering = false
    /// Bumped when a swipe queues the track, for its haptic.
    @State private var queued = 0

    /// The track playing (paused too), by ETag as its URL differs by queue (PLAY-13): a speaker
    /// in place of its number or over its cover, and its title in the accent colour. Streams and
    /// live radio have no ETag, so they mark nothing.
    private var nowPlaying: Bool { !etag.isEmpty && player.current?.etag == etag }

    var body: some View {
        HStack(spacing: 12) {
            if let number {
                Group {
                    if nowPlaying {
                        Image(systemName: "speaker.wave.2.fill").foregroundStyle(.tint)
                            .accessibilityLabel("Playing")
                    } else {
                        Text(number).monospacedDigit().foregroundStyle(.secondary)
                            .lineLimit(1).minimumScaleFactor(0.8)
                    }
                }
                .frame(width: numberWidth, alignment: .trailing)
            }
            if let imageUri {
                Artwork(url: imageUri).frame(width: 36, height: 36)
                    // over the cover only where there's no number to replace
                    .overlay { if nowPlaying && number == nil { PlayingMark() } }
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).lineLimit(1)
                    .foregroundStyle(nowPlaying ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary))
                if !detail.isEmpty {
                    Text(detail).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            Spacer()
            if !etag.isEmpty {
                DownloadBadge(etag: etag)
                #if os(macOS)
                // Shown while it's a favorite, or under the pointer.
                FavoriteButton(etag: etag).opacity(model.isFavorite(etag) || hovering ? 1 : 0)
                #else
                // No hover on a touch screen: always there (an outline when it isn't a favorite).
                FavoriteButton(etag: etag).foregroundStyle(model.isFavorite(etag) ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                #endif
            }
        }
        .padding(.vertical, 3)
        .contentShape(Rectangle())
        .onHover { hovering = $0 }
        .onTapGesture(perform: play)
        #if os(iOS)
        // Swipe right: Play Next; left: Add to Queue (in lists; elsewhere the long-press menu has them).
        .swipeActions(edge: .leading) {
            if let enqueue {
                Button { queued += 1; enqueue(false) } label: { Label("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") }
                    .tint(.orange)
            }
        }
        .swipeActions(edge: .trailing) {
            if let enqueue {
                Button { queued += 1; enqueue(true) } label: { Label("Add to Queue", systemImage: "text.append") }
                    .tint(.indigo)
            }
        }
        .sensoryFeedback(.success, trigger: queued)
        #endif
        .contextMenu {
            Button("Play", action: play)
            if let enqueue {
                Button("Play Next") { enqueue(false) }
                Button("Add to Queue") { enqueue(true) }
            }
            if let trackId {
                AddToPlaylistMenu(target: .track(trackId))
            }
            if let removeFromPlaylist {
                Button("Remove from Playlist", role: .destructive, action: removeFromPlaylist)
            }
            if !etag.isEmpty {
                Divider()
                Button(model.isFavorite(etag) ? "Remove from Favorites" : "Add to Favorites") {
                    model.toggleFavorite(etag)
                }
            }
        }
    }
}

/** Add to Playlist (LIB-13): the user's playlists, then New Playlist… (which asks for a name). */
struct AddToPlaylistMenu: View {
    let target: PlaylistTarget
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Menu {
            ForEach(model.playlists ?? [], id: \.id) { playlist in
                Button(playlist.name.trimmingCharacters(in: .whitespaces)) { model.add(target, to: playlist) }
            }
            if !(model.playlists ?? []).isEmpty { Divider() }
            Button("New Playlist…") { model.newPlaylistTarget = target }
        } label: {
            Label("Add to Playlist", systemImage: "text.badge.plus")
        }
    }
}

extension View {
    /** Asks the new playlist's name for New Playlist… in an Add to Playlist menu. */
    func newPlaylistPrompt(_ model: AppModel) -> some View {
        modifier(NewPlaylistPrompt(model: model))
    }
}

private struct NewPlaylistPrompt: ViewModifier {
    @ObservedObject var model: AppModel
    @State private var name = ""

    func body(content: Content) -> some View {
        content.alert(
            "New Playlist",
            isPresented: Binding(get: { model.newPlaylistTarget != nil }, set: { if !$0 { model.newPlaylistTarget = nil } })
        ) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) { name = "" }
            Button("Create") {
                if let target = model.newPlaylistTarget { model.add(target, toNewPlaylist: name) }
                name = ""
            }
            .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
        }
    }
}

/** ♥ for a track (by ETag): filled when it's a favorite; clicking toggles it. */
struct FavoriteButton: View {
    let etag: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let favorite = model.isFavorite(etag)
        Button { model.toggleFavorite(etag) } label: {
            Image(systemName: favorite ? "heart.fill" : "heart")
        }
        .buttonStyle(.borderless)
        .help(favorite ? "Remove from Favorites" : "Add to Favorites")
        .sensoryFeedback(.selection, trigger: favorite)
    }
}

struct SectionTitle: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).font(.title2.bold())
    }
}

/** A titled, horizontally scrolling row of albums; hidden when there are none. */
struct AlbumRow: View {
    let title: String
    let albums: [Album]

    var body: some View {
        if !albums.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title)
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 16) {
                        ForEach(albums, id: \.id) { album in
                            NavigationLink(value: Route.album(album.id)) {
                                AlbumCard(album: album).frame(width: 150)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.bottom, 8)
                }
            }
        }
    }
}

/** A titled, horizontally scrolling row of artists; hidden when there are none. */
struct ArtistRow: View {
    let title: String
    let artists: [Artist]

    var body: some View {
        if !artists.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title)
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 16) {
                        ForEach(artists, id: \.id) { artist in
                            NavigationLink(value: Route.artist(artist.id)) {
                                ArtistCard(artist: artist).frame(width: 120)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.bottom, 8)
                }
            }
        }
    }
}

extension View {
    /**
     * "Sign Out?" before signing out (SIGN-10), saying what goes with it: Recently Played on
     * this device (downloads stay).
     */
    func confirmSignOut(_ isPresented: Binding<Bool>, model: AppModel) -> some View {
        confirmationDialog("Sign Out?", isPresented: isPresented, titleVisibility: .visible) {
            Button("Sign Out", role: .destructive) { model.signOut() }
        } message: {
            #if os(macOS)
            Text("Recently Played on this Mac is cleared too. Downloads stay.")
            #else
            Text("Recently Played on this device is cleared too. Downloads stay.")
            #endif
        }
    }
}
