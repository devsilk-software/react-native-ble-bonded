/// A subscription the app made and hasn't removed, kept across launches so it continues when the app starts again.
public struct SavedSubscription: Sendable, Equatable, Codable {
  public let device: String
  public let service: String
  public let characteristic: String
  public let isIndication: Bool

  public init(device: DeviceId, address: CharacteristicAddress, isIndication: Bool) {
    self.device = device.rawValue
    self.service = address.service.rawValue
    self.characteristic = address.characteristic.rawValue
    self.isIndication = isIndication
  }

  /// The device and characteristic, or `nil` when what was saved can't be read back.
  public var target: (device: DeviceId, address: CharacteristicAddress)? {
    guard let service = ServiceUuid(service), let characteristic = CharacteristicUuid(characteristic) else { return nil }
    return (DeviceId(device), CharacteristicAddress(service: service, characteristic: characteristic))
  }
}

/// The values a subscription receives while nothing in the app listens, kept in order until it listens again, up to
/// `limit` bytes; past it the oldest go, and how many is counted.
public struct ValueBuffer: Sendable, Equatable {
  public static let defaultLimit = 1_048_576

  public let limit: Int
  public private(set) var values: [[UInt8]] = []
  public private(set) var dropped = 0
  private var bytes = 0

  public init(limit: Int = ValueBuffer.defaultLimit) {
    self.limit = limit
  }

  public mutating func append(_ value: [UInt8]) {
    values.append(value)
    bytes += value.count
    while bytes > limit, !values.isEmpty {
      bytes -= values.removeFirst().count
      dropped += 1
    }
  }
}
