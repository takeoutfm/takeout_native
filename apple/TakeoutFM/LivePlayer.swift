import Combine
import MediaPlayer
import Shared
import SwiftUI
#if os(macOS)
import VLCKit
#else
import MobileVLCKit
#endif

/** A channel to watch live; a new one each time it's picked, so picking it again retunes. */
struct LiveRequest: Hashable, Identifiable {
    let channel: String
    let id = UUID()
}

/** Opens the live player on a channel: the Mac's Live window, iOS's full-screen player. */
struct PlayLiveAction {
    let run: (String) -> Void
    func callAsFunction(_ channel: String) { run(channel) }
}

private struct PlayLiveKey: EnvironmentKey {
    static let defaultValue = PlayLiveAction { _ in }
}

extension EnvironmentValues {
    var playLive: PlayLiveAction {
        get { self[PlayLiveKey.self] }
        set { self[PlayLiveKey.self] = newValue }
    }
}

/** The server's time now, in epoch ms, for a guide that arrived with [skewMs]. */
func serverNowMs(skewMs: Int64) -> Int64 {
    Int64(Date().timeIntervalSince1970 * 1000) + skewMs
}

/** "9:30 PM" for an epoch-ms time. */
func clockTime(_ ms: Int64) -> String {
    Date(timeIntervalSince1970: Double(ms) / 1000).formatted(date: .omitted, time: .shortened)
}

/** A guide program's title, "Off Air" when it has left the library. */
func programTitle(_ p: LiveProgram) -> String {
    p.kind == "offair" ? "Off Air" : p.title
}

/**
 * Live TV with VLCKit, as the other apps' live players: plays whatever is on a channel from
 * where it is now by the server's clock, then follows the schedule (the shared `tune` decides
 * what's on: a program from its offset, break music fading out when the next program cuts it
 * off, or the up-next slate). Pausing or rewinding puts you behind live until the program's file ends or
 * Jump to Live. Watch progress isn't written, so flipping past things doesn't fill Continue
 * Watching.
 */
@MainActor
final class LivePlayerModel: NSObject, ObservableObject, VLCMediaPlayerDelegate {
    @Published private(set) var channel = ""
    /** The last `tune` answer. */
    @Published private(set) var tuned: LiveTune? {
        didSet { if tuned != oldValue { nowPlayingChanged() } }
    }
    @Published private(set) var behind = false {
        didSet { if behind != oldValue { nowPlayingChanged() } }
    }
    @Published private(set) var error: String?
    /** The server's time, in epoch ms, ticking along. */
    @Published private(set) var now: Int64 = 0
    @Published private(set) var isPlaying = false {
        didSet { if isPlaying != oldValue { updateNowPlaying() } }
    }
    @Published private(set) var isBuffering = false
    /** The program's file ended before its slot: the slate until the slot's end. */
    @Published private(set) var fileEnded = false {
        didSet { if fileEnded != oldValue { nowPlayingChanged() } }
    }
    @Published private(set) var audioTracks: [MediaTrack] = []
    @Published private(set) var subtitleTracks: [MediaTrack] = []
    @Published private(set) var audioTrack: Int32 = -1
    @Published private(set) var subtitleTrack: Int32 = -1

    #if os(macOS)
    let videoView = VLCVideoView()
    #else
    let videoView = UIView()
    #endif
    private let calls: SwiftCalls
    private let player = VLCMediaPlayer()
    /** When the program's place was last saved (LIVE-11: each minute while it plays). */
    private var lastWatchSave = Date.distantPast
    /** Bumped by each tune, so a late answer for an old one is dropped. */
    private var generation = 0
    private var retune: Task<Void, Never>?
    /** The clock for what's drawn (once a second), only while it's shown (`showsClock`). */
    private var clock: Timer?
    /** Break music fading out: runs only from the fade's start to the music's end. */
    private var fade: Task<Void, Never>?

    /**
     * Whether something shows the time (the controls, or the slate's countdown): the clock
     * ticks only then. Programmes and songs don't need it: each waits for its own end.
     */
    var showsClock = false {
        didSet { if showsClock != oldValue { updateClock() } }
    }
    private var started = false
    /** The stream registered with the proxy, while one is. */
    private var proxied: String?
    /** This program's subtitles were set as picked last (once VLC listed them). */
    private var subtitlesChosen = false
    /** How near live a place counts as live (as the TV's: a seek lands about where it was asked). */
    private let liveSlackMs: Int64 = 2_000
    /** The program's (or song's) picture, for the lock screen and Control Center. */
    private var artwork: LoadedArtwork?
    private var artworkTask: Task<Void, Never>?

    var program: LiveProgram? { tuned?.program }
    var track: LiveProgram? { tuned?.track }
    var next: LiveProgram? { tuned?.next }
    var playingProgram: Bool { tuned?.kind == "program" && !fileEnded }
    /** Showing the up-next slate: a break, a program off air, or a file that ended early. */
    var showSlate: Bool {
        guard let tuned, error == nil else { return false }
        return tuned.kind == "music" || tuned.kind == "slate" || fileEnded
    }

    init(calls: SwiftCalls) {
        self.calls = calls
        super.init()
        #if os(macOS)
        videoView.backColor = .black
        #else
        videoView.backgroundColor = .black
        #endif
        player.drawable = videoView
        player.delegate = self
    }

    /** Plays [name] from what's on now. */
    func play(_ name: String) {
        // the system's controls are this player's while it's open (as music's are otherwise)
        SystemControls.shared.claim(self)
        channel = name
        tune()
    }

    /**
     * Back after the Mac slept or the app was in the background: what played on meanwhile is
     * gone by, so tune to what's on now (unless watching behind live, which stays put).
     */
    func resumeLive() {
        guard tuned != nil, !(behind && playingProgram) else { return }
        tune()
    }

    /** Asks what's on now and plays it. */
    func tune() {
        leaveWatch()
        generation += 1
        let g = generation
        behind = false
        error = nil
        retune?.cancel()
        Task {
            let answer: LiveTune
            do {
                answer = try await calls.tune(channel: channel)
            } catch {
                guard g == generation else { return }
                tuned = nil
                stop()
                self.error = "Couldn't load the guide. Retrying…"
                wait(ms: 30_000)
                return
            }
            guard g == generation else { return }
            tuned = answer
            fileEnded = false
            now = serverNowMs(skewMs: answer.skewMs)
            updateClock()
            scheduleFade(answer)
            switch answer.kind {
            case "program", "music":
                guard let p = answer.kind == "program" ? answer.program : answer.track else { return }
                await load(p.videoUri, offsetMs: answer.offsetMs, generation: g)
                wait(ms: answer.untilMs - serverNowMs(skewMs: answer.skewMs))
            case "slate":
                stop()
                wait(ms: answer.untilMs > 0 ? answer.untilMs - serverNowMs(skewMs: answer.skewMs) : 5 * 60_000)
            default:
                stop()
                self.error = "\(channel) isn't on right now."
                wait(ms: 30_000)
            }
        }
    }

    func togglePause() {
        guard playingProgram else { return }
        if player.isPlaying {
            player.pause()
            saveWatch()
            behind = true
        } else {
            player.play()
        }
    }

    /**
     * Rewinds or goes forward [seconds] in the program (LIVE-8, as the TV's << and >>): back from
     * live puts the viewer behind live, so the program plays on past its slot; forward never
     * goes past live, and reaching it while playing is being at live again (paused, still behind).
     */
    func jump(seconds: Int32) {
        guard playingProgram, started, let live = livePositionMs else { return }
        let target = max(0, mediaPositionMs + Int64(seconds) * 1000)
        if target < live - liveSlackMs {
            player.time = VLCTime(int: Int32(clamping: target))
            behind = true
        } else {
            player.time = VLCTime(int: Int32(clamping: live))
            // playing (a seek buffers, so not paused rather than isPlaying)
            if behind && player.state != .paused { backAtLive() }
        }
        positionChanged()
    }

    /** Where the viewer is in the program (epoch ms by the guide's clock): live, or behind it. */
    var watchingMs: Int64 {
        guard behind, playingProgram, started, let p = program else { return now }
        return p.startMs + mediaPositionMs
    }

    /**
     * Where live is in the program's media now (ms from its start), while a program plays: by
     * the clock, less how far a viewer at live trails it (the stream's start-up, a few seconds).
     */
    private var livePositionMs: Int64? {
        guard playingProgram, let p = program, let tuned else { return nil }
        return serverNowMs(skewMs: tuned.skewMs) - p.startMs - liveLagMs
    }

    /** How far the picture trails the clock while at live (measured as it plays). */
    private var liveLagMs: Int64 = 0
    /** A longer "lag" is a place not yet right (the file still seeking to its start). */
    private let maxLiveLagMs: Int64 = 30_000

    /** At live again after being behind: the slot's end retunes again (the one passed by is gone). */
    private func backAtLive() {
        behind = false
        guard let tuned else { return }
        wait(ms: tuned.untilMs - serverNowMs(skewMs: tuned.skewMs))
    }

    /** The place shown moved: the progress bar and Now Playing follow at once. */
    private func positionChanged() {
        objectWillChange.send()
        updateNowPlaying()
    }

    func selectAudio(_ index: Int32) {
        player.currentAudioTrackIndex = index
        audioTrack = index
        // The language picked becomes the preference for the next title, as in the video player.
        if let media = player.media {
            AudioTrackRanking.remember(AudioTrackRanking.tracks(media).first { $0.id == index }?.language)
        }
    }

    func selectSubtitle(_ index: Int32) {
        player.currentVideoSubTitleIndex = index
        subtitleTrack = index
        // followed by language to the programs after (and the video player's titles)
        player.rememberSubtitle(index)
    }

    /** Stops for good (the player closed). */
    func close() {
        leaveWatch()
        generation += 1
        retune?.cancel()
        fade?.cancel()
        clock?.invalidate()
        clock = nil
        artworkTask?.cancel()
        stop()
        tuned = nil
        SystemControls.shared.release(self)
    }

    /** What's on, or what can be done, changed: Now Playing and its commands follow. */
    private func nowPlayingChanged() {
        SystemControls.shared.commandsChanged(self)
        loadArtwork()
        updateNowPlaying()
    }

    /// What's shown: the program, or the song of break music, or what's up next on the slate.
    private var shownProgram: LiveProgram? {
        playingProgram ? program : (tuned?.kind == "music" ? track : nil) ?? next
    }

    private func loadArtwork() {
        let p = shownProgram
        let url = p.map { $0.imageUri.isEmpty ? $0.backdropUri : $0.imageUri } ?? ""
        guard url != artwork?.url else { return }
        artworkTask?.cancel()
        artwork = nil
        guard !url.isEmpty else { return }
        artworkTask = Task {
            let loaded = await LoadedArtwork.load(url)
            guard !Task.isCancelled else { return }
            artwork = loaded
            updateNowPlaying()
        }
    }

    /**
     * The lock screen's and Control Center's Now Playing (the Mac's too), as the banner says it:
     * the program (or the song over a break, or what's up next), the channel, Behind live.
     */
    private func updateNowPlaying() {
        guard let tuned else { return }
        let title: String
        if playingProgram, let p = program {
            title = programTitle(p)
        } else if tuned.kind == "music", let song = track {
            title = song.title
        } else if let next {
            title = "Up next: \(programTitle(next))"
        } else {
            title = channel
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: [channel, behind && playingProgram ? "Behind live" : ""]
                .filter { !$0.isEmpty }.joined(separator: " · "),
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.video.rawValue,
            MPNowPlayingInfoPropertyIsLiveStream: true,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
        ]
        if tuned.kind == "music", let song = track, !song.subtitle.isEmpty {
            info[MPMediaItemPropertyAlbumTitle] = song.subtitle
        } else if let p = program, playingProgram, p.kind == "episode", !p.subtitle.isEmpty {
            info[MPMediaItemPropertyAlbumTitle] = p.subtitle
        }
        if let image = artwork?.image { info[MPMediaItemPropertyArtwork] = image.nowPlayingArtwork }
        SystemControls.shared.publish(info, playing: isPlaying, from: self)
    }

    /** Tunes again in [ms] (a second at least, five minutes at most). */
    private func wait(ms: Int64) {
        retune?.cancel()
        let delay = min(max(ms, 1000), 5 * 60_000)
        retune = Task {
            try? await Task.sleep(for: .milliseconds(delay))
            guard !Task.isCancelled else { return }
            // The slot hasn't ended: woken early (the sleep and the server's clock drift apart),
            // or by the five-minute cap on a longer program. Tuning now would reload what's
            // playing and start its watch over, so 10 minutes were never reached (LIVE-6,
            // LIVE-11). Wait out the rest instead. As on Linux.
            if let until = tuned?.untilMs, case let left = until - serverNowMs(skewMs: tuned?.skewMs ?? 0),
               left > 0 {
                wait(ms: left + 20)
                return
            }
            // Behind live, the program plays on until its file ends.
            if !(behind && playingProgram) { tune() }
        }
    }

    private func load(_ uri: String, offsetMs: Int64, generation g: Int) async {
        stop()
        isBuffering = true
        do {
            // Takeout's own streams go through the proxy (VLC can't send the token).
            var url = URL(string: uri)
            if let authorization = calls.mediaAuthorization(url: uri) {
                let stream = try await StreamProxy.shared.register(location: uri, authorization: authorization)
                guard g == generation else {
                    StreamProxy.shared.unregister(stream.id)
                    return
                }
                proxied = stream.id
                url = stream.url
            }
            guard let url else { throw URLError(.badURL) }
            liveLagMs = 0
            let media = VLCMedia(url: url)
            if offsetMs > 0 { media.addOption(":start-time=\(Double(offsetMs) / 1000)") }
            player.media = media
            player.audio?.volume = 100
            player.play()
        } catch {
            guard g == generation else { return }
            NSLog("Live \(channel) failed: \(error)")
            isBuffering = false
            self.error = "Couldn't play this."
        }
    }

    private func stop() {
        player.stop()
        if let proxied { StreamProxy.shared.unregister(proxied) }
        proxied = nil
        started = false
        isPlaying = false
        isBuffering = false
        audioTracks = []
        subtitleTracks = []
    }

    /** Starts or stops the once-a-second clock as something shows it. */
    private func updateClock() {
        if showsClock, tuned != nil {
            guard clock == nil else { return }
            tick()
            clock = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
                Task { @MainActor in self?.tick() }
            }
        } else {
            clock?.invalidate()
            clock = nil
        }
    }

    private func tick() {
        guard let tuned else { return }
        now = serverNowMs(skewMs: tuned.skewMs)
    }

    /**
     * Break music cut off by the next program fades out over its last seconds: waits for the
     * fade's start, then lowers the volume every 100 ms until the music's end.
     */
    private func scheduleFade(_ tune: LiveTune) {
        fade?.cancel()
        guard tune.kind == "music", tune.fadeFromMs > 0 else { return }
        fade = Task {
            let wait = tune.fadeFromMs - serverNowMs(skewMs: tune.skewMs)
            if wait > 0 { try? await Task.sleep(for: .milliseconds(wait)) }
            while !Task.isCancelled {
                let n = serverNowMs(skewMs: tune.skewMs)
                let left = Double(tune.untilMs - n) / Double(max(tune.untilMs - tune.fadeFromMs, 1))
                player.audio?.volume = Int32(max(0, min(1, left)) * 100)
                if n >= tune.untilMs { break }
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
    }

    private func refreshTracks() {
        audioTracks = player.labelledAudioTracks
        subtitleTracks = player.subtitleTrackList
        audioTrack = player.currentAudioTrackIndex
        subtitleTrack = player.currentVideoSubTitleIndex
        #if DEBUG
        NSLog("Live tracks: audio \(audioTracks.map(\.name)) (\(audioTrack)), subtitles \(subtitleTracks.map(\.name)) (\(subtitleTrack))")
        #endif
    }

    // MARK: Keeping the place of what's watched (LIVE-11)

    /** Where the player is in the program's media, and its length (ms). */
    private var mediaPositionMs: Int64 { Int64(player.time.intValue) }
    private var mediaLengthMs: Int64 { Int64(player.media?.length.intValue ?? 0) }

    /**
     * Saves the program's place if it's been watched 10 minutes (the shared `LiveWatch` decides):
     * on pause, each minute while it plays, and before the Mac sleeps or the app goes to the
     * background.
     */
    func saveWatch() {
        guard player.media != nil, started else { return }
        lastWatchSave = Date()
        calls.liveWatchSave(positionMs: mediaPositionMs, durationMs: mediaLengthMs)
    }

    /** Saves and forgets the program: the next slot, another channel, its file ended, closing. */
    private func leaveWatch() {
        guard player.media != nil, started else { return }
        calls.liveWatchLeave(positionMs: mediaPositionMs, durationMs: mediaLengthMs)
    }

    /** Playback started on a newly loaded file: its best audio track and the subtitles as chosen. */
    private func didStart() {
        started = true
        // A program (not break music) begins being watched from where it started.
        if tuned?.kind == "program", let etag = tuned?.program?.etag, !etag.isEmpty {
            calls.liveWatchBegin(etag: etag, positionMs: mediaPositionMs)
            lastWatchSave = Date()
        }
        player.chooseBestAudioTrack()
        subtitlesChosen = player.applySubtitlePreference()
        refreshTracks()
    }

    // MARK: VLCMediaPlayerDelegate (VLCKit calls these on the main thread)

    nonisolated func mediaPlayerStateChanged(_ aNotification: Notification) {
        Task { @MainActor in self.stateChanged() }
    }

    nonisolated func mediaPlayerTimeChanged(_ aNotification: Notification) {
        Task { @MainActor in self.timeChanged() }
    }

    private func stateChanged() {
        let state = player.state
        isPlaying = player.isPlaying
        switch state {
        case .opening:
            isBuffering = true
        case .ended:
            fileFinished()
        case .paused:
            // VLC can stop paused at a file's end instead of saying Ended (not on Stopped:
            // a retune stops the file just as it ends)
            if player.isAtEnd { fileFinished() }
        case .error:
            NSLog("VLC error playing live \(channel)")
            isBuffering = false
            error = "Couldn't play this."
        default:
            break
        }
    }

    /**
     * The file played to its end. Behind live: back to whatever is on now. A file shorter than
     * its slot: the slate until the slot ends (the retune is already set for then).
     */
    private func fileFinished() {
        leaveWatch()
        if behind {
            tune()
        } else if tuned?.kind == "program" {
            fileEnded = true
        }
    }

    private func timeChanged() {
        isPlaying = player.isPlaying
        isBuffering = false
        // VLCKit 3 keeps saying "buffering" while it plays; a moving clock shows it started.
        if !started && player.isPlaying { didStart() }
        if playingProgram && Date().timeIntervalSince(lastWatchSave) > 60 { saveWatch() }
        // at live, how far the picture trails the clock: live for rewinding and going forward
        // (once started, and only a lag that's a lag: before the start-time seek, the place is 0)
        if started && playingProgram && !behind && player.isPlaying, let p = program, let tuned,
           case let lag = serverNowMs(skewMs: tuned.skewMs) - p.startMs - mediaPositionMs,
           lag >= 0 && lag < maxLiveLagMs {
            liveLagMs = lag
        }
        // Tracks can appear after the first frames (e.g. subtitles in a later cluster).
        if started && !subtitlesChosen { subtitlesChosen = player.applySubtitlePreference() }
        if started && (audioTracks.isEmpty || subtitleTracks.isEmpty) { refreshTracks() }
    }
}

/**
 * The system's controls for live TV, as in the player: play / pause and skip back and ahead, of a
 * program only (pausing or rewinding puts it behind live; ahead stops at live).
 */
extension LivePlayerModel: SystemControllable {
    var systemCommands: SystemCommands { SystemCommands(playPause: playingProgram, skip: playingProgram) }
    func systemPlay() { if !isPlaying { togglePause() } }
    func systemPause() { if isPlaying { togglePause() } }
    func systemTogglePlay() { togglePause() }
    func systemSkip(seconds: Double) { jump(seconds: Int32(seconds.rounded())) }
    func publishNowPlaying() { updateNowPlaying() }
}

// MARK: - Pieces of both apps' live players

/**
 * The live player's titles, over its progress as the video player's are over its slider: the
 * program, then the channel (and Behind live), then what's next.
 */
struct LiveBanner: View {
    @ObservedObject var live: LivePlayerModel

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(heading)
                .font(.title3.weight(.semibold))
                .lineLimit(1)
            Text(details)
                .font(.callout)
                .opacity(0.8)
                .lineLimit(1)
            if let next = live.next, live.program != nil {
                Text("Next: \(clockTime(next.startMs)) · \(programTitle(next))")
                    .font(.callout)
                    .opacity(0.7)
                    .lineLimit(1)
            }
        }
    }

    private var heading: String {
        if let p = live.program { return programTitle(p) }
        if let next = live.next { return "Up next: \(programTitle(next))" }
        return live.channel
    }

    private var details: String {
        [
            live.channel,
            live.program?.block ?? "",
            live.program?.kind == "episode" ? live.program?.subtitle ?? "" : "",
            live.tuned?.left ?? "",
            live.behind ? "Behind live" : "",
        ].filter { !$0.isEmpty }.joined(separator: " · ")
    }
}

/** The up-next slate over a break (with its music) or a program off air. */
struct LiveSlate: View {
    @ObservedObject var live: LivePlayerModel

    var body: some View {
        VStack(spacing: 8) {
            if let track = live.track {
                HStack(spacing: 12) {
                    if !track.imageUri.isEmpty {
                        Artwork(url: track.imageUri, symbol: "music.note").frame(width: 56, height: 56)
                    }
                    VStack(alignment: .leading) {
                        Text(track.title).bold().lineLimit(1)
                        Text(track.subtitle).opacity(0.7).lineLimit(1)
                    }
                }
            } else if live.program != nil {
                Text("Off Air").bold()
            }
            Text(live.next == nil ? "Nothing scheduled yet" : "Up next").opacity(0.7)
            if let next = live.next {
                Text(programTitle(next))
                    .font(.title2.bold())
                    .multilineTextAlignment(.center)
                if next.startMs > live.now {
                    Text("Starts in \(countdown(next.startMs - live.now))").monospacedDigit()
                }
            }
        }
        .padding(24)
        .frame(maxWidth: 420)
        .background(.black.opacity(0.8), in: RoundedRectangle(cornerRadius: 12))
        .foregroundStyle(.white)
        .padding()
    }

    private func countdown(_ ms: Int64) -> String {
        let s = max(0, Int(ms / 1000))
        return s >= 3600
            ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String(format: "%d:%02d", s / 60, s % 60)
    }
}

/**
 * The program's progress in the slider's place: its start, the bar and its end, then at the
 * bar's end a red LIVE while live, or a Jump to Live button once paused behind it.
 */
struct LiveProgress: View {
    @ObservedObject var live: LivePlayerModel
    /** Called when Jump to Live is used (the controls stay up a while). */
    var jumped: () -> Void = {}

    var body: some View {
        if let p = live.program {
            HStack(spacing: 10) {
                Text(clockTime(p.startMs))
                ProgressView(value: Double(min(max(live.watchingMs - p.startMs, 0), p.endMs - p.startMs)),
                             total: Double(max(p.endMs - p.startMs, 1)))
                    .tint(.white)
                Text(clockTime(p.endMs))
                if live.behind {
                    Button {
                        live.tune()
                        jumped()
                    } label: {
                        pill(Label("Jump to Live", systemImage: "forward.end.fill"))
                            .background(Color.white.opacity(0.25), in: Capsule())
                    }
                    .buttonStyle(.plain)
                } else {
                    pill(Text("LIVE")).background(Color.red, in: Capsule())
                }
            }
            .font(.caption.monospacedDigit())
            .lineLimit(1)
        }
    }

    private func pill(_ content: some View) -> some View {
        content
            .font(.caption.bold())
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .foregroundStyle(.white)
            .fixedSize()
    }
}

/** The audio and subtitle menus, as the video player's. */
struct LiveTrackMenus: View {
    @ObservedObject var live: LivePlayerModel

    var body: some View {
        if live.audioTracks.count > 1 {
            Menu {
                ForEach(live.audioTracks) { track in
                    Toggle(isOn: Binding(
                        get: { live.audioTrack == track.index },
                        set: { _ in live.selectAudio(track.index) }
                    )) {
                        Text(track.name)
                        if !track.detail.isEmpty { Text(track.detail) }
                    }
                }
            } label: { Image(systemName: "waveform") }
            .menuIndicator(.hidden)
            .fixedSize()
            .help("Audio")
        }
        if !live.subtitleTracks.isEmpty {
            Menu {
                ForEach(live.subtitleTracks) { track in
                    Toggle(track.name, isOn: Binding(
                        get: { live.subtitleTrack == track.index },
                        set: { _ in live.selectSubtitle(track.index) }
                    ))
                }
            } label: { Image(systemName: "captions.bubble") }
            .menuIndicator(.hidden)
            .fixedSize()
            .help("Subtitles")
        }
    }
}
