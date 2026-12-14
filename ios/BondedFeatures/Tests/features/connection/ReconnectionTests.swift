import Testing
@testable import BondedFeatures

@Suite("Reconnection")
struct ReconnectionTests {
  private let device = DeviceId("A")
  private let lost = Disconnect(reason: .outOfRange, error: BleError(code: .disconnected, message: "Out of range", platformCode: 6))

  private func coordinator(
    _ source: FakeConnectionSource,
    bus: EventBus = EventBus(),
    active: FakeActiveConnectionStore = FakeActiveConnectionStore()
  ) -> ConnectionCoordinator {
    ConnectionCoordinator(
      source: source,
      bus: bus,
      store: FakeRememberedDeviceStore(),
      activeStore: active,
      retry: RetryPolicy(directAttempts: 2),
      now: { 5000 }
    )
  }

  /// A connected device that then dropped, with the coordinator reconnecting.
  private func dropped(
    _ source: FakeConnectionSource,
    options: ConnectOptions = ConnectOptions()
  ) async throws -> (ConnectionCoordinator, ConnectionRecorder) {
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device, options: options)
    await source.drop(device, lost)
    await eventually { await recorder.states.last == .reconnecting }
    return (coordinator, recorder)
  }

  @Test("connects again by itself after a drop")
  func connectsAgainByItselfAfterADrop() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let (coordinator, recorder) = try await dropped(source)
    #expect(await recorder.changes.last?.lastDisconnect == lost)

    await source.add(.succeed([heartRateService]))
    await eventually { await recorder.states.last == .connected }

    #expect(await recorder.states == [.connecting, .connected, .reconnecting, .connected])
    #expect(try await coordinator.services(of: device) == [heartRateService])
  }

  @Test("doesn't connect again when the app turned reconnecting off")
  func doesntConnectAgainWhenTheAppTurnedReconnectingOff() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device, options: ConnectOptions(autoReconnect: false))

    await source.drop(device, lost)
    await eventually { await recorder.states.last == .disconnected }

    #expect(await source.attemptCount == 1)
  }

  @Test("stops reconnecting when disconnect is called")
  func stopsReconnectingWhenDisconnectIsCalled() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let (coordinator, recorder) = try await dropped(source)

    await coordinator.disconnect(device)

    #expect(await recorder.changes.last?.state == .disconnected)
    #expect(await recorder.changes.last?.lastDisconnect == Disconnect(reason: .requested))
    await source.add(.succeed([heartRateService]))
    try? await Task.sleep(for: .milliseconds(50))
    #expect(await recorder.states.last == .disconnected)
  }

  @Test("stops reconnecting after its timeout and keeps why the connection dropped")
  func stopsReconnectingAfterItsTimeoutAndKeepsWhyTheConnectionDropped() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let (_, recorder) = try await dropped(source, options: ConnectOptions(reconnectTimeout: .milliseconds(50)))

    await eventually { await recorder.states.last == .disconnected }

    #expect(await recorder.changes.last?.lastDisconnect == lost)
  }

  @Test("stops reconnecting when the device removed its bond")
  func stopsReconnectingWhenTheDeviceRemovedItsBond() async throws {
    let unbonded = BleError(code: .pairingRequired, message: "The device no longer has its bond with this phone", platformCode: 14)
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService]), .fail(unbonded)])
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device)

    await source.drop(device, lost)
    await eventually { await recorder.states.last == .disconnected }
    #expect(await recorder.changes.last?.lastDisconnect == Disconnect(reason: .failed, error: unbonded))

    // A drop that already says the bond is gone doesn't start reconnecting at all.
    await source.add(.succeed([heartRateService]))
    try await coordinator.connect(device)
    await source.drop(device, Disconnect(reason: .failed, error: unbonded))
    await eventually { await recorder.states.last == .disconnected }
    #expect(await source.attemptCount == 3)
  }

  @Test("keeps reconnecting through failures")
  func keepsReconnectingThroughFailures() async throws {
    let refused = BleError(code: .connectionFailed, message: "Couldn't connect", platformCode: 2)
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService]), .fail(refused), .succeed([heartRateService])])
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device)

    await source.drop(device, lost)
    await eventually { await source.attemptCount == 3 }
    await eventually { await recorder.states.last == .connected }


    #expect(await recorder.states == [.connecting, .connected, .reconnecting, .connected])
  }

  @Test("waits for Bluetooth to come back while reconnecting")
  func waitsForBluetoothToComeBackWhileReconnecting() async throws {
    let off = BleError(code: .bluetoothOff, message: "Bluetooth is off", operation: "connect")
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService]), .fail(off)])
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device)

    await source.setReadiness(.bluetoothOff)
    await source.drop(device, Disconnect(reason: .bluetoothOff, error: off))
    await eventually { await source.attemptCount == 2 }
    #expect(await recorder.states.last == .reconnecting)

    await source.setReadiness(.ready)
    await source.add(.succeed([heartRateService]))
    for _ in 0..<5 where await recorder.states.last != .connected {
      await eventually { await recorder.states.last == .connected }
    }
    #expect(await recorder.states.last == .connected)
  }

  @Test("shares the reconnection with a connect call")
  func sharesTheReconnectionWithAConnectCall() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let (coordinator, _) = try await dropped(source)

    let joined = Task { try await coordinator.connect(device) }
    await source.add(.succeed([heartRateService]))
    try await joined.value

    #expect(await source.attemptCount == 2)
  }

  @Test("connects again when the link dropped just as it connected")
  func connectsAgainWhenTheLinkDroppedJustAsItConnected() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    await source.loseOnArrival(1)
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())

    try await coordinator.connect(device)
    await eventually { await recorder.states.last == .reconnecting }
    await source.add(.succeed([heartRateService]))
    await eventually { await recorder.states.last == .connected }

    #expect(await recorder.states == [.connecting, .connected, .reconnecting, .connected])
  }

  @Test("keeps the reason of a drop that arrived just as the device connected")
  func keepsTheReasonOfADropThatArrivedJustAsTheDeviceConnected() async throws {
    let source = FakeConnectionSource(outcomes: [.succeedLate([heartRateService], .milliseconds(50))])
    await source.loseOnArrival(1)
    let coordinator = coordinator(source)
    let recorder = ConnectionRecorder(await coordinator.changes())

    let connecting = Task { try await coordinator.connect(device) }
    await eventually { await source.attemptCount == 1 }
    await source.drop(device, lost)
    try await connecting.value
    await eventually { await recorder.states.last == .reconnecting }

    #expect(await recorder.changes.last?.lastDisconnect == lost)
  }

  @Test("gives a connect call its own timeout while reconnecting, and keeps reconnecting")
  func givesAConnectCallItsOwnTimeoutWhileReconnecting() async throws {
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let (coordinator, recorder) = try await dropped(source)

    await #expect { try await coordinator.connect(device, options: ConnectOptions(timeout: .milliseconds(50))) } throws: {
      ($0 as? BleError)?.code == .timeout
    }
    #expect(await recorder.states.last == .reconnecting)

    await source.add(.succeed([heartRateService]))
    await eventually { await recorder.states.last == .connected }
    #expect(await recorder.states.last == .connected)
  }

  @Test("publishes the drop and the reconnection")
  func publishesTheDropAndTheReconnection() async throws {
    let bus = EventBus()
    let published = bus.events()
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let coordinator = coordinator(source, bus: bus)
    try await coordinator.connect(device)

    await source.drop(device, lost)
    await source.add(.succeed([heartRateService]))

    var kinds: [DomainEvent.Kind] = []
    for await event in published {
      kinds.append(event.kind)
      if kinds.count == 5 { break }
    }
    #expect(kinds == [.connecting, .connected, .disconnected, .reconnecting, .connected])
  }

  @Test("pauses longer each time a device drops right after connecting")
  func pausesLongerEachTimeADeviceDropsRightAfterConnecting() {
    let retry = RetryPolicy()

    #expect(retry.pause(afterQuickDrops: 0) == nil)
    #expect(retry.pause(afterQuickDrops: 1) == .milliseconds(250))
    #expect(retry.pause(afterQuickDrops: 2) == .milliseconds(500))
    #expect(retry.pause(afterQuickDrops: 10) == .seconds(2))
    #expect(retry.pause(afterQuickDrops: 1000) == .seconds(2))
    #expect(retry.backoff(beforeAttempt: 100_000) == .seconds(2))
  }

  @Test("keeps a connection the app didn't end for the next start")
  func keepsAConnectionTheAppDidntEndForTheNextStart() async throws {
    let active = FakeActiveConnectionStore()
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService]), .succeed([heartRateService])])
    let coordinator = coordinator(source, active: active)

    try await coordinator.connect(device, options: ConnectOptions(reconnectTimeout: .seconds(60)))
    #expect(await active.saved == [ActiveConnection(id: device, reconnectTimeoutMs: 60_000)])

    await coordinator.disconnect(device)
    #expect(await active.saved.isEmpty)

    try await coordinator.connect(device, options: ConnectOptions(autoReconnect: false))
    #expect(await active.saved.isEmpty)
  }

  @Test("stops keeping a connection that ended without the app")
  func stopsKeepingAConnectionThatEndedWithoutTheApp() async throws {
    let active = FakeActiveConnectionStore()
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let coordinator = coordinator(source, active: active)
    let recorder = ConnectionRecorder(await coordinator.changes())
    try await coordinator.connect(device, options: ConnectOptions(reconnectTimeout: .milliseconds(50)))
    #expect(await active.saved.count == 1)

    await source.drop(device, lost)
    await eventually { await recorder.states.last == .disconnected }

    #expect(await active.saved.isEmpty)
  }

  @Test("continues the connections the app didn't end when it starts again")
  func continuesTheConnectionsTheAppDidntEndWhenItStartsAgain() async throws {
    let active = FakeActiveConnectionStore(saved: [ActiveConnection(id: device, reconnectTimeoutMs: nil)])
    let source = FakeConnectionSource()
    let coordinator = coordinator(source, active: active)
    let recorder = ConnectionRecorder(await coordinator.changes())

    await coordinator.restore()
    await eventually { await recorder.states.last == .reconnecting }
    await source.add(.succeed([heartRateService]))
    await eventually { await recorder.states.last == .connected }

    #expect(await recorder.states == [.reconnecting, .connected])
    #expect(try await coordinator.services(of: device) == [heartRateService])
    #expect(await active.saved == [ActiveConnection(id: device, reconnectTimeoutMs: nil)])
  }

  @Test("doesn't continue a connection the app ended before it was restored")
  func doesntContinueAConnectionTheAppEndedBeforeItWasRestored() async {
    let active = FakeActiveConnectionStore(saved: [ActiveConnection(id: device, reconnectTimeoutMs: nil)])
    let source = FakeConnectionSource()
    let coordinator = coordinator(source, active: active)
    let recorder = ConnectionRecorder(await coordinator.changes())

    await coordinator.disconnect(device)
    await coordinator.restore()
    try? await Task.sleep(for: .milliseconds(50))

    #expect(await recorder.states.isEmpty)
    #expect(await active.saved.isEmpty)
  }

  @Test("ends a link iOS restored that the app didn't keep connected")
  func endsALinkIOSRestoredThatTheAppDidntKeepConnected() async {
    let other = DeviceId("B")
    let active = FakeActiveConnectionStore(saved: [ActiveConnection(id: device, reconnectTimeoutMs: nil)])
    let source = FakeConnectionSource()
    await source.setRestoredLinks([device, other])
    let coordinator = coordinator(source, active: active)

    await coordinator.restore()

    #expect(await source.endedRestoredLinks == [other])
  }

  @Test("keeps a link iOS restored when the app connects to it before Bluetooth is on")
  func keepsALinkIOSRestoredWhenTheAppConnectsToItBeforeBluetoothIsOn() async throws {
    let source = FakeConnectionSource()
    await source.setRestoredLinks([device])
    await source.holdReadiness()
    let coordinator = coordinator(source)
    let connecting = Task { try await coordinator.connect(device, options: ConnectOptions(autoReconnect: false)) }
    await eventually { await source.heldReadiness == 1 }

    await coordinator.restore()
    await source.releaseReadiness()
    await source.add(.succeed([heartRateService]))
    try await connecting.value

    #expect(await source.endedRestoredLinks.isEmpty)
  }

  @Test("disconnects a link iOS restored even before the restore ran")
  func disconnectsALinkIOSRestoredEvenBeforeTheRestoreRan() async {
    let active = FakeActiveConnectionStore(saved: [ActiveConnection(id: device, reconnectTimeoutMs: nil)])
    let source = FakeConnectionSource()
    await source.setRestoredLinks([device])
    let coordinator = coordinator(source, active: active)

    await coordinator.disconnect(device)

    #expect(await source.restoredLinks.isEmpty)
    #expect(await active.saved.isEmpty)
  }

  @Test("applies the options of a connect call to a connection that's already up")
  func appliesTheOptionsOfAConnectCallToAConnectionThatsAlreadyUp() async throws {
    let active = FakeActiveConnectionStore()
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    let coordinator = coordinator(source, active: active)
    try await coordinator.connect(device)
    #expect(await active.saved.count == 1)

    try await coordinator.connect(device, options: ConnectOptions(autoReconnect: false))

    #expect(await active.saved.isEmpty)
  }

  @Test("applies a connect call's options when another call connects the device first")
  func appliesAConnectCallsOptionsWhenAnotherCallConnectsTheDeviceFirst() async throws {
    let active = FakeActiveConnectionStore()
    let source = FakeConnectionSource(outcomes: [.succeed([heartRateService])])
    await source.holdFirstNameLookup()
    let coordinator = coordinator(source, active: active)

    let late = Task { try await coordinator.connect(device, options: ConnectOptions(autoReconnect: false)) }
    await eventually { await source.nameLookups == 1 }
    #expect(await source.nameLookups == 1)
    try await coordinator.connect(device)
    await source.releaseNameLookup()
    try await late.value

    #expect(await source.attemptCount == 1)
    #expect(await active.saved.isEmpty)
  }

  @Test("turns background connections on only when the app declares them")
  func turnsBackgroundConnectionsOnOnlyWhenTheAppDeclaresThem() {
    #expect(BluetoothCentral.restoreIdentifier(infoDictionary: ["UIBackgroundModes": ["audio", "bluetooth-central"]]) != nil)
    #expect(BluetoothCentral.restoreIdentifier(infoDictionary: ["UIBackgroundModes": ["audio"]]) == nil)
    #expect(BluetoothCentral.restoreIdentifier(infoDictionary: nil) == nil)
  }
}
