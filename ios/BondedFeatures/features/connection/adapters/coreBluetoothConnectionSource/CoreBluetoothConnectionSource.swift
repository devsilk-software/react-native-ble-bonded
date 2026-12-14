import CoreBluetooth
import Foundation

/// Answers `ConnectionSource` with Core Bluetooth, through the shared Bluetooth client. Core Bluetooth waits for
/// a device without a timeout, so every attempt waits; nothing on iOS is worth retrying.
public struct CoreBluetoothConnectionSource: ConnectionSource {
  private let central: BluetoothCentral

  public init(central: BluetoothCentral) {
    self.central = central
  }

  public func readiness() async -> ConnectionReadiness {
    guard central.authorization == .allowedAlways else { return .unauthorized }
    return switch await central.managerState() {
    case .poweredOn: .ready
    case .unsupported: .unsupported
    case .unauthorized: .unauthorized
    default: .bluetoothOff
    }
  }

  public func attempt(_ id: DeviceId, mode: ConnectMode) async throws -> [GattService] {
    guard let identifier = UUID(uuidString: id.rawValue) else { throw Self.notFound(id) }
    do {
      try await central.connect(identifier)
    } catch let error as CentralError {
      throw Self.bleError(error, id: id)
    }
    do {
      return try await central.discover(identifier).map(Self.service)
    } catch {
      // Connected but not ready: drop the link, so the device isn't held by a connection nobody reports.
      await central.disconnect(identifier)
      if let error = error as? CentralError { throw Self.bleError(error, id: id) }
      throw error
    }
  }

  public func disconnect(_ id: DeviceId) async {
    guard let identifier = UUID(uuidString: id.rawValue) else { return }
    await central.disconnect(identifier)
  }

  public func keepRestored(_ id: DeviceId) async {
    guard let identifier = UUID(uuidString: id.rawValue) else { return }
    await central.keepRestored(identifier)
  }

  public func cancelRestored(keeping kept: Set<DeviceId>) async {
    await central.cancelRestored(keeping: Set(kept.compactMap { UUID(uuidString: $0.rawValue) }))
  }

  public func isConnected(_ id: DeviceId) async -> Bool {
    guard let identifier = UUID(uuidString: id.rawValue) else { return false }
    return await central.isConnected(identifier)
  }

  public func disconnections() async -> AsyncStream<PlatformDisconnect> {
    let platform = await central.disconnections()
    let (stream, continuation) = AsyncStream<PlatformDisconnect>.makeStream()
    let task = Task {
      for await disconnection in platform {
        let id = DeviceId(disconnection.identifier.uuidString)
        continuation.yield(PlatformDisconnect(id: id, disconnect: Self.disconnect(disconnection, id: id)))
      }
      continuation.finish()
    }
    continuation.onTermination = { _ in task.cancel() }
    return stream
  }

  public func isTransient(_ error: BleError) -> Bool { false }

  public func withDescriptors(_ services: [GattService], of id: DeviceId) async throws -> [GattService] {
    guard let identifier = UUID(uuidString: id.rawValue) else { throw Self.bleError(.notConnected, id: id) }
    var found: [GattService] = []
    for service in services {
      var characteristics: [GattCharacteristic] = []
      for characteristic in service.characteristics {
        let uuids: [String]?
        do {
          uuids = try await central.descriptorUuids(identifier, service: service.uuid.rawValue, characteristic: characteristic.uuid.rawValue)
        } catch let error as CentralError {
          throw Self.descriptorsError(error, id: id)
        } catch is CancellationError {
          throw BleError(code: .cancelled, message: "Listing the descriptors was cancelled", deviceId: id, operation: "getServices")
        }
        characteristics.append(GattCharacteristic(
          uuid: characteristic.uuid,
          properties: characteristic.properties,
          descriptors: (uuids ?? []).compactMap(DescriptorUuid.init)
        ))
      }
      found.append(GattService(uuid: service.uuid, characteristics: characteristics))
    }
    return found
  }

  private static func descriptorsError(_ error: CentralError, id: DeviceId) -> BleError {
    switch error {
    case let .platform(info):
      BleError(code: .gattError, message: "Discovering descriptors failed: \(info.message)", platformCode: info.code, deviceId: id, operation: "getServices")
    case .noAnswer:
      BleError(code: .timeout, message: "The device didn't list its descriptors within Bluetooth's 30 seconds", deviceId: id, operation: "getServices")
    default:
      BleError(code: .notConnected, message: "The device isn't connected", deviceId: id, operation: "getServices")
    }
  }

  public func systemConnected(services: [ServiceUuid]) async throws -> [SystemConnectedDevice] {
    guard let found = await central.connectedPeripherals(services: services.map { CBUUID(string: $0.rawValue) }) else {
      throw BleError(code: .bluetoothOff, message: "Bluetooth is off", operation: "getSystemConnectedDevices")
    }
    return found.map { SystemConnectedDevice(id: DeviceId($0.identifier.uuidString), name: $0.name) }
  }

  public func name(of id: DeviceId) async -> String? {
    guard let identifier = UUID(uuidString: id.rawValue) else { return nil }
    return await central.peripheralName(identifier)
  }

  // MARK: - Core Bluetooth in Bonded's words

  /// Why a peripheral disconnected, from Core Bluetooth's error.
  static func disconnect(_ disconnection: CentralDisconnect, id: DeviceId) -> Disconnect {
    if disconnection.isBluetoothOff {
      return Disconnect(reason: .bluetoothOff, error: BleError(code: .bluetoothOff, message: "Bluetooth was switched off", deviceId: id))
    }
    let error = disconnection.error
    if let error, Self.isBondRemoved(error) {
      return Disconnect(reason: .failed, error: bondRemoved(error, id: id))
    }
    let reason: DisconnectReason =
      switch error.flatMap({ $0.domain == CBErrorDomain ? CBError.Code(rawValue: $0.code) : nil }) {
      case .connectionTimeout?: .outOfRange
      case .peripheralDisconnected?: .deviceDisconnected
      default: .failed
      }
    return Disconnect(
      reason: reason,
      error: BleError(code: .disconnected, message: error?.message ?? "Disconnected", platformCode: error?.code, deviceId: id)
    )
  }

  static func bleError(_ error: CentralError, id: DeviceId) -> BleError {
    switch error {
    case .notReady: BleError(code: .bluetoothOff, message: "Bluetooth is off", deviceId: id, operation: "connect")
    case .unknownPeripheral: notFound(id)
    case .notConnected, .notFound: BleError(code: .notConnected, message: "The device isn't connected", deviceId: id, operation: "connect")
    case .noAnswer: BleError(code: .timeout, message: "The device didn't answer within Bluetooth's 30 seconds", deviceId: id, operation: "connect")
    case let .platform(info) where isBondRemoved(info): bondRemoved(info, id: id)
    case let .platform(info):
      BleError(code: .connectionFailed, message: info.message, platformCode: info.code, deviceId: id, operation: "connect")
    }
  }

  /// Core Bluetooth says the device no longer has its bond with this phone, so connecting again can't work.
  private static func isBondRemoved(_ error: PlatformErrorInfo) -> Bool {
    error.domain == CBErrorDomain && error.code == CBError.peerRemovedPairingInformation.rawValue
  }

  private static func bondRemoved(_ error: PlatformErrorInfo, id: DeviceId) -> BleError {
    BleError(
      code: .pairingRequired,
      message: "The device no longer has its bond with this phone. Remove the device in Settings › Bluetooth, then pair again.",
      platformCode: error.code,
      deviceId: id,
      operation: "connect"
    )
  }

  private static func notFound(_ id: DeviceId) -> BleError {
    BleError(code: .deviceNotFound, message: "No device with this ID is known; scan for it first", deviceId: id, operation: "connect")
  }

  static func service(_ discovered: DiscoveredService) -> GattService {
    GattService(
      uuid: ServiceUuid(discovered.uuid) ?? ServiceUuid("0000")!,
      characteristics: discovered.characteristics.compactMap { characteristic in
        CharacteristicUuid(characteristic.uuid).map {
          GattCharacteristic(uuid: $0, properties: properties(CBCharacteristicProperties(rawValue: characteristic.properties)))
        }
      }
    )
  }

  static func properties(_ properties: CBCharacteristicProperties) -> [CharacteristicProperty] {
    let pairs: [(CBCharacteristicProperties, CharacteristicProperty)] = [
      (.broadcast, .broadcast),
      (.read, .read),
      (.writeWithoutResponse, .writeWithoutResponse),
      (.write, .write),
      (.notify, .notify),
      (.indicate, .indicate),
      (.authenticatedSignedWrites, .authenticatedSignedWrites),
      (.extendedProperties, .extendedProperties),
    ]
    return pairs.filter { properties.contains($0.0) }.map(\.1)
  }
}
