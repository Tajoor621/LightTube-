import AVFoundation
import MediaPlayer
import SwiftUI

final class Playback: ObservableObject {
    let player = AVPlayer()
    @Published private(set) var current: Track?
    @Published private(set) var playing = false
    @Published private(set) var elapsed = 0.0
    @Published private(set) var duration = 0.0
    @Published var failure = ""
    private var tracks = [Track]()
    private var index = 0
    private var tick: Any?
    private var observation: NSKeyValueObservation?
    private var end: NSObjectProtocol?
    private var interrupted = false
    private var listeners = [NSObjectProtocol]()
    var hasNext: Bool { index + 1 < tracks.count }
    var hasPrevious: Bool { index > 0 }

    init() {
        player.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
        let center = NotificationCenter.default
        listeners.append(center.addObserver(forName: AVAudioSession.interruptionNotification,
                                            object: nil, queue: .main) { [weak self] note in
            guard let self, let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
            if raw == AVAudioSession.InterruptionType.began.rawValue {
                self.interrupted = self.playing
                self.pause()
            } else if self.interrupted {
                self.interrupted = false
                let flags = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
                if AVAudioSession.InterruptionOptions(rawValue: flags).contains(.shouldResume) { self.resume() }
            }
        })
        tick = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600),
                                              queue: .main) { [weak self] time in
            guard let self, time.seconds.isFinite else { return }
            self.elapsed = time.seconds
            if let total = self.player.currentItem?.duration.seconds, total.isFinite { self.duration = total }
            self.playing = self.player.rate > 0
            self.publish()
        }
        let commands = MPRemoteCommandCenter.shared()
        connect(commands.playCommand) { $0.resume() }
        connect(commands.pauseCommand) { $0.pause() }
        connect(commands.togglePlayPauseCommand) { $0.toggle() }
        connect(commands.nextTrackCommand) { $0.move(1) }
        connect(commands.previousTrackCommand) { $0.move(-1) }
    }

    private func connect(_ command: MPRemoteCommand, action: @escaping (Playback) -> Void) {
        command.addTarget { [weak self] _ in
            guard let self else { return .commandFailed }
            DispatchQueue.main.async { action(self) }
            return .success
        }
    }

    func start(_ list: [Track], at position: Int = 0) {
        guard list.indices.contains(position) else { return }
        tracks = list
        index = position
        current = list[position]
        elapsed = 0
        duration = 0
        failure = ""
        if let end { NotificationCenter.default.removeObserver(end) }
        let item = AVPlayerItem(url: list[position].url)
        observation = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            DispatchQueue.main.async {
                guard let self, item === self.player.currentItem, item.status == .failed else { return }
                self.pause()
                self.failure = item.error?.localizedDescription ?? "Cannot play this file."
            }
        }
        end = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime,
                                                    object: item, queue: .main) { [weak self] _ in
            guard let self else { return }
            if self.hasNext { self.move(1) }
            else { self.pause(); self.seek(0) }
        }
        player.replaceCurrentItem(with: item)
        resume()
    }

    func move(_ delta: Int) { start(tracks, at: index + delta) }
    func toggle() { if playing { pause() } else { resume() } }
    func seek(_ value: Double) { player.seek(to: CMTime(seconds: value, preferredTimescale: 600)) }

    private func resume() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default)
            try session.setActive(true)
            player.play()
            playing = true
            publish()
        } catch { failure = error.localizedDescription }
    }

    private func pause() {
        player.pause()
        playing = false
        publish()
    }

    private func publish() {
        guard let current else { return }
        let commands = MPRemoteCommandCenter.shared()
        commands.nextTrackCommand.isEnabled = hasNext
        commands.previousTrackCommand.isEnabled = hasPrevious
        var info: [String: Any] = [MPMediaItemPropertyTitle: current.title,
                                   MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
                                   MPNowPlayingInfoPropertyPlaybackRate: player.rate]
        if duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = duration }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    deinit {
        if let tick { player.removeTimeObserver(tick) }
        if let end { NotificationCenter.default.removeObserver(end) }
        listeners.forEach { NotificationCenter.default.removeObserver($0) }
    }
}

final class VideoSurface: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
}

struct Video: UIViewRepresentable {
    let player: AVPlayer?
    func makeUIView(context: Context) -> VideoSurface { VideoSurface() }
    func updateUIView(_ view: VideoSurface, context: Context) {
        (view.layer as? AVPlayerLayer)?.player = player
    }
}
