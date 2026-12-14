/// A device connected to the phone by any app or by the system, Bonded included.
public struct SystemConnectedDevice: Sendable, Equatable {
  public let id: DeviceId
  public let name: String?

  public init(id: DeviceId, name: String?) {
    self.id = id
    self.name = name
  }
}
