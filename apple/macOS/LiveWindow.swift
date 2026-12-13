import AppKit
import Shared
import SwiftUI

/**
 * The Live window: one channel at a time, picked from the Live page (picking another retunes
 * this window). Laid out as the video window, with live's differences: the program's progress
 * in the slider's place with LIVE at its end (Jump to Live after a pause or rewinding), and ±10 s
 * that never go past live (LIVE-8). Space pauses, ← and → rewind and go forward, L jumps to live,
 * F toggles full screen.
 */
struct LiveWindowView: View {
    @EnvironmentObject private var model: AppModel
    @StateObject private var live: LivePlayerModel
    @State private var showControls = true
    @StateObject private var floating = FloatingWindow()
    @Environment(\.dismiss) private var dismiss
    @State private var hideTask: Task<Void, Never>?

    init(calls: SwiftCalls) {
        _live = StateObject(wrappedValue: LivePlayerModel(calls: calls))
    }

    var body: some View {
        ZStack {
            Color.black
            VLCSurface(view: live.videoView)
                .opacity(live.playingProgram ? 1 : 0)
            if let error = live.error {
                ContentUnavailableView(error, systemImage: "exclamationmark.triangle")
                    .foregroundStyle(.white)
            } else if live.showSlate {
                LiveSlate(live: live)
            } else if live.tuned == nil || (live.playingProgram && live.isBuffering) {
                ProgressView().controlSize(.large)
            }
            if showControls || !live.isPlaying {
                Group {
                    if floating.isFloating {
                        VStack {
                            Spacer()
                            // behind live, L jumps back
                            FloatingControls(isPlaying: live.isPlaying, togglePlay: { live.togglePause(); poke() },
                                             jump: live.playingProgram ? { live.jump(seconds: $0); poke() } : nil,
                                             restore: floating.toggle)
                        }
                    } else {
                        controls
                    }
                }
                .transition(.opacity)
            }
        }
        .background(FloatingWindowReader(floating: floating))
        .navigationTitle(live.channel.isEmpty ? "Live" : live.channel)
        .onContinuousHover { _ in poke() }
        .onTapGesture(count: 2) { toggleFullScreen() }
        .onTapGesture { live.togglePause(); poke() }
        .focusable()
        .focusEffectDisabled()
        .onKeyPress(.space) { live.togglePause(); poke(); return .handled }
        .onKeyPress(.leftArrow) { live.jump(seconds: -10); poke(); return .handled }
        .onKeyPress(.rightArrow) { live.jump(seconds: 10); poke(); return .handled }
        .onKeyPress("l") { if live.behind { live.tune() }; return .handled }
        .onKeyPress("f") { toggleFullScreen(); return .handled }
        .onKeyPress("p") { floating.toggle(); poke(); return .handled }
        .onAppear {
            // Brought back from the last run with no channel asked for: close, never play.
            guard let request = model.liveRequest else {
                DispatchQueue.main.async { dismiss() }
                return
            }
            model.player.pause()
            live.play(request.channel)
            poke()
        }
        .onChange(of: model.liveRequest) {
            if let request = model.liveRequest {
                model.player.pause()
                live.play(request.channel)
                poke()
            }
        }
        .onDisappear {
            live.close()
            model.liveRequest = nil
        }
        // the clock ticks only while the controls or the slate show it
        .onChange(of: showControls || !live.isPlaying || live.showSlate, initial: true) { _, shown in
            live.showsClock = shown
        }
        // before sleep, the program's place (LIVE-11)
        .onReceive(NSWorkspace.shared.notificationCenter.publisher(for: NSWorkspace.willSleepNotification)) { _ in
            live.saveWatch()
        }
        // after sleep, what's on now (what played on meanwhile is gone by)
        .onReceive(NSWorkspace.shared.notificationCenter.publisher(for: NSWorkspace.didWakeNotification)) { _ in
            live.resumeLive()
        }
    }

    /** As the video window's bar: the titles, the program's progress (LIVE at its end), the buttons. */
    private var controls: some View {
        VStack(spacing: 0) {
            Spacer()
            VStack(alignment: .leading, spacing: 8) {
                LiveBanner(live: live)
                LiveProgress(live: live, jumped: poke)
                HStack(spacing: 18) {
                    if live.playingProgram {
                        Button { live.jump(seconds: -10); poke() } label: { Image(systemName: "gobackward.10") }
                            .help("Back 10 Seconds (←)")
                        Button { live.togglePause(); poke() } label: {
                            Image(systemName: live.isPlaying ? "pause.fill" : "play.fill").font(.title)
                        }
                        .help(live.isPlaying ? "Pause" : "Play")
                        // ahead only as far as live
                        Button { live.jump(seconds: 10); poke() } label: { Image(systemName: "goforward.10") }
                            .help("Ahead 10 Seconds (→)")
                            .disabled(!live.behind)
                    }
                    Spacer()
                    LiveTrackMenus(live: live)
                        .menuStyle(.button)
                        .buttonStyle(.plain)  // so the icons take the bar's white (a menu label is drawn by AppKit)
                    Button { floating.toggle() } label: { Image(systemName: "pip.enter") }
                        .help("Float on Top (P)")
                    Button { toggleFullScreen() } label: { Image(systemName: "arrow.up.left.and.arrow.down.right") }
                        .help("Full Screen")
                }
                .font(.title3)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 16)
            .background(LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .top, endPoint: .bottom))
        }
        .buttonStyle(.borderless)
        .foregroundStyle(.white)
        // The bar is always over dark video: AppKit-drawn parts (menus) follow this.
        .environment(\.colorScheme, .dark)
    }

    /// Shows the controls, then hides them after 3 seconds without movement.
    private func poke() {
        withAnimation { showControls = true }
        hideTask?.cancel()
        hideTask = Task {
            try? await Task.sleep(for: .seconds(3))
            guard !Task.isCancelled else { return }
            withAnimation { showControls = false }
        }
    }

    private func toggleFullScreen() {
        NSApp.keyWindow?.toggleFullScreen(nil)
    }
}
