/// A connection the app made and hasn't ended, kept across launches so it continues when the app starts again.
public struct ActiveConnection: Sendable, Equatable, Codable {
  public let id: DeviceId
  /// Milliseconds after a drop until reconnecting stops; `nil` to keep trying.
  public let reconnectTimeoutMs: Int64?

  public init(id: DeviceId, reconnectTimeoutMs: Int64?) {
    self.id = id
    self.reconnectTimeoutMs = reconnectTimeoutMs
  }
}
