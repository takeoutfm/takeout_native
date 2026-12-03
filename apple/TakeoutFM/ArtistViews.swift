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

    /// The shared favorite artists (LIB-6), which loading this page brought up to date.
    private var favorite: Bool { model.favoriteArtists.contains(details.artist.arid) }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                HeaderStack(alignment: .bottom) {
                    Artwork(url: details.artist.imageUri, symbol: "person.fill")
                        .frame(width: 180, height: 180)
                        .clipShape(Circle())
                    VStack(alignment: .leading, spacing: 8) {
                        Text(details.artist.name).font(.largeTitle.bold())
                        if !details.artist.genre.isEmpty {
                            Text(details.artist.genre).foregroundStyle(.secondary)
                        }
                        FlowRow {
                            Button { mix(.shuffle) } label: { Label("Shuffle", systemImage: "shuffle") }
                                .buttonStyle(.borderedProminent)
                            Button { mix(.radio) } label: { Label("Radio", systemImage: "dot.radiowaves.left.and.right") }
                            if !details.artist.arid.isEmpty {
                                Button { model.toggleFavoriteArtist(details.artist) } label: {
                                    Image(systemName: favorite ? "heart.fill" : "heart")
                                }
                                .help(favorite ? "Remove from Favorites" : "Add to Favorites")
                            }
                        }
                        .buttonStyle(.bordered)
                    }
                }
                if !details.popular.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        SectionTitle("Popular")
                        ForEach(Array(details.popular.prefix(10).enumerated()), id: \.offset) { index, track in
                            TrackRow(title: track.title, detail: track.album, imageUri: track.coverUri, etag: track.etag,
                                     enqueue: { model.enqueueTrack(track.id, last: $0) }, trackId: track.id) {
                                model.play { model.calls.tracksQueue(title: "Popular", tracks: details.popular, startIndex: Int32(index)) }
                            }
                        }
                    }
                }
                AlbumRow(title: "Albums", albums: details.albums)
                AlbumRow(title: "Singles & EPs", albums: details.singles)
                AlbumRow(title: "Other Releases", albums: details.otherReleases)
                ArtistRow(title: "Similar Artists", artists: details.similar)
                // The artist's concerts from setlist.fm (LIB-17), when the server has them.
                if model.hasSetlists && !details.artist.arid.isEmpty {
                    PageLink(route: .setlists(artistId: artistId, name: details.artist.name), symbol: "music.mic",
                             title: "Setlists", detail: "Concerts and what was played, from setlist.fm")
                }
                // The releases the library doesn't have (the server's Want List), last.
                PageLink(route: .wantList(artistId: artistId, name: details.artist.name), symbol: "rectangle.stack.badge.plus",
                         title: "Want List", detail: "Releases not in your library")
            }
            .padding(24)
        }
        .navigationTitle(details.artist.name)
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

    var body: some View {
        NavigationLink(value: route) {
            HStack(spacing: 12) {
                Image(systemName: symbol).font(.title2).foregroundStyle(.tint).frame(width: 32)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.headline)
                    Text(detail).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundStyle(.tertiary)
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
