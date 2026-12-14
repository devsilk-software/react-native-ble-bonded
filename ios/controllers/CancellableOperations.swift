import BondedFeatures
import NitroModules
import os

/// The operations JavaScript may cancel, by the number it gave each. Cancelling one cancels its task, so its caller
/// stops waiting: the GATT queue then never sends it if it's still queued, or drops its answer if it's under way.
final class CancellableOperations: Sendable {
  private enum State: Sendable {
    case expected
    case cancelled
    case running(Owner, @Sendable () -> Void)
  }

  /// Which run an entry belongs to, so a run that ends never removes a later run's entry under the same number.
  private final class Owner: Sendable {}

  private let states = OSAllocatedUnfairLock(initialState: [Double: State]())

  /// Called as the app calls, before the operation's task starts, so a cancel that follows the call always finds it.
  func expect(_ operation: Double?) {
    guard let operation else { return }
    states.withLock { $0[operation] = .expected }
  }

  func cancel(_ operation: Double) {
    let cancelTask: (@Sendable () -> Void)? = states.withLock { states in
      switch states[operation] {
      case .expected:
        states[operation] = .cancelled
        return nil
      case .running(_, let cancel):
        states[operation] = nil
        return cancel
      case .cancelled, nil:
        return nil
      }
    }
    cancelTask?()
  }

  /// Runs `body` for the app's call `name` on device `id`, and throws `cancelled` once `cancel` is called with
  /// `operation`.
  func run<Result: Sendable>(
    _ operation: Double?,
    _ name: String,
    on id: String,
    _ body: @escaping @Sendable () async throws -> Result
  ) async throws -> Result {
    guard let operation else { return try await body() }
    let owner = Owner()
    // Decided and started under one lock, so an operation cancelled before it runs never reaches the device.
    let task: Task<Result, any Error>? = states.withLock { states in
      if case .cancelled = states[operation] {
        states[operation] = nil
        return nil
      }
      let task = Task { try await body() }
      states[operation] = .running(owner) { task.cancel() }
      return task
    }
    guard let task else { throw Self.cancelled(name, on: id) }
    defer {
      states.withLock { states in
        if case .running(let current, _) = states[operation], current === owner { states[operation] = nil }
      }
    }
    do {
      return try await task.value
    } catch {
      guard task.isCancelled else { throw error }
      throw Self.cancelled(name, on: id)
    }
  }

  private static func cancelled(_ name: String, on id: String) -> RuntimeError {
    RuntimeError(BleError(code: .cancelled, message: "The app cancelled the \(name)", deviceId: DeviceId(id), operation: name).jsMessage)
  }
}
