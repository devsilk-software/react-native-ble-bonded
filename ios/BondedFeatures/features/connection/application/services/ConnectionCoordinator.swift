import Foundation

/// Owns every device's connection: connects and discovers in one step, gives up after the timeout, retries
/// failures that may pass on their own, shares one attempt between callers, cancels an attempt on `disconnect`,
/// connects again by itself after a drop the app didn't ask for (decision R1), and reports each change, current
/// state first (decision A6), and publishes it for diagnostics.
public actor ConnectionCoordinator {
  private let source: any ConnectionSource
  private let bus: EventBus
  private let retry: RetryPolicy
  private let store: any RememberedDeviceStore
  private let activeStore: any ActiveConnectionStore
  private let now: @Sendable () -> Int64
  private var devices: [DeviceId: Entry] = [:]
  private var remembered: [DeviceId: RememberedDevice] = [:]
  private var hasLoaded = false
  /// The last save; each new one waits for it and writes the list as it is then, so saves never land out of order.
  private var saving: Task<Void, Never>?
  /// The connections the app hasn't ended, as saved for the next start, the load of them at start, and the last save.
  private var active: [DeviceId: ActiveConnection] = [:]
  private var loadingActive: Task<Void, Never>?
  private var hasUnsavedActive = false
  private var savingActive: Task<Void, Never>?
  private var observers: [UUID: AsyncStream<ConnectionChange>.Continuation] = [:]
  private var isWatching = false
  /// `connect()` calls waiting for a reconnection, each with its own timeout.
  private var joiners: [UUID: Joiner] = [:]

  private struct Joiner {
    let id: DeviceId
    let caller: CheckedContinuation<Void, any Error>
    let timer: Task<Void, Never>
  }

  private struct Entry {
    var name: String?
    var state: ConnectionState = .disconnected
    var lastDisconnect: Disconnect?
    var services: [GattService] = []
    var attempt: Task<[GattService], any Error>?
    var isCancelling = false
    /// A `disconnect()` still under way; a new connection waits for it.
    var disconnecting: Task<Void, Never>?
    /// How the device connected, kept to connect the same way again after a drop.
    var options: ConnectOptions?
    var connectedAt: ContinuousClock.Instant?
    /// Connections in a row that each dropped right after connecting.
    var quickDrops = 0
    /// A drop that arrived during the attempt under way, which ignores drops; kept in case the attempt still ends
    /// connected.
    var missedDrop: Disconnect?
  }

  public init(
    source: any ConnectionSource,
    bus: EventBus,
    store: any RememberedDeviceStore,
    activeStore: any ActiveConnectionStore,
    retry: RetryPolicy = RetryPolicy(),
    now: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
  ) {
    self.source = source
    self.bus = bus
    self.store = store
    self.activeStore = activeStore
    self.retry = retry
    self.now = now
  }

  /// Disconnects the device and forgets it. The system's pairing stays.
  public func forget(_ id: DeviceId) async {
    await loadRemembered()
    await disconnect(id)
    await bus.publish(DomainEvent(kind: .forgotten, deviceId: id))
    guard remembered.removeValue(forKey: id) != nil else { return }
    emit(id)
    await persist()
  }

  /// Continues the connections the app made and didn't end before it last stopped: each reconnects as after a drop
  /// (decision R1), before the app asks. Call once, when the app starts.
  public func restore() async {
    await loadRemembered()
    await watchDisconnections()
    await loadActive()
    for connection in active.values.sorted(by: { $0.id.rawValue < $1.id.rawValue }) where devices[connection.id] == nil {
      let options = ConnectOptions(
        remember: remembered[connection.id] != nil,
        reconnectTimeout: connection.reconnectTimeoutMs.map { .milliseconds($0) }
      )
      let id = connection.id
      let reconnection = Task { try await self.run(id, options, isReconnecting: true) }
      update(id) {
        $0.state = .reconnecting
        $0.attempt = reconnection
        $0.options = options
      }
    }
    // iOS hands back every link the app had, including those opened without autoReconnect and those the app ended
    // before this ran; nothing would report them, so they mustn't stay up.
    await source.cancelRestored(keeping: Set(devices.filter { $0.value.state != .disconnected }.keys))
  }

  /// Loads the saved connections once, before anything changes them; every caller waits for the same load, so a
  /// `disconnect()` at start can't be undone by it.
  private func loadActive() async {
    if loadingActive == nil {
      loadingActive = Task {
        let saved = await self.activeStore.load()
        await self.addActive(saved)
      }
    }
    await loadingActive?.value
  }

  private func addActive(_ saved: [ActiveConnection]) {
    for connection in saved where active[connection.id] == nil {
      active[connection.id] = connection
    }
  }

  /// Keeps `id` among the connections that continue at the next start, or drops it, in memory, together with the
  /// connection's state; `saveActive()` writes it once the change is published.
  private func markActive(_ id: DeviceId, _ connection: ActiveConnection?) {
    guard active[id] != connection else { return }
    active[id] = connection
    hasUnsavedActive = true
  }

  /// Saves the connections as they are, after the previous save, when they changed since.
  private func saveActive() async {
    guard hasUnsavedActive else { return }
    hasUnsavedActive = false
    let previous = savingActive
    let task = Task {
      await previous?.value
      await self.activeStore.save(await self.activeSnapshot())
    }
    savingActive = task
    await task.value
  }

  private static func activeConnection(_ id: DeviceId, _ options: ConnectOptions) -> ActiveConnection? {
    options.autoReconnect ? ActiveConnection(id: id, reconnectTimeoutMs: options.reconnectTimeout?.milliseconds) : nil
  }

  private func activeSnapshot() -> [ActiveConnection] {
    active.values.sorted { $0.id.rawValue < $1.id.rawValue }
  }

  /// Every known device's current connection, remembered devices included.
  public func connections() async -> [ConnectionChange] {
    await loadRemembered()
    return Set(devices.keys).union(remembered.keys).sorted { $0.rawValue < $1.rawValue }.compactMap(change(for:))
  }

  /// Saves the remembered devices as they are once the previous save has finished.
  private func persist() async {
    let previous = saving
    let task = Task {
      await previous?.value
      await self.store.save(Array(await self.rememberedSnapshot()))
    }
    saving = task
    await task.value
  }

  private func rememberedSnapshot() -> [RememberedDevice] {
    Array(remembered.values)
  }

  /// The remembered devices, most recently connected first.
  public func rememberedDevices() async -> [RememberedDevice] {
    await loadRemembered()
    return remembered.values.sorted { $0.lastConnectedAt > $1.lastConnectedAt }
  }

  private func loadRemembered() async {
    guard !hasLoaded else { return }
    hasLoaded = true
    for device in await store.load() where remembered[device.id] == nil {
      remembered[device.id] = device
    }
  }

  /// Remembers the device in memory; the caller reports the change, together with the connection's, and saves it.
  private func remember(_ id: DeviceId, name: String?, identity: DeviceIdentity?) {
    let known = remembered[id]?.identity ?? DeviceIdentity(name: name)
    remembered[id] = RememberedDevice(id: id, name: name, identity: known.updated(with: identity), lastConnectedAt: now())
  }

  /// The latest options apply to the connection from now on, as to one continued after a restart.
  private func apply(_ options: ConnectOptions, toConnected id: DeviceId) async {
    devices[id]?.options = options
    markActive(id, Self.activeConnection(id, options))
    await saveActive()
  }

  /// Connects and discovers the device's services; returns once it's ready. Returns at once when it's already
  /// connected, and shares the running attempt when one is under way, a reconnection included. Throws a `BleError`.
  public func connect(_ id: DeviceId, options: ConnectOptions = ConnectOptions()) async throws {
    // First, since the device has no entry until Bluetooth is ready, and a restore meanwhile would end its link.
    await source.keepRestored(id)
    await loadRemembered()
    await loadActive()
    await watchDisconnections()
    while let disconnecting = devices[id]?.disconnecting {
      await disconnecting.value
    }
    if let error = await source.readiness().error {
      throw error
    }
    if devices[id]?.state == .connected {
      return await apply(options, toConnected: id)
    }
    if let attempt = devices[id]?.attempt {
      return try await join(attempt, of: id, timeout: options.timeout)
    }
    let name = await source.name(of: id)
    if devices[id]?.state == .connected {
      return await apply(options, toConnected: id)
    }
    if let attempt = devices[id]?.attempt {
      return try await join(attempt, of: id, timeout: options.timeout)
    }
    let task = Task { try await self.run(id, options) }
    update(id) {
      $0.attempt = task
      $0.state = .connecting
      $0.name = name ?? $0.name
    }
    await bus.publish(DomainEvent(kind: .connecting, deviceId: id))
    _ = try await task.value
  }

  /// Waits for an attempt another caller started. A reconnection has no timeout of its own, so the caller's applies
  /// to its wait: it throws `timeout` and the reconnection goes on.
  private func join(_ attempt: Task<[GattService], any Error>, of id: DeviceId, timeout: Duration?) async throws {
    guard devices[id]?.state == .reconnecting, let timeout else {
      _ = try await attempt.value
      return
    }
    let key = UUID()
    let expired = BleError(
      code: .timeout,
      message: "The device is still reconnecting after \(timeout); Bonded keeps trying",
      deviceId: id,
      operation: "connect"
    )
    try await withCheckedThrowingContinuation { (caller: CheckedContinuation<Void, any Error>) in
      let timer = Task {
        try? await Task.sleep(for: timeout)
        self.finishJoin(key, .failure(expired))
      }
      joiners[key] = Joiner(id: id, caller: caller, timer: timer)
    }
  }

  private func finishJoin(_ key: UUID, _ result: Result<Void, any Error>) {
    guard let joiner = joiners.removeValue(forKey: key) else { return }
    joiner.timer.cancel()
    joiner.caller.resume(with: result)
  }

  /// The device's reconnection ended: every `connect()` waiting for it gets how.
  private func finishJoins(of id: DeviceId, _ result: Result<Void, any Error>) {
    for (key, joiner) in joiners where joiner.id == id {
      finishJoin(key, result)
    }
  }

  /// Disconnects the device and returns once it has. A connection attempt under way, a reconnection included, is
  /// cancelled, and whoever awaits it gets `cancelled`.
  public func disconnect(_ id: DeviceId) async {
    await loadActive()
    guard let entry = devices[id] else {
      // Not restored yet: it mustn't be, and iOS may already have handed its link back.
      markActive(id, nil)
      await saveActive()
      await source.disconnect(id)
      return
    }
    if let attempt = entry.attempt {
      devices[id]?.isCancelling = true
      attempt.cancel()
      _ = try? await attempt.value
      return
    }
    if let disconnecting = entry.disconnecting {
      await disconnecting.value
      return
    }
    guard entry.state == .connected else { return }
    update(id) { $0.state = .disconnecting }
    let task = Task { await self.finishDisconnect(id) }
    devices[id]?.disconnecting = task
    await task.value
  }

  private func finishDisconnect(_ id: DeviceId) async {
    await source.disconnect(id)
    update(id) {
      $0.state = .disconnected
      $0.lastDisconnect = Disconnect(reason: .requested)
      $0.services = []
      $0.disconnecting = nil
    }
    markActive(id, nil)
    await bus.publish(DomainEvent(kind: .disconnected, deviceId: id, detail: DisconnectReason.requested.rawValue))
    await saveActive()
  }

  /// The services discovered when the device connected. Throws `notConnected` while it isn't connected.
  public func services(of id: DeviceId) throws -> [GattService] {
    guard let entry = devices[id], entry.state == .connected else {
      throw BleError(code: .notConnected, message: "The device isn't connected", deviceId: id, operation: "getServices")
    }
    return entry.services
  }

  /// The services discovered when the device connected, with each characteristic's descriptors when asked; those
  /// are discovered then, the first time. Throws `notConnected` while the device isn't connected.
  public func services(of id: DeviceId, descriptors: Bool) async throws -> [GattService] {
    let services = try services(of: id)
    guard descriptors else { return services }
    return try await source.withDescriptors(services, of: id)
  }

  /// The devices connected to the phone by any app or by the system. Throws a `BleError` when Bluetooth is off or
  /// not permitted.
  public func systemConnected(services: [ServiceUuid]) async throws -> [SystemConnectedDevice] {
    if let error = await source.readiness().error { throw error }
    return try await source.systemConnected(services: services)
  }

  /// Every known device's current connection, remembered devices included, then every change, from the moment
  /// this returns.
  public func changes() async -> AsyncStream<ConnectionChange> {
    await loadRemembered()
    let (stream, continuation) = AsyncStream<ConnectionChange>.makeStream()
    let id = UUID()
    continuation.onTermination = { _ in
      Task { await self.removeObserver(id) }
    }
    observers[id] = continuation
    for deviceId in Set(devices.keys).union(remembered.keys).sorted(by: { $0.rawValue < $1.rawValue }) {
      if let change = change(for: deviceId) { continuation.yield(change) }
    }
    return stream
  }

  // MARK: - Attempts

  /// One connection, from the first attempt to connected or given up. With `isReconnecting`, it's a reconnection, after
  /// `drop` or at the app's start: it waits for the device without the connect timeout, and through Bluetooth being
  /// off or not permitted.
  private func run(
    _ id: DeviceId,
    _ options: ConnectOptions,
    isReconnecting: Bool = false,
    after drop: Disconnect? = nil
  ) async throws -> [GattService] {
    let started = ContinuousClock.now
    let limit = isReconnecting ? options.reconnectTimeout : options.timeout
    let expired = BleError(
      code: .timeout,
      message: isReconnecting ? "Stopped reconnecting after \(limit ?? .zero)" : "Couldn't connect within \(limit ?? .zero)",
      deviceId: id,
      operation: "connect"
    )
    if isReconnecting {
      // Published from here, in order, so diagnostics never show `reconnecting` after what ended it.
      if let drop { await publish(drop, of: id) }
      await bus.publish(DomainEvent(kind: .reconnecting, deviceId: id))
    }
    do {
      let isWaiting = isReconnecting || options.timeout == nil
      let pause = isReconnecting ? retry.pause(afterQuickDrops: devices[id]?.quickDrops ?? 0) : nil
      let services = try await withTimeout(limit, expired: expired) {
        if let pause { try await Task.sleep(for: pause) }
        return try await self.attempts(id, isWaiting: isWaiting, isReconnecting: isReconnecting)
      }
      let name = await source.name(of: id) ?? devices[id]?.name
      // No await from this check to `connected`: a `disconnect()` or `forget()` either comes before it, and the link
      // goes, or after it, and finds the device connected.
      if devices[id]?.isCancelling == true {
        // The failure path drops the link.
        throw CancellationError()
      }
      if options.remember {
        remember(id, name: name, identity: options.identity)
      }
      update(id) {
        $0.state = .connected
        $0.services = services
        $0.attempt = nil
        $0.name = name ?? $0.name
        $0.options = options
        $0.connectedAt = .now
      }
      finishJoins(of: id, .success(()))
      markActive(id, Self.activeConnection(id, options))
      // Published before the saves, so a drop during them can't put its events ahead of this one.
      let elapsed = ContinuousClock.now - started
      await bus.publish(DomainEvent(kind: .connected, deviceId: id, detail: "in \(elapsed.milliseconds) ms"))
      await saveActive()
      if options.remember {
        await persist()
      }
      await catchMissedDrop(id)
      return services
    } catch {
      // The attempt may have connected just as the time ran out or `disconnect()` cancelled it: nothing may hold
      // the device after either.
      if (error as? BleError) == expired || devices[id]?.isCancelling == true {
        await source.disconnect(id)
      }
      // Read after that wait, so a `disconnect()` during it counts.
      let isCancelled = devices[id]?.isCancelling == true
      let failure = isCancelled
        ? BleError(code: .cancelled, message: "The connection attempt was cancelled", deviceId: id, operation: "connect")
        : Self.bleError(error, id: id)
      let hasGivenUp = isReconnecting && failure == expired
      let disconnect: Disconnect =
        if isCancelled {
          Disconnect(reason: .requested)
        } else if hasGivenUp {
          // Reconnecting ran out of time: why the connection dropped is still the news.
          drop ?? Disconnect(reason: .failed, error: failure)
        } else {
          Disconnect(reason: .failed, error: failure)
        }
      update(id) {
        $0.state = .disconnected
        $0.attempt = nil
        $0.isCancelling = false
        $0.lastDisconnect = disconnect
      }
      finishJoins(of: id, .failure(failure))
      markActive(id, nil)
      await bus.publish(DomainEvent(
        kind: .disconnected,
        deviceId: id,
        detail: hasGivenUp ? "stopped reconnecting" : disconnect.reason.rawValue,
        errorCode: hasGivenUp ? .timeout : disconnect.error?.code,
        platformCode: hasGivenUp ? nil : disconnect.error?.platformCode
      ))
      await saveActive()
      throw failure
    }
  }

  /// With `isWaiting`, the caller waits for the device without a timeout, so Bluetooth going off doesn't fail
  /// the attempt: it waits for Bluetooth to come back and tries again. With `isReconnecting`, it also waits while
  /// the permission is revoked, and tries again after every failure that trying again can help.
  private func attempts(_ id: DeviceId, isWaiting: Bool, isReconnecting: Bool = false) async throws -> [GattService] {
    var attempt = 1
    while true {
      do {
        devices[id]?.missedDrop = nil
        return try await source.attempt(id, mode: retry.mode(forAttempt: attempt))
      } catch let error as BleError where isWaiting && (error.code == .bluetoothOff || (isReconnecting && error.code == .unauthorized)) {
        while await source.readiness() != .ready {
          try await Task.sleep(for: .seconds(1))
        }
      } catch let error as BleError where source.isTransient(error) || (isReconnecting && retry.canReconnect(after: error)) {
        try Task.checkCancellation()
        attempt += 1
        await bus.publish(DomainEvent(
          kind: .connectionRetried,
          deviceId: id,
          detail: "attempt \(attempt)",
          errorCode: error.code,
          platformCode: error.platformCode
        ))
        try await Task.sleep(for: retry.backoff(beforeAttempt: attempt))
      }
    }
  }

  private nonisolated func withTimeout<Result: Sendable>(
    _ timeout: Duration?,
    expired: BleError,
    _ operation: @escaping @Sendable () async throws -> Result
  ) async throws -> Result {
    guard let timeout else { return try await operation() }
    return try await withThrowingTaskGroup(of: Result.self) { group in
      group.addTask { try await operation() }
      group.addTask {
        try await Task.sleep(for: timeout)
        throw expired
      }
      defer { group.cancelAll() }
      guard let result = try await group.next() else { throw CancellationError() }
      return result
    }
  }

  private static func bleError(_ error: any Error, id: DeviceId) -> BleError {
    if let error = error as? BleError { return error }
    if error is CancellationError {
      return BleError(code: .cancelled, message: "The connection attempt was cancelled", deviceId: id, operation: "connect")
    }
    return BleError(code: .unknown, message: String(describing: error), deviceId: id, operation: "connect")
  }

  // MARK: - Disconnections the app didn't ask for

  private func watchDisconnections() async {
    guard !isWatching else { return }
    isWatching = true
    let disconnections = await source.disconnections()
    Task { [weak self] in
      for await disconnection in disconnections {
        await self?.handle(disconnection)
      }
    }
  }

  private func handle(_ disconnection: PlatformDisconnect) async {
    // During an attempt the attempt itself fails; during `disconnect()` the reason is `requested`.
    let id = disconnection.id
    let drop = disconnection.disconnect
    guard let entry = devices[id] else { return }
    guard entry.state == .connected else {
      if entry.attempt != nil { devices[id]?.missedDrop = drop }
      return
    }
    let options = entry.options.flatMap { $0.autoReconnect && retry.canReconnect(after: drop.error) ? $0 : nil }
    // The reconnection is in place before anything is awaited, so a `disconnect()` right after the drop finds it.
    let reconnection = options.map { options in Task { try await self.run(id, options, isReconnecting: true, after: drop) } }
    let isQuick = entry.connectedAt.map { ContinuousClock.now - $0 < RetryPolicy.quickDrop } ?? false
    update(id) {
      $0.state = reconnection == nil ? .disconnected : .reconnecting
      $0.lastDisconnect = drop
      $0.services = []
      $0.attempt = reconnection
      $0.quickDrops = isQuick ? $0.quickDrops + 1 : 0
    }
    if reconnection == nil {
      markActive(id, nil)
      await publish(drop, of: id)
      await saveActive()
    }
  }

  private func publish(_ drop: Disconnect, of id: DeviceId) async {
    await bus.publish(DomainEvent(
      kind: .disconnected,
      deviceId: id,
      detail: drop.reason.rawValue,
      errorCode: drop.error?.code,
      platformCode: drop.error?.platformCode
    ))
  }

  /// A drop that arrived while the attempt was finishing was ignored, as drops during attempts are. If the link is
  /// gone although the device counts as connected, that happened: it's handled as the drop it was, with its own
  /// reason when the drop was seen.
  private func catchMissedDrop(_ id: DeviceId) async {
    guard await !source.isConnected(id), devices[id]?.state == .connected else { return }
    let error = BleError(code: .disconnected, message: "The connection dropped as it was established", deviceId: id)
    let drop = devices[id]?.missedDrop ?? Disconnect(reason: .failed, error: error)
    devices[id]?.missedDrop = nil
    await handle(PlatformDisconnect(id: id, disconnect: drop))
  }

  // MARK: - State

  private func update(_ id: DeviceId, _ change: (inout Entry) -> Void) {
    var entry = devices[id] ?? Entry()
    let before = (entry.state, entry.lastDisconnect, entry.name)
    change(&entry)
    devices[id] = entry
    if before != (entry.state, entry.lastDisconnect, entry.name) {
      emit(id)
    }
  }

  private func emit(_ id: DeviceId) {
    let snapshot = change(for: id)
      ?? ConnectionChange(id: id, name: nil, state: .disconnected, lastDisconnect: nil)
    observers.values.forEach { $0.yield(snapshot) }
  }

  private func change(for id: DeviceId) -> ConnectionChange? {
    let saved = remembered[id]
    guard let entry = devices[id] else {
      return saved.map { ConnectionChange(id: id, name: $0.name, state: .disconnected, lastDisconnect: nil, remembered: $0) }
    }
    return ConnectionChange(id: id, name: entry.name ?? saved?.name, state: entry.state, lastDisconnect: entry.lastDisconnect, remembered: saved)
  }

  private func removeObserver(_ id: UUID) {
    observers[id] = nil
  }
}

private extension Duration {
  var milliseconds: Int64 {
    components.seconds * 1000 + components.attoseconds / 1_000_000_000_000_000
  }
}
