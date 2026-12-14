package com.margelo.nitro.blebonded.features.background.application.interfaces

/** The foreground service that keeps the app's process running while devices are connected. */
interface ConnectionService {
  /**
   * Whether the app's manifest turns background connections on, by declaring the service's permissions, and hasn't
   * switched Bonded's service off to run its own.
   */
  fun isDeclared(): Boolean

  /** Starts the service; false when Android refused, as it does while the app is in the background. */
  fun start(): Boolean

  fun stop()

  /** Whether the service is in the foreground now; Android may have refused it after [start] or stopped it since. */
  fun isRunning(): Boolean
}
