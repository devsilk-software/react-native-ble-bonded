package com.margelo.nitro.blebonded.compositionRoot

import com.margelo.nitro.blebonded.features.background.adapters.androidConnectionService.AndroidConnectionService
import com.margelo.nitro.blebonded.features.background.adapters.systemBackgroundEnvironment.SystemBackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.services.KeepAlive
import com.margelo.nitro.blebonded.features.bonding.adapters.androidBondSource.AndroidBondSource
import com.margelo.nitro.blebonded.features.bonding.application.useCases.createBond.CreateBond
import com.margelo.nitro.blebonded.features.bonding.application.useCases.getBondState.GetBondState
import com.margelo.nitro.blebonded.features.bonding.application.useCases.observeBondState.ObserveBondState
import com.margelo.nitro.blebonded.features.bonding.application.useCases.removeBond.RemoveBond
import android.content.Context
import com.margelo.nitro.blebonded.features.bluetoothState.adapters.androidAdapterStateSource.AndroidAdapterStateSource
import com.margelo.nitro.blebonded.features.bluetoothState.application.useCases.getAdapterState.GetAdapterState
import com.margelo.nitro.blebonded.features.bluetoothState.application.useCases.observeAdapterState.ObserveAdapterState
import com.margelo.nitro.blebonded.features.bluetoothState.application.useCases.publishAdapterStateEvents.PublishAdapterStateEvents
import com.margelo.nitro.blebonded.features.bluetoothState.application.useCases.requestBluetoothOn.RequestBluetoothOn
import com.margelo.nitro.blebonded.features.companion.adapters.androidCompanionSource.AndroidCompanionSource
import com.margelo.nitro.blebonded.features.companion.application.services.DisassociateForgotten
import com.margelo.nitro.blebonded.features.companion.application.useCases.associate.Associate
import com.margelo.nitro.blebonded.features.companion.application.useCases.disassociate.Disassociate
import com.margelo.nitro.blebonded.features.companion.application.useCases.checkAssociation.CheckAssociation
import com.margelo.nitro.blebonded.features.connection.adapters.androidConnectionSource.AndroidConnectionSource
import com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesAndroidDefaultsStore.SharedPreferencesAndroidDefaultsStore
import com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesRememberedDeviceStore.SharedPreferencesRememberedDeviceStore
import com.margelo.nitro.blebonded.features.connection.application.services.ConnectionCoordinator
import com.margelo.nitro.blebonded.features.connection.application.useCases.configureConnections.ConfigureConnections
import com.margelo.nitro.blebonded.features.connection.application.useCases.connect.Connect
import com.margelo.nitro.blebonded.features.connection.application.useCases.disconnectDevice.DisconnectDevice
import com.margelo.nitro.blebonded.features.connection.application.useCases.forgetDevice.ForgetDevice
import com.margelo.nitro.blebonded.features.connection.application.useCases.requestConnectionPriority.RequestConnectionPriority
import com.margelo.nitro.blebonded.features.connection.application.useCases.getServices.GetServices
import com.margelo.nitro.blebonded.features.connection.application.useCases.getSystemConnectedDevices.GetSystemConnectedDevices
import com.margelo.nitro.blebonded.features.connection.application.useCases.observeConnections.ObserveConnections
import com.margelo.nitro.blebonded.features.connection.adapters.sharedPreferencesActiveConnectionStore.SharedPreferencesActiveConnectionStore
import com.margelo.nitro.blebonded.features.diagnostics.adapters.fileDiagnosticsStore.FileDiagnosticsStore
import com.margelo.nitro.blebonded.features.gatt.adapters.androidCharacteristicSource.AndroidCharacteristicSource
import com.margelo.nitro.blebonded.features.gatt.application.services.SubscriptionRegistry
import com.margelo.nitro.blebonded.features.gatt.application.useCases.detach.Detach
import com.margelo.nitro.blebonded.features.gatt.application.useCases.readCharacteristic.ReadCharacteristic
import com.margelo.nitro.blebonded.features.gatt.application.useCases.subscribe.Subscribe
import com.margelo.nitro.blebonded.features.gatt.application.useCases.unsubscribe.Unsubscribe
import com.margelo.nitro.blebonded.features.gatt.application.useCases.writeCharacteristic.WriteCharacteristic
import com.margelo.nitro.blebonded.features.gatt.application.useCases.writeChunked.WriteChunked
import com.margelo.nitro.blebonded.features.gatt.application.useCases.getMaxWriteLength.GetMaxWriteLength
import com.margelo.nitro.blebonded.features.gatt.application.useCases.readRssi.ReadRssi
import com.margelo.nitro.blebonded.features.gatt.application.useCases.readDescriptor.ReadDescriptor
import com.margelo.nitro.blebonded.features.gatt.application.useCases.writeDescriptor.WriteDescriptor
import com.margelo.nitro.blebonded.features.gatt.adapters.sharedPreferencesSubscriptionStore.SharedPreferencesSubscriptionStore
import com.margelo.nitro.blebonded.features.diagnostics.adapters.systemDiagnosticsEnvironment.SystemDiagnosticsEnvironment
import com.margelo.nitro.blebonded.features.diagnostics.application.services.DiagnosticsRecorder
import com.margelo.nitro.blebonded.features.diagnostics.application.useCases.clearDiagnostics.ClearDiagnostics
import com.margelo.nitro.blebonded.features.diagnostics.application.useCases.configureDiagnostics.ConfigureDiagnostics
import com.margelo.nitro.blebonded.features.diagnostics.application.useCases.getDiagnostics.GetDiagnostics
import com.margelo.nitro.blebonded.features.diagnostics.application.useCases.observeDiagnostics.ObserveDiagnostics
import com.margelo.nitro.blebonded.features.permissions.adapters.androidPermissionSource.AndroidPermissionSource
import com.margelo.nitro.blebonded.features.permissions.application.useCases.getPermissionStatus.GetPermissionStatus
import com.margelo.nitro.blebonded.features.permissions.application.useCases.observePermission.ObservePermission
import com.margelo.nitro.blebonded.features.permissions.application.useCases.publishPermissionEvents.PublishPermissionEvents
import com.margelo.nitro.blebonded.features.permissions.application.useCases.requestPermission.RequestPermission
import com.margelo.nitro.blebonded.features.scanning.adapters.androidScanSource.AndroidScanSource
import com.margelo.nitro.blebonded.features.scanning.adapters.systemScanEnvironment.SystemScanEnvironment
import com.margelo.nitro.blebonded.features.scanning.application.services.ScanCoordinator
import com.margelo.nitro.blebonded.features.scanning.application.useCases.startScan.StartScan
import com.margelo.nitro.blebonded.features.scanning.application.useCases.stopScan.StopScan
import com.margelo.nitro.blebonded.infrastructure.companion.CompanionPrompt
import com.margelo.nitro.blebonded.infrastructure.bluetooth.BluetoothEnablePrompt
import com.margelo.nitro.blebonded.infrastructure.bluetooth.BluetoothRadio
import com.margelo.nitro.blebonded.infrastructure.bluetooth.GattClients
import com.margelo.nitro.blebonded.infrastructure.lifecycle.AppForeground
import com.margelo.nitro.blebonded.infrastructure.permissions.PermissionPrompt
import com.margelo.nitro.blebonded.infrastructure.permissions.PermissionStore
import com.margelo.nitro.blebonded.shared.application.EventBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Creates the shared Bluetooth client, the event bus and the adapters, and builds each use case with them. The Nitro
 * controllers get their use cases from here, passing the application context and the system dialogs,
 * which only the Nitro module can show, on first use.
 */
class CompositionRoot private constructor(
  context: Context,
  prompt: PermissionPrompt,
  enablePrompt: BluetoothEnablePrompt,
  companionPrompt: CompanionPrompt,
) {
  private val radio = BluetoothRadio(context.applicationContext)
  private val foreground = AppForeground(context)

  private val adapterStateSource = AndroidAdapterStateSource(radio, foreground, enablePrompt)
  val getAdapterState = GetAdapterState(adapterStateSource)
  val observeAdapterState = ObserveAdapterState(adapterStateSource)
  val requestBluetoothOn = RequestBluetoothOn(adapterStateSource)

  private val permissionSource = AndroidPermissionSource(radio, PermissionStore(context), prompt, foreground)
  val getPermissionStatus = GetPermissionStatus(permissionSource)
  val requestPermission = RequestPermission(permissionSource)
  val observePermission = ObservePermission(permissionSource)

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val bus = EventBus()
  private val recorder =
    DiagnosticsRecorder(bus, FileDiagnosticsStore(context), SystemDiagnosticsEnvironment(foreground), scope)
  private val configure = ConfigureDiagnostics(recorder)
  val getDiagnostics = GetDiagnostics(recorder)
  val clearDiagnostics = ClearDiagnostics(recorder)
  val observeDiagnostics = ObserveDiagnostics(recorder)

  private val scanner = ScanCoordinator(AndroidScanSource(radio), SystemScanEnvironment(foreground), bus, scope)
  val startScan = StartScan(scanner)
  val stopScan = StopScan(scanner)

  private val gattClients = GattClients()
  private val connections =
    ConnectionCoordinator(
      AndroidConnectionSource(context.applicationContext, radio, gattClients),
      bus,
      scope,
      SharedPreferencesRememberedDeviceStore(context),
      SharedPreferencesActiveConnectionStore(context),
      SharedPreferencesAndroidDefaultsStore(context),
      elapsedNanos = android.os.SystemClock::elapsedRealtimeNanos,
    )
  val connect = Connect(connections)
  val disconnect = DisconnectDevice(connections)
  val getServices = GetServices(connections)
  val observeConnections = ObserveConnections(connections)
  val configureConnections = ConfigureConnections(connections)
  val forgetDevice = ForgetDevice(connections)
  val requestConnectionPriority = RequestConnectionPriority(connections)
  val getSystemConnectedDevices = GetSystemConnectedDevices(connections)

  private val characteristics = AndroidCharacteristicSource(gattClients)
  val readCharacteristic = ReadCharacteristic(characteristics, bus)
  val writeCharacteristic = WriteCharacteristic(characteristics, bus)
  val writeChunked = WriteChunked(characteristics, bus)
  val getMaxWriteLength = GetMaxWriteLength(characteristics)
  val readRssi = ReadRssi(characteristics)
  val readDescriptor = ReadDescriptor(characteristics, bus)
  val writeDescriptor = WriteDescriptor(characteristics, bus)
  private val subscriptions = SubscriptionRegistry(characteristics, bus, scope, SharedPreferencesSubscriptionStore(context))
  val subscribe = Subscribe(subscriptions)
  val unsubscribe = Unsubscribe(subscriptions)
  val detach = Detach(subscriptions)

  private val bonds = AndroidBondSource(radio, gattClients)
  val createBond = CreateBond(bonds, bus)
  val getBondState = GetBondState(bonds)
  val removeBond = RemoveBond(bonds, bus)

  private val companions = AndroidCompanionSource(context, companionPrompt)
  val associate = Associate(companions)
  val disassociate = Disassociate(companions)
  val checkAssociation = CheckAssociation(companions)
  val observeBondState = ObserveBondState(bonds)

  private val publishAdapterStateEvents = PublishAdapterStateEvents(observeAdapterState, bus)
  private val publishPermissionEvents = PublishPermissionEvents(observePermission, bus)
  private val transitions = Mutex()
  private var publishers: List<Job> = emptyList()

  init {
    // Before anything connects, so it sees every connection the restore brings back.
    KeepAlive(AndroidConnectionService(context), SystemBackgroundEnvironment(foreground), bus, scope).start()
    DisassociateForgotten(disassociate, bus, scope).start()
    // Subscriptions first, so the restored connections find them loaded (decision A12).
    scope.launch {
      subscriptions.restore()
      connections.restore()
    }
  }

  /**
   * Turns diagnostics on or off. While on, Bonded observes the features natively, even without a JavaScript
   * listener, so the record is complete; while off, nothing observes for diagnostics. Calls are applied one
   * after another, so the recorder and the publishers always end in the same state.
   */
  suspend fun configureDiagnostics(enabled: Boolean?, capacity: Int?, gatt: Boolean? = null) =
    transitions.withLock {
      configure(enabled, capacity, gatt)
      if (enabled == null) return@withLock
      if (enabled && publishers.isEmpty()) {
        publishers = listOf(scope.launch { publishAdapterStateEvents() }, scope.launch { publishPermissionEvents() })
      } else if (!enabled) {
        publishers.forEach { it.cancel() }
        publishers = emptyList()
      }
    }

  companion object {
    @Volatile private var instance: CompositionRoot? = null

    fun get(context: Context, prompt: PermissionPrompt, enablePrompt: BluetoothEnablePrompt, companionPrompt: CompanionPrompt): CompositionRoot =
      instance ?: synchronized(this) {
        instance ?: CompositionRoot(context, prompt, enablePrompt, companionPrompt).also { instance = it }
      }
  }
}
