import MediaPlayer
import SwiftUI

/** What a player lets the system's controls do (the lock screen, Control Center, media keys). */
struct SystemCommands {
    var playPause = true
    var previousNext = false
    /** Back and ahead by [skipSeconds]. */
    var skip = false
    var skipSeconds = 10.0
    /** Dragging the system's seek bar. */
    var seek = false
}

/** A player the system's controls can drive. */
@MainActor
protocol SystemControllable: AnyObject {
    var systemCommands: SystemCommands { get }
    func systemPlay()
    func systemPause()
    func systemTogglePlay()
    func systemNext()
    func systemPrevious()
    func systemSkip(seconds: Double)
    func systemSeek(to seconds: Double)
    /** Publishes this player's Now Playing info (it has just become the one shown). */
    func publishNowPlaying()
}

extension SystemControllable {
    func systemNext() {}
    func systemPrevious() {}
    func systemSkip(seconds: Double) {}
    func systemSeek(to seconds: Double) {}
}

/**
 * The system's Now Playing and remote commands (PLAY-11), shared by the music player and the
 * video and live players: one set of command targets, sent to the player in front. Music is
 * the default; a video or live player claims them while it's open (music is paused then,
 * VIDEO-10) and hands them back when it closes, so the lock screen and Control Center show and
 * control what's actually playing.
 */
@MainActor
final class SystemControls {
    static let shared = SystemControls()

    private weak var music: SystemControllable?
    private weak var video: SystemControllable?

    private var active: SystemControllable? { video ?? music }

    private init() {
        let center = MPRemoteCommandCenter.shared()
        center.togglePlayPauseCommand.addTarget { [unowned self] _ in send { $0.systemTogglePlay() } }
        center.playCommand.addTarget { [unowned self] _ in send { $0.systemPlay() } }
        center.pauseCommand.addTarget { [unowned self] _ in send { $0.systemPause() } }
        center.nextTrackCommand.addTarget { [unowned self] _ in send { $0.systemNext() } }
        center.previousTrackCommand.addTarget { [unowned self] _ in send { $0.systemPrevious() } }
        center.skipForwardCommand.addTarget { [unowned self] event in
            let seconds = (event as? MPSkipIntervalCommandEvent).map(\.interval).flatMap { $0 > 0 ? $0 : nil } ?? 10
            return send { $0.systemSkip(seconds: seconds) }
        }
        center.skipBackwardCommand.addTarget { [unowned self] event in
            let seconds = (event as? MPSkipIntervalCommandEvent).map(\.interval).flatMap { $0 > 0 ? $0 : nil } ?? 10
            return send { $0.systemSkip(seconds: -seconds) }
        }
        center.changePlaybackPositionCommand.addTarget { [unowned self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            return send { $0.systemSeek(to: event.positionTime) }
        }
    }

    /** The music player: in front whenever no video or live player is open. */
    func setMusic(_ player: SystemControllable) {
        music = player
        if video == nil { apply(player.systemCommands) }
    }

    /** A video or live player opened: the system's controls are its own until [release]. */
    func claim(_ player: SystemControllable) {
        video = player
        apply(player.systemCommands)
        player.publishNowPlaying()
    }

    /** The video or live player closed: back to music (paused, as the player left it). */
    func release(_ player: SystemControllable) {
        guard video === player else { return }
        video = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        if let music {
            apply(music.systemCommands)
            music.publishNowPlaying()
        }
    }

    /** Whether [player]'s Now Playing is the one shown, so it may publish. */
    func isActive(_ player: SystemControllable) -> Bool { active === player }

    /** [player]'s commands changed (a live station, an episode with a next one): when in front. */
    func commandsChanged(_ player: SystemControllable) {
        if isActive(player) { apply(player.systemCommands) }
    }

    /** Sets [info] and the playback state when [player] is in front. */
    func publish(_ info: [String: Any], playing: Bool, from player: SystemControllable) {
        guard isActive(player) else { return }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        MPNowPlayingInfoCenter.default().playbackState = playing ? .playing : .paused
    }

    /** Clears Now Playing when [player] is in front (it stopped). */
    func clear(from player: SystemControllable) {
        guard isActive(player) else { return }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    private func apply(_ commands: SystemCommands) {
        let center = MPRemoteCommandCenter.shared()
        center.togglePlayPauseCommand.isEnabled = commands.playPause
        center.playCommand.isEnabled = commands.playPause
        center.pauseCommand.isEnabled = commands.playPause
        center.nextTrackCommand.isEnabled = commands.previousNext
        center.previousTrackCommand.isEnabled = commands.previousNext
        center.skipForwardCommand.isEnabled = commands.skip
        center.skipBackwardCommand.isEnabled = commands.skip
        center.skipForwardCommand.preferredIntervals = [NSNumber(value: commands.skipSeconds)]
        center.skipBackwardCommand.preferredIntervals = [NSNumber(value: commands.skipSeconds)]
        center.changePlaybackPositionCommand.isEnabled = commands.seek
    }

    private func send(_ action: (SystemControllable) -> Void) -> MPRemoteCommandHandlerStatus {
        guard let active else { return .noActionableNowPlayingItem }
        action(active)
        return .success
    }
}

extension PlatformImage {
    /** The image as Now Playing artwork. */
    var nowPlayingArtwork: MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: size) { _ in self }
    }
}
