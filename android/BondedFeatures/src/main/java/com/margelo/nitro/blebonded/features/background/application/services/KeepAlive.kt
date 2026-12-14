package com.margelo.nitro.blebonded.features.background.application.services

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import com.margelo.nitro.blebonded.features.background.domain.KeptConnections
import com.margelo.nitro.blebonded.shared.application.EventBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the app's process running while a device is connected or reconnecting, through Bonded's foreground service,
 * when the app's manifest declares it (decision 6). Android lets an app start a foreground service only while it's
 * visible, so the service starts as soon as a device connects, and again when the app returns if Android refused or
 * stopped it meanwhile; it stops when no device is left. A drop publishes `disconnected` just before `reconnecting`, so it stops
 * only after [stopDelayMs] without a device: once stopped, Android wouldn't let it start again from the background.
 */
class KeepAlive(
  private val service: ConnectionService,
  private val environment: BackgroundEnvironment,
  private val bus: EventBus,
  private val scope: CoroutineScope,
  private val stopDelayMs: Long = 2_000,
) {
  private val lock = Mutex()
  private val connections = KeptConnections()
  private var isRunning = false
  private var stopping: Job? = null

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
        if (!isInBackground) lock.withLock { restartIfStopped() }
      }
    }
  }

  /** With the lock held: Android may have refused or stopped the service since it was started. */
  private fun restartIfStopped() {
    if (!connections.isEmpty && isRunning && !service.isRunning()) isRunning = false
    apply()
  }

  /** With the lock held. */
  private fun apply() {
    if (!connections.isEmpty) {
      stopping?.cancel()
      stopping = null
      if (!isRunning) isRunning = service.start()
    } else if (isRunning && stopping == null) {
      stopping =
        scope.launch {
          delay(stopDelayMs)
          lock.withLock {
            if (connections.isEmpty && isRunning) {
              service.stop()
              isRunning = false
            }
            stopping = null
          }
        }
    }
  }
}
