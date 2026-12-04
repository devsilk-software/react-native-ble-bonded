package com.margelo.nitro.blebonded.mocks

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.CopyOnWriteArrayList

/** A [ConnectionService] that records starts and stops; [isRefusing] makes Android refuse to start it. */
class FakeConnectionService(private val isDeclaredByApp: Boolean = true) : ConnectionService {
  val calls = CopyOnWriteArrayList<String>()

  @Volatile var isRefusing = false

  /** Whether the service runs; false after Android refused or stopped it. */
  @Volatile var isRunningNow = false

  override fun isDeclared() = isDeclaredByApp

  override fun start(): Boolean {
    calls.add(if (isRefusing) "refused" else "start")
    isRunningNow = !isRefusing
    return !isRefusing
  }

  override fun stop() {
    calls.add("stop")
    isRunningNow = false
  }

  override fun isRunning() = isRunningNow
}

/** A [BackgroundEnvironment] whose changes the test emits. */
class FakeBackgroundEnvironment : BackgroundEnvironment {
  val changes = MutableSharedFlow<Boolean>(extraBufferCapacity = 8)

  override fun backgroundChanges() = changes
}
