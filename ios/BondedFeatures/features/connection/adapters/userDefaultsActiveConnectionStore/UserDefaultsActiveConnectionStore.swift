import Foundation

/// Answers `ActiveConnectionStore` with the app's `UserDefaults`, as JSON under one key.
public struct UserDefaultsActiveConnectionStore: ActiveConnectionStore {
  private static let key = "com.devsilk.bonded.activeConnections"

  public init() {}

  public func load() async -> [ActiveConnection] {
    guard let data = UserDefaults.standard.data(forKey: Self.key) else { return [] }
    return (try? JSONDecoder().decode([ActiveConnection].self, from: data)) ?? []
  }

  public func save(_ connections: [ActiveConnection]) async {
    guard let data = try? JSONEncoder().encode(connections) else { return }
    UserDefaults.standard.set(data, forKey: Self.key)
  }
}
