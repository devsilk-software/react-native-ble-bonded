package com.margelo.nitro.blebonded.features.background.application.services

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import com.margelo.nitro.blebonded.features.background.domain.KeptConnections
import com.margelo.nitro.blebonded.shared.application.EventBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the app's process running while a device is connected or reconnecting, through Bonded's foreground service,
 * when the app's manifest declares it (decision 6). Android lets an app start a foreground service only while it's
 * visible, so the service starts as soon as a device connects, and again when the app returns if Android refused it
 * meanwhile; it stops when no device is left.
 */
class KeepAlive(
  private val service: ConnectionService,
  private val environment: BackgroundEnvironment,
  private val bus: EventBus,
  private val scope: CoroutineScope,
) {
  private val lock = Mutex()
  private val connections = KeptConnections()
  private var isRunning = false

  /** Starts following the connections; call before anything connects, so no event is missed. */
  fun start() {
    if (!service.isDeclared()) return
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
      bus.events().collect { event ->
        lock.withLock {
          connections.update(event)
          apply()
        }
      }
    }
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
      environment.backgroundChanges().collect { isInBackground ->
        if (!isInBackground) lock.withLock { apply() }
      }
    }
  }

  private fun apply() {
    if (!connections.isEmpty && !isRunning) {
      isRunning = service.start()
    } else if (connections.isEmpty && isRunning) {
      service.stop()
      isRunning = false
    }
  }
}
