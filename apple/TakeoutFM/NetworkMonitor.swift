import Foundation
import Network

/**
 * Whether the device has a network, from the system's path updates (no polling): the audio
 * player and downloads wait on it after a network error and carry on when it's back (PLAY-14).
 */
@MainActor
final class NetworkMonitor {
    static let shared = NetworkMonitor()

    /// A usable path now (Wi-Fi, mobile data, Ethernet).
    private(set) var isOnline = true
    private let monitor = NWPathMonitor()
    private var observers: [UUID: @MainActor () -> Void] = [:]

    private init() {
        monitor.pathUpdateHandler = { [weak self] path in
            let online = path.status == .satisfied
            Task { @MainActor in self?.update(online) }
        }
        monitor.start(queue: DispatchQueue(label: "NetworkMonitor"))
    }

    /// Calls [action] each time a usable path appears or changes to another one (Wi-Fi to mobile
    /// data), as a stream cut by the change can try again then.
    @discardableResult
    func onReconnect(_ action: @escaping @MainActor () -> Void) -> UUID {
        let id = UUID()
        observers[id] = action
        return id
    }

    private func update(_ online: Bool) {
        #if DEBUG
        NSLog("Network: \(online ? "online" : "offline")")
        #endif
        isOnline = online
        guard online else { return }
        for action in observers.values { action() }
    }

    /// An error that says the network was away (offline, the connection lost, no route or no
    /// answer), as opposed to the server refusing or the file being wrong.
    nonisolated static func isNetworkError(_ error: Error?) -> Bool {
        guard let error = error as NSError? else { return false }
        let codes = [NSURLErrorNotConnectedToInternet, NSURLErrorNetworkConnectionLost, NSURLErrorTimedOut,
                     NSURLErrorCannotFindHost, NSURLErrorCannotConnectToHost, NSURLErrorDNSLookupFailed,
                     NSURLErrorInternationalRoamingOff, NSURLErrorDataNotAllowed]
        var next: NSError? = error
        while let e = next {
            if e.domain == NSURLErrorDomain, codes.contains(e.code) { return true }
            next = e.userInfo[NSUnderlyingErrorKey] as? NSError
        }
        return false
    }
}
