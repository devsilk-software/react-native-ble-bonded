import Foundation

/// The app's subscriptions: one per characteristic, kept until removed, across disconnects and across launches.
/// Switches notifications back on after each reconnect, which the `connection` feature announces on the event bus,
/// and drops a device's subscriptions when the app forgets it. A subscription nothing in the app listens to, as after
/// the app started again, keeps every value it receives until the app subscribes again (decision A12).
public actor SubscriptionRegistry {
  private let source: any CharacteristicSource
  /// Subscribed when the registry is built, so a forget published before it starts listening still reaches it.
  private let events: AsyncStream<DomainEvent>
  private let store: any SubscriptionStore
  private let bufferLimit: Int
  private var nextId = 1
  private var entries: [Int: SubscriptionEntry] = [:]
  private var isListening = false
  /// The load of the saved subscriptions; every caller waits for the same one, so nothing saves before it.
  private var loading: Task<Void, Never>?
  /// The last save; each new one waits for it and writes the list as it is then, so saves never land out of order.
  private var saving: Task<Void, Never>?

  private struct SubscriptionEntry {
    let device: DeviceId
    let address: CharacteristicAddress
    let isIndication: Bool
    /// Where values go; `nil` while nothing in the app listens, when they wait in `buffer`.
    var continuation: AsyncStream<SubscriptionEvent>.Continuation?
    var buffer: ValueBuffer
    /// Why notifications couldn't be switched back on while nothing listened, told to the app when it subscribes.
    var failure: BleError?
  }

  public init(source: any CharacteristicSource, bus: EventBus, store: any SubscriptionStore, bufferLimit: Int = ValueBuffer.defaultLimit) {
    self.source = source
    events = bus.events()
    self.store = store
    self.bufferLimit = bufferLimit
  }

  /// Takes back the subscriptions the app made and didn't remove before it last stopped. Nothing listens to them
  /// until the app subscribes again; their values wait meanwhile. Call once, when the app starts, before the
  /// `connection` feature restores the connections.
  public func restore() async {
    await listen()
    await loadSaved()
  }

  private func loadSaved() async {
    if loading == nil {
      loading = Task {
        let saved = await self.store.load()
        await self.add(saved)
      }
    }
    await loading?.value
  }

  private func add(_ saved: [SavedSubscription]) {
    for subscription in saved {
      guard let (device, address) = subscription.target, !entries.values.contains(where: { $0.device == device && $0.address == address }) else {
        continue
      }
      entries[nextId] = SubscriptionEntry(device: device, address: address, isIndication: subscription.isIndication, buffer: ValueBuffer(limit: bufferLimit))
      nextId += 1
    }
  }

  /// Subscribes and returns once the device switched notifications on: the subscription's ID and what it reports.
  /// Throws `alreadySubscribed` when the characteristic has one, or the usual checks' errors.
  public func subscribe(to address: CharacteristicAddress, on id: DeviceId) async throws -> (id: Int, events: AsyncStream<SubscriptionEvent>) {
    await listen()
    await loadSaved()
    if let (subscription, entry) = entries.first(where: { $0.value.device == id && $0.value.address == address }) {
      guard entry.continuation == nil else { throw Self.alreadySubscribed(address, id) }
      return (subscription, attach(subscription))
    }
    let properties = try await source.properties(of: address, on: id)
    if let failure = OperationCheck.failure(of: .subscribe, on: address, of: id, properties: properties) {
      throw failure
    }
    let isIndication = properties?.contains(.notify) != true
    try await switchNotifications(true, indicate: isIndication, on: address, of: id)
    // Another call may have subscribed while this one waited for the device.
    if entries.values.contains(where: { $0.device == id && $0.address == address }) {
      throw Self.alreadySubscribed(address, id)
    }
    let (events, continuation) = AsyncStream<SubscriptionEvent>.makeStream()
    let subscription = nextId
    nextId += 1
    entries[subscription] = SubscriptionEntry(
      device: id,
      address: address,
      isIndication: isIndication,
      continuation: continuation,
      buffer: ValueBuffer(limit: bufferLimit)
    )
    await persist()
    return (subscription, events)
  }

  /// Starts listening to a subscription that kept running without a listener: what it received meanwhile comes
  /// first, in order, then each new value. When it received more than it keeps, an error says how many of the
  /// oldest were dropped. Notifications are already on, so the device isn't asked again.
  private func attach(_ subscription: Int) -> AsyncStream<SubscriptionEvent> {
    let (events, continuation) = AsyncStream<SubscriptionEvent>.makeStream()
    guard let entry = entries[subscription] else { return events }
    if entry.buffer.dropped > 0 {
      continuation.yield(.failed(BleError(
        code: .valuesDropped,
        message: "\(entry.buffer.dropped) values of characteristic \(entry.address.characteristic) arrived while nothing in the app listened, more than the \(entry.buffer.limit / 1024) KB Bonded keeps; the oldest were dropped. The values after them are complete.",
        deviceId: entry.device,
        operation: "subscribe"
      )))
    }
    entry.buffer.values.forEach { continuation.yield(.value($0)) }
    if let failure = entry.failure {
      continuation.yield(.failed(failure))
    }
    entries[subscription]?.buffer = ValueBuffer(limit: bufferLimit)
    entries[subscription]?.failure = nil
    entries[subscription]?.continuation = continuation
    return events
  }

  /// Saves the subscriptions as they are once the previous save has finished.
  private func persist() async {
    let previous = saving
    let task = Task {
      await previous?.value
      await self.store.save(await self.snapshot())
    }
    saving = task
    await task.value
  }

  private func snapshot() -> [SavedSubscription] {
    entries.sorted { $0.key < $1.key }.map { SavedSubscription(device: $0.value.device, address: $0.value.address, isIndication: $0.value.isIndication) }
  }

  /// Stops listening to the subscription and keeps it: notifications stay on, and its values wait until the app
  /// subscribes again.
  public func detach(_ subscription: Int) {
    entries[subscription]?.continuation?.finish()
    entries[subscription]?.continuation = nil
  }

  /// Removes the subscription and switches notifications off when the device is connected.
  public func remove(_ subscription: Int) async {
    guard let entry = entries.removeValue(forKey: subscription) else { return }
    entry.continuation?.finish()
    await persist()
    try? await switchNotifications(false, indicate: entry.isIndication, on: entry.address, of: entry.device)
  }

  private func listen() async {
    guard !isListening else { return }
    isListening = true
    let notifications = await source.notifications()
    let events = self.events
    Task { [weak self] in
      for await notification in notifications {
        await self?.deliver(notification)
      }
    }
    Task { [weak self] in
      for await event in events {
        await self?.handle(event)
      }
    }
  }

  private func deliver(_ notification: CharacteristicNotification) {
    for (subscription, entry) in entries where entry.device == notification.id && entry.address == notification.address {
      if let continuation = entry.continuation {
        continuation.yield(.value(notification.value))
      } else {
        entries[subscription]?.buffer.append(notification.value)
      }
    }
  }

  private func handle(_ event: DomainEvent) async {
    guard let device = event.deviceId else { return }
    switch event.kind {
    case .connected:
      for (subscription, entry) in entries where entry.device == device {
        // The app may have removed it while an earlier one was switched on.
        guard entries[subscription] != nil else { continue }
        do {
          try await switchNotifications(true, indicate: entry.isIndication, on: entry.address, of: device)
          entries[subscription]?.failure = nil
        } catch {
          let failure = error as? BleError
            ?? BleError(code: .unknown, message: String(describing: error), deviceId: device, operation: "subscribe")
          // A disconnect isn't an error: the next reconnect switches notifications on again.
          guard failure.code != .notConnected else { continue }
          if let continuation = entries[subscription]?.continuation {
            continuation.yield(.failed(failure))
          } else {
            entries[subscription]?.failure = failure
          }
        }
      }
    case .forgotten:
      // A load still under way would put the device's subscriptions back, and a save before it would erase the rest.
      await loadSaved()
      for (subscription, entry) in entries where entry.device == device {
        entries[subscription] = nil
        entry.continuation?.yield(.ended)
        entry.continuation?.finish()
      }
      await persist()
    default:
      break
    }
  }

  /// Switches notifications on or off, giving up after 10 seconds like a read or write.
  private func switchNotifications(_ isOn: Bool, indicate: Bool, on address: CharacteristicAddress, of id: DeviceId) async throws {
    let timeout = Duration.seconds(10)
    let expired = BleError(
      code: .timeout,
      message: "The device didn't switch notifications \(isOn ? "on" : "off") for characteristic \(address.characteristic) within \(timeout)",
      deviceId: id,
      operation: "subscribe"
    )
    let source = source
    try await withOperationTimeout(timeout, timeout: expired) {
      try await source.setNotifications(isOn, indicate: indicate, on: address, of: id)
    }
  }

  private static func alreadySubscribed(_ address: CharacteristicAddress, _ id: DeviceId) -> BleError {
    BleError(
      code: .alreadySubscribed,
      message: "Characteristic \(address.characteristic) already has a subscription. Remove it first, or share its values in your app.",
      deviceId: id,
      operation: "subscribe"
    )
  }
}
