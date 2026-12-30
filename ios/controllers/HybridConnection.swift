import BondedFeatures
import NitroModules
import UIKit

/// The `Connection` HybridObject: calls the `connection` feature's use cases and maps between them and the
/// generated Nitro types. Nothing else lives here (decision A5).
final class HybridConnection: HybridConnectionSpec {
  private static let listeners = ListenerRegistry()

  static func connect(id: String, options: NativeConnectOptions) throws -> any Promise<Void> {
    let options = ConnectOptions(
      timeout: options.timeoutMs > 0 ? .milliseconds(Int64(options.timeoutMs)) : nil,
      remember: options.remember,
      identity: options.identity.map {
        DeviceIdentity(name: $0.name, services: $0.services, companyId: $0.companyId.map { Int($0) })
      },
      autoReconnect: options.autoReconnect,
      reconnectTimeout: options.reconnectTimeoutMs > 0 ? .milliseconds(Int64(options.reconnectTimeoutMs)) : nil
    )
    return Promise_void.async {
      do {
        try await CompositionRoot.shared.connect(DeviceId(id), options: options)
      } catch let error as BleError {
        throw RuntimeError(error.jsMessage)
      }
    }
  }

  static func disconnect(id: String) throws -> any Promise<Void> {
    Promise_void.async {
      await CompositionRoot.shared.disconnect(DeviceId(id))
    }
  }

  static func getConnections() throws -> any Promise<[NativeConnectionChange]> {
    Promise___NitroBleBonded__SwiftContainer_swift__Array___NitroBleBonded__NativeConnectionChange_.async {
      await CompositionRoot.shared.observeConnections.current().map(NativeConnectionChange.init)
    }
  }

  static func forget(id: String) throws -> any Promise<Void> {
    Promise_void.async {
      await CompositionRoot.shared.forgetDevice(DeviceId(id))
    }
  }

  static func getServices(id: String, descriptors: Bool) throws -> any Promise<[NativeService]> {
    Promise___NitroBleBonded__SwiftContainer_swift__Array___NitroBleBonded__NativeService_.async {
      do {
        return try await CompositionRoot.shared.getServices(DeviceId(id), descriptors: descriptors).map(NativeService.init)
      } catch let error as BleError {
        throw RuntimeError(error.jsMessage)
      }
    }
  }

  static func addListener(onChange: any Callback<(NativeConnectionChange), Void>) throws -> any Promise<Double> {
    Promise_double.async {
      let changes = await CompositionRoot.shared.observeConnections()
      return listeners.add(changes) { change in
        onChange.callAndForget(NativeConnectionChange(change))
      }
    }
  }

  static func removeListener(id: Double) throws {
    listeners.remove(id)
  }

  static func requestConnectionPriority(id: String, priority: ConnectionPriority) throws -> any Promise<Void> {
    throw RuntimeError(BleError(
      code: .unsupported,
      message: "device.android.requestConnectionPriority() works on Android only. iOS sets the connection interval itself.",
      deviceId: DeviceId(id),
      operation: "requestConnectionPriority"
    ).jsMessage)
  }

  static func getSystemConnectedDevices(services: [String]) throws -> any Promise<[NativeSystemConnectedDevice]> {
    let uuids = try services.map { text in
      guard let uuid = ServiceUuid(text) else {
        throw RuntimeError(BleError(code: .unknown, message: "Not a service UUID: \(text)", operation: "getSystemConnectedDevices").jsMessage)
      }
      return uuid
    }
    return Promise___NitroBleBonded__SwiftContainer_swift__Array___NitroBleBonded__NativeSystemConnectedDevice_.async {
      do {
        return try await CompositionRoot.shared.getSystemConnectedDevices(services: uuids)
          .map { NativeSystemConnectedDevice(id: $0.id.rawValue, name: $0.name) }
      } catch let error as BleError {
        throw RuntimeError(error.jsMessage)
      }
    }
  }

  /// Android's workarounds don't apply to Core Bluetooth.
  static func configureAndroid(options: NativeAndroidConnectionOptions) throws {}

  static func start() throws {
    CompositionRoot.shared.start {
      await MainActor.run { UIApplication.shared.applicationState == .background }
    }
  }

  static func setHasBackgroundTask(hasTask: Bool) throws {}

  static func isLaunchedInBackground() throws -> any Promise<Bool> {
    Promise_bool.async {
      await MainActor.run { UIApplication.shared.applicationState == .background }
    }
  }
}

extension NativeConnectionChange {
  init(_ change: ConnectionChange) {
    let state: NitroBleBonded.ConnectionState =
      switch change.state {
      case .disconnected: .disconnected
      case .connecting: .connecting
      case .connected: .connected
      case .disconnecting: .disconnecting
      case .reconnecting: .reconnecting
      }
    let reason: NitroBleBonded.DisconnectReason? = change.lastDisconnect.map {
      switch $0.reason {
      case .requested: .requested
      case .outOfRange: .outofrange
      case .deviceDisconnected: .devicedisconnected
      case .bluetoothOff: .bluetoothoff
      case .failed: .failed
      }
    }
    let error = change.lastDisconnect?.error
    self.init(
      id: change.id.rawValue,
      name: change.name,
      state: state,
      reason: reason,
      errorCode: error?.code.rawValue,
      errorMessage: error?.message,
      platformCode: error?.platformCode.map(Double.init),
      isRemembered: change.remembered != nil,
      identity: change.remembered.map {
        NativeDeviceIdentity(name: $0.identity.name, services: $0.identity.services, companyId: $0.identity.companyId.map(Double.init))
      },
      lastConnectedAt: change.remembered.map { Double($0.lastConnectedAt) }
    )
  }
}

extension NativeService {
  init(_ service: GattService) {
    self.init(
      uuid: service.uuid.rawValue,
      characteristics: service.characteristics.map { characteristic in
        NativeCharacteristic(
          uuid: characteristic.uuid.rawValue,
          properties: characteristic.properties.map(NitroBleBonded.CharacteristicProperty.init),
          descriptors: characteristic.descriptors?.map(\.rawValue)
        )
      }
    )
  }
}

extension NitroBleBonded.CharacteristicProperty {
  init(_ property: BondedFeatures.CharacteristicProperty) {
    switch property {
    case .broadcast: self = .broadcast
    case .read: self = .read
    case .writeWithoutResponse: self = .writewithoutresponse
    case .write: self = .write
    case .notify: self = .notify
    case .indicate: self = .indicate
    case .authenticatedSignedWrites: self = .authenticatedsignedwrites
    case .extendedProperties: self = .extendedproperties
    }
  }
}
