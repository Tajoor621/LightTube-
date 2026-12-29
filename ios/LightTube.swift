import SwiftUI
import AVFoundation

@main
struct LightTubeApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate
    @StateObject private var library = Library.shared
    @StateObject private var playback = Playback()

    var body: some Scene {
        WindowGroup {
            NavigationStack {
                MediaScreen(library: library, playback: playback)
            }
            .tint(.teal)
        }
    }
}

struct MediaScreen: View {
    @ObservedObject var library: Library
    @ObservedObject var playback: Playback
    @Environment(\.scenePhase) var phase
    @State private var address = ""
    @State private var removal: Track?
    @FocusState private var editing: Bool

    private func useLink(_ action: (Track) -> Void) {
        editing = false
        guard let track = Track.link(address) else {
            library.notice = "Enter a direct HTTPS audio or video link."
            return
        }
        library.notice = ""
        action(track)
    }

    var body: some View {
        List {
            if let current = playback.current {
                Section("Now playing") {
                    Text(current.title).font(.headline)
                    if ["mp4", "mov", "m4v", "m3u8"].contains(current.source.pathExtension.lowercased()) {
                        Video(player: phase == .background ? nil : playback.player)
                            .aspectRatio(16 / 9, contentMode: .fit).background(.black)
                    }
                    if playback.duration > 0 {
                        Slider(value: Binding(get: { min(playback.elapsed, playback.duration) },
                                              set: { playback.seek($0) }), in: 0...playback.duration)
                            .accessibilityLabel("Playback position")
                    }
                    if !playback.failure.isEmpty {
                        Text(playback.failure)
                        Button("Retry playback") { playback.move(0) }
                    }
                }
            }
            Section("Open link") {
                TextField("HTTPS media URL", text: $address)
                    .accessibilityLabel("HTTPS media URL")
                    .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .focused($editing).submitLabel(.go)
                    .onSubmit { useLink { playback.start([$0]) } }
                Button("Stream in LightTube") { useLink { playback.start([$0]) } }
                Button("Download original file") { useLink(library.download) }
                Button("Add to playlist") { useLink(library.add) }
                if !library.notice.isEmpty { Text(library.notice).foregroundStyle(.secondary) }
            }
            playlist
            downloads
        }
        .navigationTitle("LightTube")
        .toolbar { EditButton() }
        .safeAreaInset(edge: .bottom) {
            if playback.current != nil { controls }
        }
        .alert("Delete downloaded file?", isPresented: Binding(
            get: { removal != nil }, set: { if !$0 { removal = nil } }
        ), presenting: removal) { track in
            Button("Delete", role: .destructive) { library.delete(track) }
            Button("Cancel", role: .cancel) {}
        } message: { track in Text(track.title + " will also be removed from the saved playlist.") }
    }

    private var playlist: some View {
        Section("Playlist") {
            if library.playlist.isEmpty { Text("Add a link or a finished download to get started.") }
            else {
                Button("Play all") { playback.start(library.playlist) }
                ForEach(library.playlist) { track in
                    Button {
                        if let i = library.playlist.firstIndex(of: track) {
                            playback.start(library.playlist, at: i)
                        }
                    } label: {
                        VStack(alignment: .leading) {
                            Text(track.title)
                            Text(track.file == nil ? "Online" : "Downloaded").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                .onMove { library.playlist.move(fromOffsets: $0, toOffset: $1) }
                .onDelete { library.playlist.remove(atOffsets: $0) }
                Text("Use Edit to reorder or remove tracks. Changes apply on the next playlist start.")
                    .font(.footnote)
            }
        }
    }

    private var downloads: some View {
        Section("Downloads") {
            if library.files.isEmpty && library.transfers.isEmpty { Text("No downloads yet.") }
            ForEach(library.transfers.keys.sorted(), id: \.self) { id in
                if let task = library.transfers[id] {
                    VStack(alignment: .leading) {
                        Text(task.originalRequest?.url?.lastPathComponent ?? "Media")
                        ProgressView(value: library.progress[id])
                        Button("Cancel download") { task.cancel() }
                    }
                }
            }
            ForEach(library.files) { track in
                Menu {
                    Button("Play") { playback.start([track]) }
                    Button("Add to playlist") { library.add(track) }
                    ShareLink(item: track.url)
                    Button("Delete", role: .destructive) { removal = track }
                } label: {
                    Label(track.title, systemImage: "arrow.down.circle.fill")
                }
            }
        }
    }

    private var controls: some View {
        HStack(spacing: 24) {
            Button { playback.move(-1) } label: {
                Image(systemName: "backward.end.fill").frame(width: 48, height: 48)
            }.disabled(!playback.hasPrevious).accessibilityLabel("Previous track")
            Button { playback.toggle() } label: {
                Image(systemName: playback.playing ? "pause.circle.fill" : "play.circle.fill")
                    .font(.largeTitle).frame(width: 56, height: 56)
            }.accessibilityLabel(playback.playing ? "Pause" : "Play")
            Button { playback.move(1) } label: {
                Image(systemName: "forward.end.fill").frame(width: 48, height: 48)
            }.disabled(!playback.hasNext).accessibilityLabel("Next track")
        }
        .frame(maxWidth: .infinity).background(.regularMaterial)
    }
}
