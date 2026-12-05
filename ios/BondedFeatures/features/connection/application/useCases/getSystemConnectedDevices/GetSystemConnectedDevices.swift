/// The devices connected to the phone by any app or by the system that offer one of the services; iOS lists only
/// those. Throws a `BleError` when Bluetooth is off or not permitted.
public struct GetSystemConnectedDevices: Sendable {
  private let coordinator: ConnectionCoordinator

  public init(coordinator: ConnectionCoordinator) {
    self.coordinator = coordinator
  }

  public func callAsFunction(services: [ServiceUuid]) async throws -> [SystemConnectedDevice] {
    try await coordinator.systemConnected(services: services)
  }
}
