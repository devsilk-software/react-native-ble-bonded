import Testing
@testable import BondedFeatures

@Suite("Subscriptions across launches")
struct RestoredSubscriptionTests {
  private let device = DeviceId("A")

  private func source() -> FakeCharacteristicSource {
    FakeCharacteristicSource(characteristics: [testCharacteristic: [.read, .notify]])
  }

  private func saved() -> SavedSubscription {
    SavedSubscription(device: device, address: testCharacteristic, isIndication: false)
  }

  @Test("keeps a subscription the app didn't remove for the next start")
  func keepsASubscriptionTheAppDidntRemoveForTheNextStart() async throws {
    let store = FakeSubscriptionStore()
    let registry = SubscriptionRegistry(source: source(), bus: EventBus(), store: store)

    let subscription = try await registry.subscribe(to: testCharacteristic, on: device)
    #expect(await store.saved == [saved()])

    await registry.remove(subscription.id)
    #expect(await store.saved.isEmpty)
  }

  @Test("delivers every value received before the app subscribed again, in order, then the new ones")
  func deliversEveryValueReceivedBeforeTheAppSubscribedAgain() async throws {
    let source = source()
    let registry = SubscriptionRegistry(source: source, bus: EventBus(), store: FakeSubscriptionStore(saved: [saved()]))
    await registry.restore()

    for value in 1...5 { await source.notify([UInt8(value)], at: testCharacteristic, on: device) }
    try? await Task.sleep(for: .milliseconds(20))
    let subscription = try await registry.subscribe(to: testCharacteristic, on: device)
    let recorder = SubscriptionRecorder(subscription.events)
    await source.notify([6], at: testCharacteristic, on: device)
    await eventually { await recorder.events.count == 6 }

    #expect(await recorder.events == (1...6).map { .value([UInt8($0)]) })
    // Notifications were on already: the device wasn't asked again.
    #expect(await source.switchAttempts == 0)
  }

  @Test("keeps a detached subscription's notifications on and hands its values to the next subscribe, in order")
  func keepsADetachedSubscriptionsNotificationsOn() async throws {
    let source = source()
    let store = FakeSubscriptionStore()
    let registry = SubscriptionRegistry(source: source, bus: EventBus(), store: store)
    let first = try await registry.subscribe(to: testCharacteristic, on: device)
    let before = SubscriptionRecorder(first.events)
    await source.notify([1], at: testCharacteristic, on: device)
    await eventually { await before.events.count == 1 }

    await registry.detach(first.id)
    for value in 2...3 { await source.notify([UInt8(value)], at: testCharacteristic, on: device) }
    try? await Task.sleep(for: .milliseconds(20))
    let second = try await registry.subscribe(to: testCharacteristic, on: device)
    let after = SubscriptionRecorder(second.events)
    await source.notify([4], at: testCharacteristic, on: device)
    await eventually { await after.events.count == 3 }

    #expect(await before.events == [.value([1])])
    #expect(await after.events == (2...4).map { .value([UInt8($0)]) })
    #expect(await source.notificationSwitches.map(\.isOn) == [true])
    #expect(await store.saved == [saved()])
  }

  @Test("switches a restored subscription back on when its device connects")
  func switchesARestoredSubscriptionBackOnWhenItsDeviceConnects() async {
    let source = source()
    let bus = EventBus()
    let registry = SubscriptionRegistry(source: source, bus: bus, store: FakeSubscriptionStore(saved: [saved()]))
    await registry.restore()

    await bus.publish(DomainEvent(kind: .connected, deviceId: device))
    await eventually { await source.switchAttempts == 1 }

    #expect(await source.notificationSwitches.map(\.isOn) == [true])
  }

  @Test("says how many values it dropped when more arrived than it keeps")
  func saysHowManyValuesItDroppedWhenMoreArrivedThanItKeeps() async throws {
    let source = source()
    let registry = SubscriptionRegistry(source: source, bus: EventBus(), store: FakeSubscriptionStore(saved: [saved()]), bufferLimit: 4 * (1 + ValueBuffer.costPerValue))
    await registry.restore()

    for value in 1...6 { await source.notify([UInt8(value)], at: testCharacteristic, on: device) }
    try? await Task.sleep(for: .milliseconds(20))
    let subscription = try await registry.subscribe(to: testCharacteristic, on: device)
    let recorder = SubscriptionRecorder(subscription.events)
    await eventually { await recorder.events.count == 5 }

    let events = await recorder.events
    guard case let .failed(error) = events.first else {
      Issue.record("expected the drop to be reported first, got \(events)")
      return
    }
    #expect(error.code == .valuesDropped)
    #expect(error.message.hasPrefix("2 values"))
    #expect(Array(events.dropFirst()) == (3...6).map { .value([UInt8($0)]) })
  }

  @Test("tells the app when notifications couldn't be switched back on before it subscribed again")
  func tellsTheAppWhenNotificationsCouldntBeSwitchedBackOn() async throws {
    let source = source()
    let bus = EventBus()
    let registry = SubscriptionRegistry(source: source, bus: bus, store: FakeSubscriptionStore(saved: [saved()]))
    await registry.restore()
    let refusal = BleError(code: .pairingRequired, message: "Pairing required", deviceId: device, operation: "subscribe")
    await source.failSwitchingOn(with: refusal)

    await bus.publish(DomainEvent(kind: .connected, deviceId: device))
    await eventually { await source.switchAttempts == 1 }
    try? await Task.sleep(for: .milliseconds(20))
    let subscription = try await registry.subscribe(to: testCharacteristic, on: device)
    let recorder = SubscriptionRecorder(subscription.events)
    await eventually { await recorder.events.count == 1 }

    #expect(await recorder.events == [.failed(refusal)])
  }

  @Test("drops a forgotten device's saved subscriptions")
  func dropsAForgottenDevicesSavedSubscriptions() async throws {
    let store = FakeSubscriptionStore()
    let bus = EventBus()
    let registry = SubscriptionRegistry(source: source(), bus: bus, store: store)
    _ = try await registry.subscribe(to: testCharacteristic, on: device)

    await bus.publish(DomainEvent(kind: .forgotten, deviceId: device))
    await eventually { await store.saved.isEmpty }

    #expect(await store.saved.isEmpty)
  }

  @Test("forgets a device's saved subscriptions even while they are still loading, and keeps the other devices'")
  func forgetsADevicesSavedSubscriptionsEvenWhileTheyAreStillLoading() async throws {
    let source = source()
    let store = FakeSubscriptionStore(saved: [saved(), savedOnOtherDevice()])
    await store.holdLoads()
    let bus = EventBus()
    let registry = SubscriptionRegistry(source: source, bus: bus, store: store)
    let restoring = Task { await registry.restore() }
    await eventually { await store.heldLoads == 1 }

    await bus.publish(DomainEvent(kind: .forgotten, deviceId: device))
    try? await Task.sleep(for: .milliseconds(20))
    await store.releaseLoads()
    await restoring.value
    await eventually { await store.saved == [savedOnOtherDevice()] }

    #expect(await store.saved == [savedOnOtherDevice()])
    // Had the load put it back, subscribing would take it over without asking the device.
    _ = try await registry.subscribe(to: testCharacteristic, on: device)
    #expect(await source.switchAttempts == 1)
  }

  @Test("forgets a device's saved subscriptions when the forget comes before they start loading")
  func forgetsADevicesSavedSubscriptionsWhenTheForgetComesBeforeTheyStartLoading() async throws {
    let source = source()
    let store = FakeSubscriptionStore(saved: [saved(), savedOnOtherDevice()])
    let bus = EventBus()
    let registry = SubscriptionRegistry(source: source, bus: bus, store: store)

    await bus.publish(DomainEvent(kind: .forgotten, deviceId: device))
    await registry.restore()
    await eventually { await store.saved == [savedOnOtherDevice()] }

    #expect(await store.saved == [savedOnOtherDevice()])
    _ = try await registry.subscribe(to: testCharacteristic, on: device)
    #expect(await source.switchAttempts == 1)
  }

  private func savedOnOtherDevice() -> SavedSubscription {
    SavedSubscription(device: DeviceId("B"), address: testCharacteristic, isIndication: false)
  }
}
