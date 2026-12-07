import SwiftUI
import Shared

/** Every artist, A–Z. */
struct ArtistList: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Loaded(load: { try await model.calls.artists() }) { artists in
            List(artists, id: \.id) { artist in
                NavigationLink(value: Route.artist(artist.id)) {
                    HStack(spacing: 10) {
                        Artwork(url: artist.imageUri, symbol: "person.fill")
                            .frame(width: 28, height: 28)
                            .clipShape(Circle())
                        Text(artist.name)
                    }
                }
            }
        }
        .navigationTitle("Artists")
    }
}

struct ArtistCard: View {
    let artist: Artist

    var body: some View {
        VStack(spacing: 6) {
            Artwork(url: artist.imageUri, symbol: "person.fill")
                .aspectRatio(1, contentMode: .fit)
                .clipShape(Circle())
            Text(artist.name).font(.headline).lineLimit(1)
        }
    }
}

/** An artist: Shuffle / Radio mixes, popular tracks, releases by kind and similar artists. */
struct ArtistView: View {
    let artistId: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Loaded(load: { try await model.calls.artistDetails(artistId: artistId) }) { details in
            ArtistPage(artistId: artistId, details: details)
        }
    }
}

private struct ArtistPage: View {
    let artistId: String
    let details: ArtistDetails
    @EnvironmentObject private var model: AppModel

    /// All of Popular (up to ten), not just the first three.
    @State private var allPopular = false
    /// The hero's width, for its height (16:9, at most 360).
    @State private var heroWidth: CGFloat = 400
    /// 16:9 on the iPhone (at most 360); on the Mac a wide band (at most 220), so the albums
    /// show without scrolling.
    private var heroHeight: CGFloat {
        #if os(macOS)
        min(heroWidth * 0.3, 220)
        #else
        min(heroWidth * 9 / 16, 360)
        #endif
    }
    /// The hero has scrolled away: the bar shows the name.
    @State private var heroGone = false

    /// The shared favorite artists (LIB-6), which loading this page brought up to date.
    private var favorite: Bool { model.favoriteArtists.contains(details.artist.arid) }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                hero
                VStack(alignment: .leading, spacing: 28) {
                actionRow
                if !details.popular.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        SectionTitle("Popular")
                        // Three at first, as the phone shows; Show More for up to ten.
                        let popular = Array(details.popular.prefix(10))
                        ForEach(Array(popular.prefix(allPopular ? 10 : 3).enumerated()), id: \.offset) { index, track in
                            TrackRow(title: track.title, detail: track.album, imageUri: track.coverUri, etag: track.etag,
                                     enqueue: { model.enqueueTrack(track.id, last: $0) }, trackId: track.id) {
                                model.play { model.calls.tracksQueue(title: "Popular", tracks: details.popular, startIndex: Int32(index)) }
                            }
                        }
                        if popular.count > 3 {
                            Button(allPopular ? "Show Less" : "Show More") {
                                withAnimation { allPopular.toggle() }
                            }
                            .buttonStyle(.borderless)
                            .padding(.top, 2)
                        }
                    }
                }
                AlbumRow(title: "Albums", albums: details.albums)
                AlbumRow(title: "Singles & EPs", albums: details.singles)
                AlbumRow(title: "Other Releases", albums: details.otherReleases)
                ArtistRow(title: "Similar Artists", artists: details.similar)
                }
                .padding(.horizontal, 24)
            }
            .padding(.bottom, 24)
        }
        .coordinateSpace(name: "artistPage")
        #if os(iOS)
        // The hero runs up under the bar, as Apple Music's does.
        .ignoresSafeArea(edges: .top)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        // The name is on the hero: the bar's title fades in once the hero has scrolled away.
        .navigationTitle(heroGone ? details.artist.name : "")
        .animation(.easeInOut(duration: 0.2), value: heroGone)
    }

    /// What the row under the hero offers, in order (♥ is on the hero).
    private enum Action: Hashable { case shuffle, radio, setlists, wantList }

    private var actions: [Action] {
        var actions: [Action] = [.shuffle, .radio]
        if model.hasSetlists && !details.artist.arid.isEmpty { actions.append(.setlists) }
        actions.append(.wantList)
        return actions
    }

    /**
     * Shuffle, Radio, Setlists, Want List: as many as fit the width, the rest in a ⋯ menu at the
     * end (so a narrow window or a new page never wraps the row or grows the page). More buttons
     * beat icons: when dropping their icons fits more, they show text only (LIB-6). The buttons
     * shown share out the width, filling the row edge to edge; the ⋯ menu keeps its icons.
     */
    private var actionRow: some View {
        ViewThatFits(in: .horizontal) {
            ForEach((1...actions.count).reversed(), id: \.self) { count in
                actionRow(showing: count, icons: true)
                actionRow(showing: count, icons: false)
            }
        }
    }

    private func actionRow(showing count: Int, icons: Bool) -> some View {
        HStack(spacing: 10) {
            ForEach(actions.prefix(count), id: \.self) { action in
                // A flexible frame's ideal width is its label's, so ViewThatFits still measures
                // the natural row; the row it picks then stretches its buttons to fill.
                let button = actionButton(action)
                    .labelStyle(RowLabelStyle(icon: icons))
                if action == .shuffle {
                    button.buttonStyle(.borderedProminent)
                } else {
                    button.buttonStyle(.bordered)
                }
            }
            if actions.count > count {
                Menu {
                    ForEach(actions.dropFirst(count), id: \.self) { actionButton($0) }
                } label: {
                    Image(systemName: "ellipsis").frame(height: 20)
                }
                #if os(macOS)
                .menuIndicator(.hidden)
                #else
                .buttonStyle(.bordered)
                #endif
                .fixedSize()
                .accessibilityLabel("More")
            }
        }
        .lineLimit(1)
    }

    /** An action button's label: icon and title, or the title alone; as wide as the row allows. */
    private struct RowLabelStyle: LabelStyle {
        let icon: Bool
        func makeBody(configuration: Configuration) -> some View {
            Group {
                if icon {
                    HStack(spacing: 6) { configuration.icon; configuration.title }
                } else {
                    configuration.title
                }
            }
            .fixedSize()
            .frame(maxWidth: .infinity)
        }
    }

    @ViewBuilder
    private func actionButton(_ action: Action) -> some View {
        switch action {
        case .shuffle:
            Button { mix(.shuffle) } label: { Label("Shuffle", systemImage: "shuffle") }
        case .radio:
            Button { mix(.radio) } label: { Label("Radio", systemImage: "dot.radiowaves.left.and.right") }
        case .setlists:
            NavigationLink(value: Route.setlists(artistId: artistId, name: details.artist.name)) {
                Label("Setlists", systemImage: "music.mic")
            }
            .help("Concerts and what was played, from setlist.fm")
        case .wantList:
            NavigationLink(value: Route.wantList(artistId: artistId, name: details.artist.name)) {
                Label("Want List", systemImage: "rectangle.stack.badge.plus")
            }
            .help("Releases not in your library")
        }
    }

    /**
     * The artist's wide background image (else their photo, else an album cover blurred), full
     * width (16:9 on the iPhone, a lower band on the Mac), with the name and genre over a dark
     * fade at its foot, as on the phone and KDE app.
     */
    private var hero: some View {
        let image = details.artist.backgroundUri.isEmpty ? details.artist.imageUri : details.artist.backgroundUri
        // No picture of the artist: their first album's cover, blurred, rather than a grey box.
        let cover = image.isEmpty ? (details.albums.first ?? details.singles.first)?.coverUri ?? "" : ""
        return ZStack(alignment: .bottomLeading) {
            if image.isEmpty && !cover.isEmpty {
                Artwork(url: cover).blur(radius: 30).scaleEffect(1.2)
            } else {
                // the whole picture, never cropped, over a blur of itself (LIB-6)
                HeroImage(url: image, symbol: "person.fill")
            }
            LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .center, endPoint: .bottom)
            HStack(alignment: .bottom, spacing: 16) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(details.artist.name)
                        .font(.largeTitle.bold())
                        .lineLimit(2)
                    if !details.artist.genre.isEmpty {
                        Text(details.artist.genre).opacity(0.85)
                    }
                }
                Spacer(minLength: 0)
                // ♥ on the artist itself, by its name
                if !details.artist.arid.isEmpty {
                    Button { model.toggleFavoriteArtist(details.artist) } label: {
                        Image(systemName: favorite ? "heart.fill" : "heart")
                            .font(.title)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .help(favorite ? "Remove from Favorites" : "Add to Favorites")
                    .accessibilityLabel(favorite ? "Remove from Favorites" : "Add to Favorites")
                }
            }
            .foregroundStyle(.white)
            .padding(24)
        }
        .frame(maxWidth: .infinity)
        .frame(height: heroHeight)
        .clipped()
        .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { heroWidth = $0 }
        // gone once its foot is under the bar
        .onGeometryChange(for: Bool.self, of: { $0.frame(in: .named("artistPage")).maxY < 100 }) { heroGone = $0 }
    }

    private func mix(_ mix: ArtistMix) {
        model.play { try await model.calls.artistQueue(artistId: artistId, mix: mix) }
    }

}

/** A row that opens another page: an icon, a title and what it is, and a chevron. */
struct PageLink: View {
    let route: Route
    let symbol: String
    let title: String
    let detail: String
    /// In a List, which draws its own chevron on the iPhone.
    var inList = false

    var body: some View {
        NavigationLink(value: route) {
            HStack(spacing: 12) {
                Image(systemName: symbol).font(.title2).foregroundStyle(.tint).frame(width: 32)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.headline)
                    Text(detail).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                #if os(iOS)
                if !inList { Image(systemName: "chevron.right").foregroundStyle(.tertiary) }
                #else
                Image(systemName: "chevron.right").foregroundStyle(.tertiary)
                #endif
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/**
 * An artist's Want List (LIB-16, the server's /api/artists/{id}/wantlist): the releases the
 * library doesn't have, newest first, each with where to look for it: Amazon and CamelCamelCamel
 * (when MusicBrainz has an ASIN), MusicBrainz and a web search. Clicking a release opens Amazon,
 * else MusicBrainz, else the search.
 */
struct WantListView: View {
    let artistId: String
    let artistName: String
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Loaded(load: { try await model.calls.wantList(artistId: artistId) }) { releases in
            if releases.isEmpty {
                ContentUnavailableView("Nothing Wanted", systemImage: "opticaldisc",
                                       description: Text("Your library has every release the server knows of."))
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        Text(artistName).font(.title2.bold()).padding(.bottom, 4)
                        ForEach(releases, id: \.self) { WantedReleaseRow(release: $0) }
                    }
                    .padding(24)
                }
            }
        }
        .navigationTitle("Want List")
    }
}

/** A release the library doesn't have: its cover, name, year, kind and country, and where to look. */
private struct WantedReleaseRow: View {
    let release: WantedRelease
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 16) {
                Artwork(url: release.coverUri, symbol: "opticaldisc")
                    .frame(width: 72, height: 72)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                VStack(alignment: .leading, spacing: 4) {
                    Text(release.name).font(.headline).lineLimit(2)
                    Text([release.year, release.type, release.country].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    #if os(macOS)
                    linkRow.padding(.top, 2)
                    #endif
                }
                Spacer(minLength: 0)
            }
            #if os(iOS)
            // As on the phone: one row across the bottom of the card, under the cover too.
            linkRow
            #endif
        }
        .padding(12)
        .background(.quaternary.opacity(0.4), in: RoundedRectangle(cornerRadius: 10))
        .contentShape(RoundedRectangle(cornerRadius: 10))
        .onTapGesture {
            let first = [release.amazonUri, release.musicBrainzUri, release.searchUri].first { !$0.isEmpty }
            if let first, let url = URL(string: first) { openURL(url) }
        }
    }

    /// Where to look for it, onto a second line where they don't fit (never broken mid-word).
    private var linkRow: some View {
        FlowRow(spacing: 20) {
            ForEach(links, id: \.0) { label, uri in
                if let url = URL(string: uri) { Link(label, destination: url).lineLimit(1).fixedSize() }
            }
        }
        .font(.subheadline)
    }

    /// Where to look for it: CamelCamelCamel only with an Amazon link (it's keyed by the ASIN).
    private var links: [(String, String)] {
        var links: [(String, String)] = []
        if !release.amazonUri.isEmpty {
            links.append(("Amazon", release.amazonUri))
            #if os(iOS)
            links.append(("Camel", release.camelUri))  // as the phone's: the full name wraps
            #else
            links.append(("CamelCamelCamel", release.camelUri))
            #endif
        }
        if !release.musicBrainzUri.isEmpty { links.append(("MusicBrainz", release.musicBrainzUri)) }
        if !release.searchUri.isEmpty { links.append(("Search", release.searchUri)) }
        return links
    }
}
