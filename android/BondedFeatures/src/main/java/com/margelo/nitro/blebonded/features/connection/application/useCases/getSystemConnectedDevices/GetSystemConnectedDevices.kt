package com.margelo.nitro.blebonded.features.connection.application.useCases.getSystemConnectedDevices

import com.margelo.nitro.blebonded.features.connection.application.services.ConnectionCoordinator
import com.margelo.nitro.blebonded.features.connection.domain.SystemConnectedDevice
import com.margelo.nitro.blebonded.shared.domain.ServiceUuid

/**
 * The devices connected to the phone by any app or by the system. Android lists every one, whatever [services] says.
 * Throws a `BleError` when Bluetooth is off or not permitted.
 */
class GetSystemConnectedDevices(private val coordinator: ConnectionCoordinator) {
  operator fun invoke(services: List<ServiceUuid>): List<SystemConnectedDevice> = coordinator.systemConnected(services)
}
