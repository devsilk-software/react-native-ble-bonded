/// Where the connections the app hasn't ended survive the app being killed. Implemented with the app's preferences,
/// and by a fake in tests.
public protocol ActiveConnectionStore: Sendable {
  func load() async -> [ActiveConnection]
  func save(_ connections: [ActiveConnection]) async
}
