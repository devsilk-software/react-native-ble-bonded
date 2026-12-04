/// Where the subscriptions the app hasn't removed survive the app being killed. Implemented with the app's
/// preferences, and by a fake in tests.
public protocol SubscriptionStore: Sendable {
  func load() async -> [SavedSubscription]
  func save(_ subscriptions: [SavedSubscription]) async
}
