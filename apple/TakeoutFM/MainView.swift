import SwiftUI
import Shared

/** The main window: a sidebar of pages, the page (with its links), and the Now Playing bar. */
struct MainView: View {
    @EnvironmentObject private var model: AppModel

    enum Page: Hashable {
        case recentlyAdded, newReleases, recentlyPlayed, activity, artists, favorites, playlists, radio, podcasts
        case live, watch, movies, shows, downloads, nowPlaying
        case search(String)

        var title: String {
            switch self {
            case .recentlyAdded: return "Recently Added"
            case .newReleases: return "New Releases"
            case .recentlyPlayed: return "Recently Played"
            case .activity: return "Activity"
            case .artists: return "Artists"
            case .favorites: return "Favorites"
            case .playlists: return "Playlists"
            case .radio: return "Radio"
            case .podcasts: return "Podcasts"
            case .live: return "Live"
            case .watch: return "Watch"
            case .movies: return "Movies"
            case .shows: return "TV Shows"
            case .downloads: return "Downloads"
            case .nowPlaying: return "Now Playing"
            case .search(let query): return query
            }
        }

        var icon: String {
            switch self {
            case .recentlyAdded: return "plus.square.on.square"
            case .newReleases: return "sparkles"
            case .recentlyPlayed: return "clock.arrow.circlepath"
            case .activity: return "chart.bar"
            case .artists: return "music.mic"
            case .favorites: return "heart"
            case .playlists: return "music.note.list"
            case .radio: return "dot.radiowaves.left.and.right"
            case .podcasts: return "antenna.radiowaves.left.and.right"
            case .live: return "dot.radiowaves.up.forward"
            case .watch: return "play.tv"
            case .movies: return "film"
            case .shows: return "tv"
            case .downloads: return "arrow.down.circle"
            case .nowPlaying: return "play.circle"
            case .search: return "magnifyingglass"
            }
        }
    }

    @State private var page: Page? = .recentlyPlayed
    /// Where Now Playing was opened from, for closing it (⌘L again, or Esc).
    @State private var beforeNowPlaying: Page?
    @State private var path: [Route] = []
    @State private var query = ""
    @State private var showAccount = false
    @State private var confirmingSignOut = false
    @State private var linking = false
    @Environment(\.playVideo) private var playVideo
    @Environment(\.playLive) private var playLive

    private var musicPages: [Page] {
        var pages: [Page] = [.recentlyPlayed, .activity, .recentlyAdded, .newReleases, .artists, .favorites]
        if model.hasPlaylists { pages.append(.playlists) }
        pages.append(.radio)
        if model.hasPodcasts { pages.append(.podcasts) }
        return pages
    }

    private var videoPages: [Page] {
        var pages: [Page] = model.hasGuide ? [.live] : []
        guard model.hasMovies || model.hasShows else { return pages }
        pages.append(.watch)
        if model.hasMovies { pages.append(.movies) }
        if model.hasShows { pages.append(.shows) }
        return pages
    }

    /// A label over its value, in the account popover.
    private func accountRow(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.caption).foregroundStyle(.secondary)
            Text(value)
        }
    }

    /**
     * A page in the sidebar: a button filling the row, so every click has a handler. Clicking
     * the page that's already open goes back to its top, out of the pages opened from it (the
     * selection doesn't change then, so `onChange(of: page)` can't). The List keeps the
     * selection, for its highlight and the arrow keys.
     */
    private func sidebarRow(_ p: Page) -> some View {
        Button {
            if page == p {
                // Like a new selection below: not inside the sidebar's own handling.
                if !path.isEmpty { DispatchQueue.main.async { path = [] } }
            } else {
                page = p
            }
        } label: {
            Label(p.title, systemImage: p.icon)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .tag(p)
    }

    var body: some View {
        NavigationSplitView {
            List(selection: $page) {
                Section("Music") {
                    ForEach(musicPages, id: \.self) { sidebarRow($0) }
                }
                if !videoPages.isEmpty {
                    Section("Video") {
                        ForEach(videoPages, id: \.self) { sidebarRow($0) }
                    }
                }
                Section("On This Mac") {
                    sidebarRow(.nowPlaying)
                    sidebarRow(.downloads)
                }
            }
            .navigationSplitViewColumnWidth(min: 180, ideal: 200)
            .toolbar {
                ToolbarItem {
                    // Who's signed in, and where (the user once /api/me has said). A popover,
                    // not a menu, which would grey out text that isn't a command.
                    Button {
                        showAccount.toggle()
                    } label: {
                        Image(systemName: "person.crop.circle")
                    }
                    .help(model.serverUser.map { "Connected as \($0)" } ?? "Account")
                    .popover(isPresented: $showAccount, arrowEdge: .bottom) {
                        // As Linux's Account card: the server, then who's signed in to it.
                        VStack(alignment: .leading, spacing: 2) {
                            accountRow("Server", model.endpoint)
                            if let user = model.serverUser {
                                accountRow("Connected as", user).padding(.top, 8)
                            }
                            Divider().padding(.vertical, 8)
                            Button("Link a Device…") {
                                showAccount = false
                                linking = true
                            }
                            .padding(.bottom, 4)
                            Button("Sign Out…") {
                                showAccount = false
                                confirmingSignOut = true
                            }
                        }
                        .padding()
                        .frame(minWidth: 200, alignment: .leading)
                    }
                }
            }
        } detail: {
            // The bar is each page's own inset, inside the stack: one around the split view or
            // the stack doesn't reach the pages' scroll views, and it covered their last rows.
            NavigationStack(path: $path) {
                pageView(page ?? .recentlyPlayed)
                    .safeAreaInset(edge: .bottom) {
                        if page != .nowPlaying { NowPlayingBar() }
                    }
                    .navigationDestination(for: Route.self) {
                        RouteView(route: $0).safeAreaInset(edge: .bottom) { NowPlayingBar() }
                    }
            }
        }
        .searchable(text: $query, placement: .toolbar, prompt: "Artists, albums, tracks")
        .confirmSignOut($confirmingSignOut, model: model)
        .sheet(isPresented: $linking) {
            NavigationStack { LinkView() }
        }
        .newPlaylistPrompt(model)
        .onSubmit(of: .search) {
            let q = query.trimmingCharacters(in: .whitespaces)
            guard !q.isEmpty else { return }
            page = .search(q)
        }
        #if DEBUG
        // For testing video without the UI: `TakeoutFM -playVideo e-123` (add `-noProgress YES`).
        .onAppear {
            if let id = UserDefaults.standard.string(forKey: "playVideo") {
                playVideo(VideoPlayRequest(id: id))
            }
            // Live: `-livePage YES` opens the page (`-liveGuideGrid YES` for the grid, which
            // holds the On Now / Guide switch there while the app runs), `-playLive "Channel"`
            // plays a channel.
            if UserDefaults.standard.bool(forKey: "livePage") { page = .live }
            if let channel = UserDefaults.standard.string(forKey: "playLive") { playLive(channel) }
        }
        #endif
        .onChange(of: page) {
            // Now Playing is a page here: the bar, ⌘L and the sidebar all agree on whether it's open.
            if model.showNowPlaying != (page == .nowPlaying) { model.showNowPlaying = page == .nowPlaying }
            // After the sidebar's selection callback: changing the stack inside it re-enters
            // the sidebar's table (AppKit warns, and says it will assert).
            guard !path.isEmpty else { return }
            DispatchQueue.main.async { path = [] }
        }
        .onChange(of: model.showNowPlaying) {
            // opened from the bar or ⌘L: the page; closed (⌘L again, Esc): back where it was
            if model.showNowPlaying, page != .nowPlaying {
                beforeNowPlaying = page
                page = .nowPlaying
            } else if !model.showNowPlaying, page == .nowPlaying {
                page = beforeNowPlaying ?? .recentlyPlayed
            }
        }
        .overlay(alignment: .bottom) {
            if let message = model.message {
                Text(message)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(.regularMaterial, in: Capsule())
                    .padding(.bottom, 84)
                    .transition(.opacity)
            }
        }
        .animation(.default, value: model.message)
    }

    @ViewBuilder
    private func pageView(_ page: Page) -> some View {
        switch page {
        case .recentlyAdded:
            AlbumGrid(title: "Recently Added") { try await model.calls.recentlyAdded() }
        case .newReleases:
            AlbumGrid(title: "New Releases") { try await model.calls.doNewReleases() }  // Kotlin adds "do" to names starting with "new"
        case .recentlyPlayed: RecentlyPlayedView()
        case .activity: ActivityView()
        case .artists: ArtistList()
        case .favorites: FavoritesView()
        case .playlists: PlaylistList()
        case .radio: RadioView()
        case .podcasts: PodcastsView()
        case .live: LiveView()
        case .watch: WatchView()
        case .movies: PosterGrid(title: "Movies") { try await model.calls.movies() }
        case .shows: PosterGrid(title: "TV Shows") { try await model.calls.shows() }
        case .downloads: DownloadsView()
        case .nowPlaying: NowPlayingView(asPage: true).navigationTitle("Now Playing")
        case .search(let query): SearchView(query: query)
        }
    }
}

