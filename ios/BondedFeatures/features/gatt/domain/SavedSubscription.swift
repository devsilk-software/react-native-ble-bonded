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
  /// What keeping one value costs beyond its bytes, counted toward the limit so many tiny values can't take far
  /// more memory than it says.
  public static let costPerValue = 32

  public let limit: Int
  public private(set) var dropped = 0
  /// The values from `head` on; the ones before it were dropped and are cleared now and then, so dropping stays
  /// cheap however many values are kept.
  private var storage: [[UInt8]] = []
  private var head = 0
  private var bytes = 0

  public init(limit: Int = ValueBuffer.defaultLimit) {
    self.limit = limit
  }

  public var values: ArraySlice<[UInt8]> {
    storage[head...]
  }

  public mutating func append(_ value: [UInt8]) {
    storage.append(value)
    bytes += value.count + Self.costPerValue
    while bytes > limit, head < storage.count {
      bytes -= storage[head].count + Self.costPerValue
      storage[head] = []
      head += 1
      dropped += 1
    }
    if head > storage.count / 2 {
      storage.removeFirst(head)
      head = 0
    }
  }
}
