package com.margelo.nitro.blebonded.mocks

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.CopyOnWriteArrayList

/** A [ConnectionService] that records starts and stops; [isRefusing] makes Android refuse to start it. */
class FakeConnectionService(private val isDeclaredByApp: Boolean = true) : ConnectionService {
  val calls = CopyOnWriteArrayList<String>()

  @Volatile var isRefusing = false

  override fun isDeclared() = isDeclaredByApp

  override fun start(): Boolean {
    calls.add(if (isRefusing) "refused" else "start")
    return !isRefusing
  }

  override fun stop() {
    calls.add("stop")
  }
}

/** A [BackgroundEnvironment] whose changes the test emits. */
class FakeBackgroundEnvironment : BackgroundEnvironment {
  val changes = MutableSharedFlow<Boolean>(extraBufferCapacity = 8)

  override fun backgroundChanges() = changes
}
