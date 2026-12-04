import Foundation

/// Answers `SubscriptionStore` with the app's `UserDefaults`, as JSON under one key.
public struct UserDefaultsSubscriptionStore: SubscriptionStore {
  private static let key = "com.devsilk.bonded.subscriptions"

  public init() {}

  public func load() async -> [SavedSubscription] {
    guard let data = UserDefaults.standard.data(forKey: Self.key) else { return [] }
    return (try? JSONDecoder().decode([SavedSubscription].self, from: data)) ?? []
  }

  public func save(_ subscriptions: [SavedSubscription]) async {
    guard let data = try? JSONEncoder().encode(subscriptions) else { return }
    UserDefaults.standard.set(data, forKey: Self.key)
  }
}
