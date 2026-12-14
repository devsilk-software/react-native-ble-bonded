@testable import BondedFeatures

/// A `ConnectionSource` the test scripts: each attempt takes the next outcome, and an attempt without one waits
/// for the device until the test adds an outcome or the attempt is cancelled.
actor FakeConnectionSource: ConnectionSource {
  enum Outcome {
    case succeed([GattService])
    case fail(BleError)
    /// Succeeds after a pause, ignoring cancellation, as a platform step that can't be interrupted.
    case succeedLate([GattService], Duration)
  }

  var currentReadiness: ConnectionReadiness
  private var outcomes: [Outcome]
  private(set) var modes: [ConnectMode] = []
  private(set) var cancelledAttempts = 0
  private(set) var disconnectCount = 0
  private var observers: [AsyncStream<PlatformDisconnect>.Continuation] = []
  /// Platform codes that count as transient, like Android's 133.
  private let transientCodes: Set<Int>

  init(readiness: ConnectionReadiness = .ready, outcomes: [Outcome] = [], transientCodes: Set<Int> = [133]) {
    currentReadiness = readiness
    self.outcomes = outcomes
    self.transientCodes = transientCodes
  }

  var attemptCount: Int { modes.count }

  func readiness() async -> ConnectionReadiness {
    if isHoldingReadiness {
      heldReadiness += 1
      await withCheckedContinuation { heldReadinessContinuations.append($0) }
    }
    return currentReadiness
  }

  /// While true, readiness waits until `releaseReadiness()`, as iOS does until Bluetooth reports its state;
  /// `heldReadiness` counts the waiting.
  private var isHoldingReadiness = false
  private(set) var heldReadiness = 0
  private var heldReadinessContinuations: [CheckedContinuation<Void, Never>] = []

  func holdReadiness() { isHoldingReadiness = true }
  func releaseReadiness() {
    isHoldingReadiness = false
    heldReadinessContinuations.forEach { $0.resume() }
    heldReadinessContinuations = []
  }

  func attempt(_ id: DeviceId, mode: ConnectMode) async throws -> [GattService] {
    modes.append(mode)
    do {
      while outcomes.isEmpty {
        try await Task.sleep(for: .milliseconds(5))
      }
    } catch {
      cancelledAttempts += 1
      throw error
    }
    switch outcomes.removeFirst() {
    case let .succeed(services): return services
    case let .fail(error): throw error
    case let .succeedLate(services, pause):
      await withCheckedContinuation { continuation in
        Task.detached {
          try? await Task.sleep(for: pause)
          continuation.resume()
        }
      }
      return services
    }
  }

  /// What the next attempt, or one already waiting for the device, ends with.
  func add(_ outcome: Outcome) {
    outcomes.append(outcome)
  }

  func disconnect(_ id: DeviceId) async {
    disconnectCount += 1
    restoredLinks.remove(id)
    if let disconnectPause { try? await Task.sleep(for: disconnectPause) }
  }

  /// The links the platform handed back when it relaunched the app, and those `cancelRestored` ended.
  private(set) var restoredLinks: Set<DeviceId> = []
  private(set) var endedRestoredLinks: [DeviceId] = []

  func setRestoredLinks(_ ids: Set<DeviceId>) {
    restoredLinks = ids
  }

  func keepRestored(_ id: DeviceId) async {
    restoredLinks.remove(id)
  }

  func cancelRestored(keeping kept: Set<DeviceId>) async {
    endedRestoredLinks += restoredLinks.subtracting(kept).sorted { $0.rawValue < $1.rawValue }
    restoredLinks = []
  }

  /// How long a disconnect takes, for tests of what happens meanwhile.
  var disconnectPause: Duration?

  func setDisconnectPause(_ pause: Duration) {
    disconnectPause = pause
  }

  /// How many of the next connections are already gone when the coordinator checks, as after a drop that arrived
  /// while the attempt was finishing.
  var lostOnArrival = 0

  func loseOnArrival(_ count: Int) {
    lostOnArrival = count
  }

  func isConnected(_ id: DeviceId) async -> Bool {
    guard lostOnArrival > 0 else { return true }
    lostOnArrival -= 1
    return false
  }

  func disconnections() async -> AsyncStream<PlatformDisconnect> {
    let (stream, continuation) = AsyncStream<PlatformDisconnect>.makeStream()
    observers.append(continuation)
    return stream
  }

  nonisolated func isTransient(_ error: BleError) -> Bool {
    error.platformCode.map(transientCodes.contains) ?? false
  }

  func name(of id: DeviceId) async -> String? {
    nameLookups += 1
    if nameLookups == 1, isHoldingFirstNameLookup {
      await withCheckedContinuation { heldNameLookup = $0 }
    }
    return "Thermo-1"
  }

  private(set) var nameLookups = 0
  private var isHoldingFirstNameLookup = false
  private var heldNameLookup: CheckedContinuation<Void, Never>?

  /// The first name lookup waits for `releaseNameLookup()`, for tests of what happens meanwhile; later ones answer
  /// at once.
  func holdFirstNameLookup() {
    isHoldingFirstNameLookup = true
  }

  func releaseNameLookup() {
    heldNameLookup?.resume()
    heldNameLookup = nil
  }

  /// The devices connected to the phone by other apps or the system.
  var systemDevices: [SystemConnectedDevice] = []
  /// The services each listing of system-connected devices asked for.
  private(set) var systemServices: [[ServiceUuid]] = []

  func setSystemDevices(_ devices: [SystemConnectedDevice]) {
    systemDevices = devices
  }

  func systemConnected(services: [ServiceUuid]) async throws -> [SystemConnectedDevice] {
    systemServices.append(services)
    return systemDevices
  }

  /// Every characteristic gets the descriptors 2902 and 2901.
  func withDescriptors(_ services: [GattService], of id: DeviceId) async throws -> [GattService] {
    services.map { service in
      GattService(
        uuid: service.uuid,
        characteristics: service.characteristics.map {
          GattCharacteristic(uuid: $0.uuid, properties: $0.properties, descriptors: [DescriptorUuid("2902")!, DescriptorUuid("2901")!])
        }
      )
    }
  }

  func setReadiness(_ readiness: ConnectionReadiness) {
    currentReadiness = readiness
  }

  /// The device drops the connection by itself.
  func drop(_ id: DeviceId, _ disconnect: Disconnect) {
    observers.forEach { $0.yield(PlatformDisconnect(id: id, disconnect: disconnect)) }
  }
}

/// Collects connection changes as they arrive.
actor ConnectionRecorder {
  private(set) var changes: [ConnectionChange] = []

  init(_ stream: AsyncStream<ConnectionChange>) {
    Task { for await change in stream { await self.append(change) } }
  }

  private func append(_ change: ConnectionChange) { changes.append(change) }

  var states: [ConnectionState] { changes.map(\.state) }
}

let heartRateService = GattService(
  uuid: ServiceUuid("180D")!,
  characteristics: [GattCharacteristic(uuid: CharacteristicUuid("2A37")!, properties: [.notify])]
)

func transientFailure() -> BleError {
  BleError(code: .connectionFailed, message: "GATT error", platformCode: 133, operation: "connect")
}

/// An `ActiveConnectionStore` in memory, starting with what a previous launch saved.
actor FakeActiveConnectionStore: ActiveConnectionStore {
  private(set) var saved: [ActiveConnection]

  init(saved: [ActiveConnection] = []) {
    self.saved = saved
  }

  func load() async -> [ActiveConnection] { saved }
  func save(_ connections: [ActiveConnection]) async { saved = connections }
}

/// A `RememberedDeviceStore` in memory, starting with what a previous launch saved.
actor FakeRememberedDeviceStore: RememberedDeviceStore {
  private(set) var saved: [RememberedDevice]

  init(saved: [RememberedDevice] = []) {
    self.saved = saved
  }

  func load() async -> [RememberedDevice] { saved }
  func save(_ devices: [RememberedDevice]) async { saved = devices }
}
