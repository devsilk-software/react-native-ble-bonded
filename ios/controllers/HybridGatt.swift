import BondedFeatures
import Foundation
import NitroModules

/// The `Gatt` HybridObject: calls the `gatt` feature's use cases and maps between them and the generated Nitro types.
/// Nothing else lives here (decision A5).
final class HybridGatt: HybridGattSpec {
  private static let operations = CancellableOperations()
  private static let deliveries = SubscriptionDeliveries()

  static func cancel(operation: Double) throws {
    operations.cancel(operation)
  }

  static func read(id: String, service: String, characteristic: String, timeoutMs: Double, operation: Double?) throws -> any Promise<ArrayBuffer> {
    let address = try CharacteristicAddress(service, characteristic)
    operations.expect(operation)
    return Promise_ArrayBuffer.async {
      try await operations.run(operation, "read", on: id) {
        do {
          let value = try await CompositionRoot.shared.readCharacteristic(address, on: DeviceId(id), timeout: .milliseconds(Int64(timeoutMs)))
          return try ArrayBuffer.copy(data: Data(value))
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }

  static func write(
    id: String,
    service: String,
    characteristic: String,
    value: ArrayBuffer,
    withResponse: Bool,
    timeoutMs: Double,
    operation: Double?
  ) throws -> any Promise<Void> {
    let address = try CharacteristicAddress(service, characteristic)
    let bytes = [UInt8](value.toData(copyIfNeeded: true))
    operations.expect(operation)
    return Promise_void.async {
      try await operations.run(operation, "write", on: id) {
        do {
          try await CompositionRoot.shared.writeCharacteristic(
            bytes,
            to: address,
            on: DeviceId(id),
            withResponse: withResponse,
            timeout: .milliseconds(Int64(timeoutMs))
          )
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }

  static func writeChunked(
    id: String,
    service: String,
    characteristic: String,
    value: ArrayBuffer,
    withResponse: Bool,
    timeoutMs: Double,
    operation: Double?
  ) throws -> any Promise<Void> {
    let address = try CharacteristicAddress(service, characteristic)
    let bytes = [UInt8](value.toData(copyIfNeeded: true))
    operations.expect(operation)
    return Promise_void.async {
      try await operations.run(operation, "writeChunked", on: id) {
        do {
          try await CompositionRoot.shared.writeChunked(
            bytes,
            to: address,
            on: DeviceId(id),
            withResponse: withResponse,
            timeout: .milliseconds(Int64(timeoutMs))
          )
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }

  static func getMaxWriteLength(id: String) throws -> any Promise<Double> {
    Promise_double.async {
      do {
        return Double(try await CompositionRoot.shared.getMaxWriteLength(on: DeviceId(id)))
      } catch let error as BleError {
        throw RuntimeError(error.jsMessage)
      }
    }
  }

  static func readRssi(id: String, timeoutMs: Double, operation: Double?) throws -> any Promise<Double> {
    operations.expect(operation)
    return Promise_double.async {
      try await operations.run(operation, "readRssi", on: id) {
        do {
          return Double(try await CompositionRoot.shared.readRssi(on: DeviceId(id), timeout: .milliseconds(Int64(timeoutMs))))
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }
}

extension HybridGatt {
  static func readDescriptor(
    id: String,
    service: String,
    characteristic: String,
    descriptor: String,
    timeoutMs: Double,
    operation: Double?
  ) throws -> any Promise<ArrayBuffer> {
    let address = try CharacteristicAddress(service, characteristic)
    let uuid = try DescriptorUuid.parsing(descriptor)
    operations.expect(operation)
    return Promise_ArrayBuffer.async {
      try await operations.run(operation, "readDescriptor", on: id) {
        do {
          let value = try await CompositionRoot.shared.readDescriptor(uuid, of: address, on: DeviceId(id), timeout: .milliseconds(Int64(timeoutMs)))
          return try ArrayBuffer.copy(data: Data(value))
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }

  static func writeDescriptor(
    id: String,
    service: String,
    characteristic: String,
    descriptor: String,
    value: ArrayBuffer,
    timeoutMs: Double,
    operation: Double?
  ) throws -> any Promise<Void> {
    let address = try CharacteristicAddress(service, characteristic)
    let uuid = try DescriptorUuid.parsing(descriptor)
    let bytes = [UInt8](value.toData(copyIfNeeded: true))
    operations.expect(operation)
    return Promise_void.async {
      try await operations.run(operation, "writeDescriptor", on: id) {
        do {
          try await CompositionRoot.shared.writeDescriptor(bytes, to: uuid, of: address, on: DeviceId(id), timeout: .milliseconds(Int64(timeoutMs)))
        } catch let error as BleError {
          throw RuntimeError(error.jsMessage)
        }
      }
    }
  }
}

extension DescriptorUuid {
  /// From the UUID JavaScript passed, short or full; a malformed one rejects with a message naming it.
  static func parsing(_ text: String) throws -> DescriptorUuid {
    guard let uuid = DescriptorUuid(text) else {
      throw RuntimeError(BleError(code: .unknown, message: "Not a descriptor UUID: \(text)").jsMessage)
    }
    return uuid
  }
}

extension HybridGatt {
  static func subscribe(
    id: String,
    service: String,
    characteristic: String,
    onValues: any Callback<([ArrayBuffer]), Void>,
    onError: any Callback<(String), Void>,
    onEnd: any Callback<(), Void>
  ) throws -> any Promise<Double> {
    let address = try CharacteristicAddress(service, characteristic)
    return Promise_double.async {
      let subscription: (id: Int, events: AsyncStream<SubscriptionEvent>)
      do {
        subscription = try await CompositionRoot.shared.subscribe(to: address, on: DeviceId(id))
      } catch let error as BleError {
        throw RuntimeError(error.jsMessage)
      }
      let batcher = ValueBatcher { values in
        let buffers = values.compactMap { try? ArrayBuffer.copy(data: Data($0)) }
        onValues.callAndForget(buffers)
      }
      // The stream ends when the subscription is removed or detached or the device is forgotten; so does this task.
      let events = subscription.events
      let delivery = Task {
        for await event in events {
          switch event {
          case let .value(value):
            await batcher.add(value)
          case let .failed(error):
            await batcher.flush()
            onError.callAndForget(error.jsMessage)
          case .ended:
            await batcher.flush()
            onEnd.callAndForget()
          }
        }
        await batcher.flush()
        await deliveries.remove(subscription.id)
      }
      await deliveries.add(delivery, for: subscription.id)
      return Double(subscription.id)
    }
  }

  static func unsubscribe(subscription: Double) throws -> any Promise<Void> {
    Promise_void.async {
      await CompositionRoot.shared.unsubscribe(Int(subscription))
    }
  }

  static func detach(subscription: Double) throws -> any Promise<Void> {
    Promise_void.async {
      let delivery = await deliveries.task(for: Int(subscription))
      await CompositionRoot.shared.detach(Int(subscription))
      await delivery?.value
    }
  }
}

/// What hands each subscription's values to JavaScript, so detaching can wait until the last one is handed over.
actor SubscriptionDeliveries {
  private var tasks: [Int: Task<Void, Never>] = [:]

  func add(_ task: Task<Void, Never>, for subscription: Int) {
    tasks[subscription] = task
  }

  func remove(_ subscription: Int) {
    tasks[subscription] = nil
  }

  func task(for subscription: Int) -> Task<Void, Never>? {
    tasks[subscription]
  }
}

/// Collects notified values and hands them to JavaScript in one call about every 16 ms (decision A4), in order, so a
/// fast device doesn't flood the bridge.
actor ValueBatcher {
  private let deliver: @Sendable ([[UInt8]]) -> Void
  private var pending: [[UInt8]] = []
  private var isScheduled = false

  init(deliver: @escaping @Sendable ([[UInt8]]) -> Void) {
    self.deliver = deliver
  }

  func add(_ value: [UInt8]) {
    pending.append(value)
    guard !isScheduled else { return }
    isScheduled = true
    Task {
      try? await Task.sleep(for: .milliseconds(16))
      self.flush()
    }
  }

  func flush() {
    isScheduled = false
    guard !pending.isEmpty else { return }
    let values = pending
    pending = []
    deliver(values)
  }
}

extension CharacteristicAddress {
  /// From the UUIDs JavaScript passed, short or full; a malformed one rejects with a message naming it.
  init(_ service: String, _ characteristic: String) throws {
    guard let serviceUuid = ServiceUuid(service) else {
      throw RuntimeError(BleError(code: .unknown, message: "Not a service UUID: \(service)").jsMessage)
    }
    guard let characteristicUuid = CharacteristicUuid(characteristic) else {
      throw RuntimeError(BleError(code: .unknown, message: "Not a characteristic UUID: \(characteristic)").jsMessage)
    }
    self.init(service: serviceUuid, characteristic: characteristicUuid)
  }
}
