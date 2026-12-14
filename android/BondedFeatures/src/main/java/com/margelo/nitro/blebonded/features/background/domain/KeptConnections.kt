package com.margelo.nitro.blebonded.features.background.domain

import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent

/** The devices that are connected or reconnecting: while there is one, Bonded keeps the app running in the background. */
class KeptConnections {
  private val devices = HashSet<DeviceId>()

  val isEmpty: Boolean get() = devices.isEmpty()

  /** Takes in a connection event; other events change nothing. */
  fun update(event: DomainEvent) {
    val id = event.deviceId ?: return
    when (event.kind) {
      DomainEvent.Kind.CONNECTED, DomainEvent.Kind.RECONNECTING -> devices.add(id)
      DomainEvent.Kind.DISCONNECTED, DomainEvent.Kind.FORGOTTEN -> devices.remove(id)
      else -> Unit
    }
  }
}
