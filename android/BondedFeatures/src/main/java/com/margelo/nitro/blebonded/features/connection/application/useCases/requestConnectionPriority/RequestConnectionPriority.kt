package com.margelo.nitro.blebonded.features.connection.application.useCases.requestConnectionPriority

import com.margelo.nitro.blebonded.features.connection.application.services.ConnectionCoordinator
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionPriority
import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** Asks Android for a connection priority on a connected device, kept through reconnections. Throws a `BleError`. */
class RequestConnectionPriority(private val coordinator: ConnectionCoordinator) {
  suspend operator fun invoke(id: DeviceId, priority: ConnectionPriority) = coordinator.requestPriority(id, priority)
}
