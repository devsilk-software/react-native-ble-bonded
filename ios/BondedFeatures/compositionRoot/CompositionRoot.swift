import Foundation

/// Creates the shared Bluetooth client, the event bus and the adapters, and builds each use case with them.
/// The Nitro controllers get their use cases from here.
public final class CompositionRoot: Sendable {
  public static let shared = CompositionRoot()

  public let getAdapterState: GetAdapterState
  public let observeAdapterState: ObserveAdapterState
  public let requestBluetoothOn: RequestBluetoothOn
  public let getPermissionStatus: GetPermissionStatus
  public let requestPermission: RequestPermission
  public let observePermission: ObservePermission
  public let getDiagnostics: GetDiagnostics
  public let clearDiagnostics: ClearDiagnostics
  public let observeDiagnostics: ObserveDiagnostics
  public let startScan: StartScan
  public let stopScan: StopScan
  public let connect: Connect
  public let disconnect: DisconnectDevice
  public let getServices: GetServices
  public let observeConnections: ObserveConnections
  public let forgetDevice: ForgetDevice
  public let getSystemConnectedDevices: GetSystemConnectedDevices
  public let readCharacteristic: ReadCharacteristic
  public let writeCharacteristic: WriteCharacteristic
  public let writeChunked: WriteChunked
  public let getMaxWriteLength: GetMaxWriteLength
  public let readRssi: ReadRssi
  public let readDescriptor: ReadDescriptor
  public let writeDescriptor: WriteDescriptor
  public let subscribe: Subscribe
  public let unsubscribe: Unsubscribe
  public let detach: Detach
  public let createBond: CreateBond

  private let central: BluetoothCentral
  private let activity: AppLifecycle
  private let subscriptionsRestored: Task<Void, Never>
  private let configure: ConfigureDiagnostics
  private let publishers: EventPublishers
  private let transitions = Transitions()

  private init() {
    let activity = AppLifecycle()
    self.activity = activity
    let central = BluetoothCentral(
      restoreIdentifier: BluetoothCentral.restoreIdentifier(infoDictionary: Bundle.main.infoDictionary),
      activity: activity
    )
    self.central = central
    let bus = EventBus()

    let adapterStateSource = CoreBluetoothAdapterStateSource(central: central)
    getAdapterState = GetAdapterState(source: adapterStateSource)
    observeAdapterState = ObserveAdapterState(source: adapterStateSource)
    requestBluetoothOn = RequestBluetoothOn(source: adapterStateSource)

    let permissionSource = CoreBluetoothPermissionSource(central: central)
    getPermissionStatus = GetPermissionStatus(source: permissionSource)
    requestPermission = RequestPermission(source: permissionSource)
    observePermission = ObservePermission(source: permissionSource)

    let recorder = DiagnosticsRecorder(
      bus: bus,
      store: FileDiagnosticsStore(),
      environment: SystemDiagnosticsEnvironment(activity: activity)
    )
    configure = ConfigureDiagnostics(recorder: recorder)
    getDiagnostics = GetDiagnostics(recorder: recorder)
    clearDiagnostics = ClearDiagnostics(recorder: recorder)
    observeDiagnostics = ObserveDiagnostics(recorder: recorder)

    let scanner = ScanCoordinator(
      source: CoreBluetoothScanSource(central: central),
      environment: SystemScanEnvironment(activity: activity),
      bus: bus
    )
    startScan = StartScan(coordinator: scanner)
    stopScan = StopScan(coordinator: scanner)

    let connections = ConnectionCoordinator(
      source: CoreBluetoothConnectionSource(central: central),
      bus: bus,
      store: UserDefaultsRememberedDeviceStore(),
      activeStore: UserDefaultsActiveConnectionStore()
    )
    connect = Connect(coordinator: connections)
    disconnect = DisconnectDevice(coordinator: connections)
    getServices = GetServices(coordinator: connections)
    observeConnections = ObserveConnections(coordinator: connections)
    forgetDevice = ForgetDevice(coordinator: connections)
    getSystemConnectedDevices = GetSystemConnectedDevices(coordinator: connections)

    let characteristics = CoreBluetoothCharacteristicSource(central: central)
    readCharacteristic = ReadCharacteristic(source: characteristics, bus: bus)
    writeCharacteristic = WriteCharacteristic(source: characteristics, bus: bus)
    writeChunked = WriteChunked(source: characteristics, bus: bus)
    getMaxWriteLength = GetMaxWriteLength(source: characteristics)
    readRssi = ReadRssi(source: characteristics)
    readDescriptor = ReadDescriptor(source: characteristics, bus: bus)
    writeDescriptor = WriteDescriptor(source: characteristics, bus: bus)
    let subscriptions = SubscriptionRegistry(source: characteristics, bus: bus, store: UserDefaultsSubscriptionStore())
    subscribe = Subscribe(registry: subscriptions)
    unsubscribe = Unsubscribe(registry: subscriptions)
    detach = Detach(registry: subscriptions)

    createBond = CreateBond(source: CoreBluetoothBondSource(central: central), bus: bus)

    // What the app left connected and subscribed when it last stopped continues now, before JavaScript asks: the
    // subscriptions first, so they're there to switch back on when each device connects, and to take the values a
    // restored link delivers as soon as Core Bluetooth starts.
    let subscriptionsRestored = Task { await subscriptions.restore() }
    self.subscriptionsRestored = subscriptionsRestored
    Task {
      await subscriptionsRestored.value
      await connections.restore()
    }

    publishers = EventPublishers(
      adapterState: PublishAdapterStateEvents(observe: observeAdapterState, bus: bus),
      permission: PublishPermissionEvents(observe: observePermission, bus: bus)
    )
  }

  /// Starts Bonded when the app loads it: creating the root restores what the app left connected and subscribed, and
  /// with background connections declared, Core Bluetooth starts once the subscriptions are back to hand back the
  /// connections iOS kept, as long as the user has allowed Bluetooth, so this never prompts. Calling it again does
  /// nothing. `isInBackground` says where the app is now: the package can't ask the system itself.
  public func start(isInBackground: @escaping @Sendable () async -> Bool) {
    let central = self.central
    let subscriptionsRestored = self.subscriptionsRestored
    let activity = self.activity
    Task {
      await activity.start(isInBackground: await isInBackground())
    }
    Task {
      await subscriptionsRestored.value
      await central.activateForRestoring()
    }
  }

  /// Turns diagnostics on or off. While on, Bonded observes the features natively, even without a JavaScript
  /// listener, so the record is complete; while off, nothing observes for diagnostics.
  /// Calls are applied one after another, in the order they arrive, so the recorder and the publishers always
  /// end in the same state.
  public func configureDiagnostics(enabled: Bool?, capacity: Int?, gatt: Bool? = nil) async {
    let configure = self.configure
    let publishers = self.publishers
    await transitions.run {
      await configure(enabled: enabled, capacity: capacity, gatt: gatt)
      if let enabled {
        await publishers.setRunning(enabled)
      }
    }
  }
}

/// Runs operations one after another, each to completion, in the order they were asked for.
private actor Transitions {
  private var last: Task<Void, Never>?

  func run(_ operation: @escaping @Sendable () async -> Void) async {
    let previous = last
    let task = Task {
      await previous?.value
      await operation()
    }
    last = task
    await task.value
  }
}

/// The features' event publishers, running only while something records their events.
private actor EventPublishers {
  private let adapterState: PublishAdapterStateEvents
  private let permission: PublishPermissionEvents
  private var tasks: [Task<Void, Never>] = []

  init(adapterState: PublishAdapterStateEvents, permission: PublishPermissionEvents) {
    self.adapterState = adapterState
    self.permission = permission
  }

  func setRunning(_ isRunning: Bool) {
    if isRunning, tasks.isEmpty {
      let adapterState = self.adapterState
      let permission = self.permission
      tasks = [Task { await adapterState() }, Task { await permission() }]
    } else if !isRunning {
      tasks.forEach { $0.cancel() }
      tasks.removeAll()
    }
  }
}
