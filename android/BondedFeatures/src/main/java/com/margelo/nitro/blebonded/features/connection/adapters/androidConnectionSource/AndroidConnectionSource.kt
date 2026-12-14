package com.margelo.nitro.blebonded.features.connection.adapters.androidConnectionSource

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.content.Context
import com.margelo.nitro.blebonded.features.connection.application.interfaces.ConnectionSource
import com.margelo.nitro.blebonded.features.connection.application.interfaces.PlatformDisconnect
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOptions
import com.margelo.nitro.blebonded.shared.domain.CharacteristicProperty
import com.margelo.nitro.blebonded.features.connection.domain.ConnectMode
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionPriority
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionReadiness
import com.margelo.nitro.blebonded.features.connection.domain.Disconnect
import com.margelo.nitro.blebonded.features.connection.domain.GattCharacteristic
import com.margelo.nitro.blebonded.features.connection.domain.GattService
import com.margelo.nitro.blebonded.features.connection.domain.ServiceCacheRefresh
import com.margelo.nitro.blebonded.features.connection.domain.SetupStep
import com.margelo.nitro.blebonded.features.connection.domain.SystemConnectedDevice
import com.margelo.nitro.blebonded.features.connection.domain.disconnectReason
import com.margelo.nitro.blebonded.features.connection.domain.isBondRemoved
import com.margelo.nitro.blebonded.features.connection.domain.isTransientStatus
import com.margelo.nitro.blebonded.features.connection.domain.setupSteps
import com.margelo.nitro.blebonded.infrastructure.bluetooth.BluetoothRadio
import com.margelo.nitro.blebonded.infrastructure.bluetooth.GattClients
import com.margelo.nitro.blebonded.infrastructure.bluetooth.GattConnection
import com.margelo.nitro.blebonded.infrastructure.bluetooth.GattStatusException
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.CharacteristicUuid
import com.margelo.nitro.blebonded.shared.domain.DescriptorUuid
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.ServiceUuid
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Answers [ConnectionSource] with Android's GATT client, through the shared Bluetooth client, and applies the
 * connection workarounds: closing the client on every exit, waiting for pairing, pausing before discovery on
 * bonded devices, high priority during setup, and refreshing the service cache.
 */
class AndroidConnectionSource(
  private val context: Context,
  private val radio: BluetoothRadio,
  private val connections: GattClients,
) : ConnectionSource {
  private val drops = MutableSharedFlow<PlatformDisconnect>(extraBufferCapacity = 16)

  /**
   * Devices seen bonded since the app last asked to disconnect them. Kept across the attempts of a reconnection:
   * Android drops a bond the device removed some time after the link fails, and asking only then finds no bond and
   * no sign there ever was one.
   */
  private val bonded: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

  override fun readiness(): ConnectionReadiness {
    val state = radio.radioState()
    return when {
      !radio.hasLowEnergy() || state == null -> ConnectionReadiness.UNSUPPORTED
      !radio.mayConnect() -> ConnectionReadiness.UNAUTHORIZED
      state != BluetoothAdapter.STATE_ON -> ConnectionReadiness.BLUETOOTH_OFF
      else -> ConnectionReadiness.READY
    }
  }

  override suspend fun attempt(
    id: DeviceId,
    mode: ConnectMode,
    options: AndroidConnectionOptions,
    priority: ConnectionPriority?,
  ): List<GattService> {
    val device =
      radio.remoteDevice(id.rawValue)
        ?: throw BleError(BleError.Code.DEVICE_NOT_FOUND, "Not a Bluetooth address: ${id.rawValue}", deviceId = id, operation = "connect")
    if (radio.radioState() != BluetoothAdapter.STATE_ON) throw bluetoothOff(id)
    connections.remove(id.rawValue)?.close()
    if (isBonded(device)) bonded.add(id.rawValue)
    lateinit var connection: GattConnection
    connection = GattConnection(context, device, connections::notify) { status -> dropped(id, connection, status, options) }
    connections[id.rawValue] = connection
    try {
      val services = whileBluetoothOn(id) { setUp(connection, device, mode, options, priority) }
      // The device may have paired during setup, or connected without the bond it had.
      if (isBonded(device)) bonded.add(id.rawValue) else bonded.remove(id.rawValue)
      return services
    } catch (failure: GattStatusException) {
      connections.remove(id.rawValue, connection)
      connection.close()
      // With Bluetooth off Android reports no bonds at all, which says nothing about this one.
      if (radio.radioState() != BluetoothAdapter.STATE_ON) throw bluetoothOff(id)
      if (isBondRemoved(wasBonded = id.rawValue in bonded, isBonded = isBonded(device))) throw bondRemoved(id, failure.status)
      throw BleError(BleError.Code.CONNECTION_FAILED, "Couldn't connect (GATT status ${failure.status})", failure.status, id, "connect")
    } catch (failure: SecurityException) {
      connections.remove(id.rawValue, connection)
      connection.close()
      throw BleError(BleError.Code.UNAUTHORIZED, "Bluetooth permission is not granted", deviceId = id, operation = "connect")
    } catch (failure: Throwable) {
      connections.remove(id.rawValue, connection)
      connection.close()
      throw failure
    }
  }

  /** Runs [block], failing with `bluetoothOff` as soon as Bluetooth leaves the on state, which ends any GATT work. */
  private suspend fun <T> whileBluetoothOn(id: DeviceId, block: suspend () -> T): T =
    coroutineScope {
      val off = async { radio.radioStateChanges().first { it != BluetoothAdapter.STATE_ON } }
      val work = async { block() }
      select {
        work.onAwait { result ->
          off.cancel()
          result
        }
        off.onAwait {
          work.cancel()
          throw bluetoothOff(id)
        }
      }
    }

  /** Whether Android holds a bond with the device; false without the permission to ask. */
  private fun isBonded(device: BluetoothDevice): Boolean = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

  override fun isConnected(id: DeviceId): Boolean = connections[id.rawValue]?.isReady == true

  private fun bondRemoved(id: DeviceId, status: Int): BleError {
    bonded.remove(id.rawValue)
    return BleError(
      BleError.Code.PAIRING_REQUIRED,
      "The device and the phone no longer share a bond (GATT status $status). Remove the bond, then pair again.",
      status,
      id,
      "connect",
    )
  }

  private fun bluetoothOff(id: DeviceId) = BleError(BleError.Code.BLUETOOTH_OFF, "Bluetooth is off", deviceId = id, operation = "connect")

  private suspend fun setUp(
    connection: GattConnection,
    device: BluetoothDevice,
    mode: ConnectMode,
    options: AndroidConnectionOptions,
    priority: ConnectionPriority?,
  ): List<GattService> {
    run {
      connection.connect(autoConnect = mode == ConnectMode.WAITING)
      val isBonding = device.bondState == BluetoothDevice.BOND_BONDING
      val isBonded = device.bondState == BluetoothDevice.BOND_BONDED
      var services: List<BluetoothGattService> = emptyList()
      for (step in setupSteps(options, isBonded, isBonding, priority)) {
        when (step) {
          is SetupStep.Priority -> connection.requestPriority(androidPriority(step.priority))
          is SetupStep.RequestMtu -> connection.requestMtu(step.size)
          SetupStep.WaitForBonding -> connection.awaitBondingFinished(BONDING_TIMEOUT_MS)
          is SetupStep.Pause -> delay(step.ms)
          SetupStep.RefreshServiceCache -> connection.refreshServiceCache()
          SetupStep.DiscoverServices -> services = discover(connection, options)
        }
      }
      return services.map(::service)
    }
  }

  /** Discovers services; when that fails and the workarounds allow it, refreshes Android's cache and tries once more. */
  private suspend fun discover(connection: GattConnection, options: AndroidConnectionOptions): List<BluetoothGattService> =
    try {
      connection.discoverServices()
    } catch (failure: GattStatusException) {
      if (options.refreshServiceCache != ServiceCacheRefresh.ON_FAILURE || !connection.refreshServiceCache()) throw failure
      connection.discoverServices()
    }

  override fun requestPriority(id: DeviceId, priority: ConnectionPriority): Boolean =
    try {
      val connection =
        connections[id.rawValue]?.takeIf { it.isReady }
          ?: throw BleError(BleError.Code.NOT_CONNECTED, "The device isn't connected", deviceId = id, operation = "requestConnectionPriority")
      connection.requestPriority(androidPriority(priority))
    } catch (failure: SecurityException) {
      throw BleError(BleError.Code.UNAUTHORIZED, "Bluetooth permission is not granted", deviceId = id, operation = "requestConnectionPriority")
    }

  private fun androidPriority(priority: ConnectionPriority): Int =
    when (priority) {
      ConnectionPriority.HIGH -> BluetoothGatt.CONNECTION_PRIORITY_HIGH
      ConnectionPriority.BALANCED -> BluetoothGatt.CONNECTION_PRIORITY_BALANCED
      ConnectionPriority.LOW_POWER -> BluetoothGatt.CONNECTION_PRIORITY_LOW_POWER
    }

  override suspend fun disconnect(id: DeviceId) {
    // The app asked, so what comes next is a new connection: whether the device is bonded is asked afresh then.
    bonded.remove(id.rawValue)
    connections.remove(id.rawValue)?.disconnect()
  }

  override fun disconnections(): Flow<PlatformDisconnect> = drops

  override fun isTransient(error: BleError, options: AndroidConnectionOptions): Boolean =
    options.retryTransientErrors && error.code == BleError.Code.CONNECTION_FAILED && error.platformCode?.let(::isTransientStatus) == true

  /** Android discovers descriptors with the services, so they're read from the connection, with no request. */
  override suspend fun withDescriptors(services: List<GattService>, id: DeviceId): List<GattService> {
    val connection =
      connections[id.rawValue]?.takeIf { it.isReady }
        ?: throw BleError(BleError.Code.NOT_CONNECTED, "The device isn't connected", deviceId = id, operation = "getServices")
    return services.map { service ->
      service.copy(
        characteristics =
          service.characteristics.map { characteristic ->
            val found = connection.characteristic(service.uuid.rawValue, characteristic.uuid.rawValue)?.descriptors.orEmpty()
            characteristic.copy(descriptors = found.mapNotNull { DescriptorUuid.parse(it.uuid.toString()) })
          },
      )
    }
  }

  /** Android can't tell a device's services without connecting to it, so [services] filters nothing here. */
  override fun systemConnected(services: List<ServiceUuid>): List<SystemConnectedDevice> =
    try {
      // Off, Android answers with no devices; that isn't the same as none connected.
      if (radio.radioState() != BluetoothAdapter.STATE_ON) {
        throw BleError(BleError.Code.BLUETOOTH_OFF, "Bluetooth is off", operation = "getSystemConnectedDevices")
      }
      radio.connectedDevices().map { SystemConnectedDevice(DeviceId(it.address), it.name) }
    } catch (failure: SecurityException) {
      throw BleError(BleError.Code.UNAUTHORIZED, "Bluetooth permission is not granted", operation = "getSystemConnectedDevices")
    }

  override fun name(id: DeviceId): String? =
    runCatching { connections[id.rawValue]?.device?.name ?: radio.remoteDevice(id.rawValue)?.name }.getOrNull() // needs BLUETOOTH_CONNECT

  /** [connection] dropped; only it is closed, never a newer client registered for the same device since. */
  private fun dropped(id: DeviceId, connection: GattConnection, status: Int, options: AndroidConnectionOptions) {
    val isBluetoothOff = radio.radioState() != BluetoothAdapter.STATE_ON
    if (options.closeGattOnDisconnect) {
      connections.remove(id.rawValue, connection)
      connection.close()
    }
    val isBondGone = !isBluetoothOff && isBondRemoved(wasBonded = id.rawValue in bonded, isBonded = isBonded(connection.device), linkEndedWith = status)
    val error = if (isBondGone) bondRemoved(id, status) else BleError(BleError.Code.DISCONNECTED, "Disconnected (GATT status $status)", status, id)
    drops.tryEmit(PlatformDisconnect(id, Disconnect(disconnectReason(status, isBluetoothOff), error)))
  }

  companion object {
    private const val BONDING_TIMEOUT_MS = 30_000L

    fun service(service: BluetoothGattService): GattService =
      GattService(
        ServiceUuid.parse(service.uuid.toString())!!,
        service.characteristics.mapNotNull { characteristic ->
          CharacteristicUuid.parse(characteristic.uuid.toString())?.let { GattCharacteristic(it, properties(characteristic.properties)) }
        },
      )

    /** Android's property bits in Bonded's words. */
    fun properties(bits: Int): List<CharacteristicProperty> =
      listOf(
        BluetoothGattCharacteristic.PROPERTY_BROADCAST to CharacteristicProperty.BROADCAST,
        BluetoothGattCharacteristic.PROPERTY_READ to CharacteristicProperty.READ,
        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE to CharacteristicProperty.WRITE_WITHOUT_RESPONSE,
        BluetoothGattCharacteristic.PROPERTY_WRITE to CharacteristicProperty.WRITE,
        BluetoothGattCharacteristic.PROPERTY_NOTIFY to CharacteristicProperty.NOTIFY,
        BluetoothGattCharacteristic.PROPERTY_INDICATE to CharacteristicProperty.INDICATE,
        BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE to CharacteristicProperty.AUTHENTICATED_SIGNED_WRITES,
        BluetoothGattCharacteristic.PROPERTY_EXTENDED_PROPS to CharacteristicProperty.EXTENDED_PROPERTIES,
      ).filter { (bit, _) -> bits and bit != 0 }.map { it.second }
  }
}
