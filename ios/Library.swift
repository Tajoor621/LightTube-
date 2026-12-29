import Combine
import Foundation
import UIKit

struct Track: Identifiable, Codable, Equatable {
    let source: URL
    let file: String?
    var id: String { file ?? source.absoluteString }
    var title: String { source.lastPathComponent }
    var url: URL {
        guard let file else { return source }
        return Library.folder.appendingPathComponent(file)
    }

    static func link(_ text: String) -> Track? {
        let formats = ["mp3", "m4a", "aac", "wav", "flac", "mp4", "m4v", "mov", "m3u8"]
        guard let url = URL(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "https", url.host?.isEmpty == false,
              url.user == nil, url.password == nil,
              formats.contains(url.pathExtension.lowercased()) else { return nil }
        return Track(source: url, file: nil)
    }
}

final class Library: NSObject, ObservableObject, URLSessionDownloadDelegate, @unchecked Sendable {
    static let shared = Library()
    static let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
    static let identifier = "com.lighttube.app.transfers"
    var finishedEvents: (() -> Void)?
    @Published var notice = ""
    @Published var transfers: [Int: URLSessionDownloadTask] = [:]
    @Published var progress: [Int: Double] = [:]
    @Published var playlist = [Track]() { didSet { save(playlist, "playlist") } }
    @Published private(set) var files = [Track]() { didSet { save(files, "files") } }
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: Self.identifier)
        config.sessionSendsLaunchEvents = true
        return URLSession(configuration: config, delegate: self, delegateQueue: .main)
    }()

    private override init() {
        super.init()
        do {
            try FileManager.default.createDirectory(at: Self.folder, withIntermediateDirectories: true)
        } catch { notice = error.localizedDescription }
        files = load("files")
        playlist = load("playlist")
        reconnect()
    }

    func reconnect() {
        session.getAllTasks { tasks in
            DispatchQueue.main.async {
                for case let task as URLSessionDownloadTask in tasks where task.state == .running {
                    self.transfers[task.taskIdentifier] = task
                }
            }
        }
    }

    private func load(_ key: String) -> [Track] {
        guard let data = UserDefaults.standard.data(forKey: key),
              let list = try? JSONDecoder().decode([Track].self, from: data) else { return [] }
        return list.filter { $0.file == nil || FileManager.default.fileExists(atPath: $0.url.path) }
    }

    private func save(_ list: [Track], _ key: String) {
        UserDefaults.standard.set(try? JSONEncoder().encode(list), forKey: key)
    }

    func add(_ track: Track) {
        guard !playlist.contains(track) else { notice = "Already in playlist."; return }
        playlist.append(track)
        notice = "Added to playlist."
    }

    func delete(_ track: Track) {
        guard track.file != nil else { return }
        do {
            try FileManager.default.removeItem(at: track.url)
            playlist.removeAll { $0 == track }
            files.removeAll { $0 == track }
        } catch { notice = error.localizedDescription }
    }

    func download(_ track: Track) {
        guard track.source.pathExtension.lowercased() != "m3u8" else {
            notice = "HLS playlists can be streamed only."
            return
        }
        guard !files.contains(where: { $0.source == track.source }),
              !transfers.values.contains(where: { $0.originalRequest?.url == track.source }) else {
            notice = "Already in Downloads."
            return
        }
        let task = session.downloadTask(with: track.source)
        transfers[task.taskIdentifier] = task
        task.resume()
        notice = "Download started."
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didWriteData bytesWritten: Int64, totalBytesWritten: Int64,
                    totalBytesExpectedToWrite total: Int64) {
        if total > 0 { progress[downloadTask.taskIdentifier] = Double(totalBytesWritten) / Double(total) }
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didFinishDownloadingTo location: URL) {
        guard let response = downloadTask.response as? HTTPURLResponse,
              (200...299).contains(response.statusCode), response.url?.scheme == "https",
              response.mimeType?.hasPrefix("text/") != true,
              let source = downloadTask.originalRequest?.url else {
            notice = "This server did not return a media file."
            return
        }
        let track = Track(source: source, file: UUID().uuidString + "." + source.pathExtension)
        do {
            var destination = track.url
            try FileManager.default.moveItem(at: location, to: destination)
            var attributes = URLResourceValues()
            attributes.isExcludedFromBackup = true
            try? destination.setResourceValues(attributes)
            files.insert(track, at: 0)
            notice = "Saved " + track.title
        } catch { notice = error.localizedDescription }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        transfers[task.taskIdentifier] = nil
        progress[task.taskIdentifier] = nil
        if let error { notice = error.localizedDescription }
    }

    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        let completion = finishedEvents
        finishedEvents = nil
        completion?()
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String,
                     completionHandler: @escaping () -> Void) {
        guard identifier == Library.identifier else { completionHandler(); return }
        Library.shared.finishedEvents = completionHandler
        Library.shared.reconnect()
    }
}
