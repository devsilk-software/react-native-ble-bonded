/// Stops listening to a subscription and keeps it: notifications stay on, and its values wait until the app subscribes
/// again.
public struct Detach: Sendable {
  private let registry: SubscriptionRegistry

  public init(registry: SubscriptionRegistry) {
    self.registry = registry
  }

  public func callAsFunction(_ subscription: Int) async {
    await registry.detach(subscription)
  }
}
