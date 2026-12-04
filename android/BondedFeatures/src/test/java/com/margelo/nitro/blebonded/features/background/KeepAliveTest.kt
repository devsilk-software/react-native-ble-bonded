package com.margelo.nitro.blebonded.features.background

import com.margelo.nitro.blebonded.features.background.application.interfaces.BackgroundEnvironment
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import com.margelo.nitro.blebonded.features.background.application.services.KeepAlive
import com.margelo.nitro.blebonded.features.background.domain.ServiceNotification
import com.margelo.nitro.blebonded.mocks.eventually
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.CopyOnWriteArrayList

private val first = DeviceId("A")
private val second = DeviceId("B")

/** A [ConnectionService] that records starts and stops; [isRefusing] makes Android refuse to start it. */
private class FakeConnectionService(val isDeclaredByApp: Boolean = true) : ConnectionService {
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

private class FakeBackgroundEnvironment : BackgroundEnvironment {
  val changes = MutableSharedFlow<Boolean>(extraBufferCapacity = 8)

  override fun backgroundChanges() = changes
}

private fun keepAlive(service: FakeConnectionService, bus: EventBus, environment: FakeBackgroundEnvironment = FakeBackgroundEnvironment()) =
  KeepAlive(service, environment, bus, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }

class KeepAliveTest : BehaviorSpec({
  given("an app that declares background connections") {
    then("keeps the app running while a device is connected or reconnecting") {
      val service = FakeConnectionService()
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      bus.publish(DomainEvent(DomainEvent.Kind.RECONNECTING, second))
      bus.publish(DomainEvent(DomainEvent.Kind.DISCONNECTED, first))
      delay(50)

      service.calls shouldBe listOf("start")
    }

    then("stops keeping the app running once no device is connected") {
      val service = FakeConnectionService()
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.RECONNECTING, first))
      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, second))
      bus.publish(DomainEvent(DomainEvent.Kind.DISCONNECTED, first))
      bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, second))
      eventually { service.calls.size == 2 }

      service.calls shouldBe listOf("start", "stop")
    }

    then("starts the service again when the app returns after Android refused it") {
      val service = FakeConnectionService().apply { isRefusing = true }
      val bus = EventBus()
      val environment = FakeBackgroundEnvironment()
      keepAlive(service, bus, environment)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      eventually { service.calls.size == 1 }
      service.isRefusing = false
      environment.changes.emit(false)
      eventually { service.calls.size == 2 }

      service.calls shouldBe listOf("refused", "start")
    }
  }

  given("an app that doesn't declare background connections") {
    then("doesn't keep the app running when its manifest doesn't ask for it") {
      val service = FakeConnectionService(isDeclaredByApp = false)
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      delay(50)

      service.calls shouldBe emptyList()
    }
  }

  given("the notification's content") {
    then("names the notification from the app's manifest, or after the app") {
      ServiceNotification.fromManifest(emptyMap(), appName = "Pulse") shouldBe
        ServiceNotification(title = "Pulse", text = null, channelName = "Bluetooth connections")
      ServiceNotification.fromManifest(
        mapOf(
          ServiceNotification.TITLE_KEY to "Pulse is connected",
          ServiceNotification.TEXT_KEY to "Recording your heart rate",
          ServiceNotification.CHANNEL_KEY to "Heart rate strap",
        ),
        appName = "Pulse",
      ) shouldBe ServiceNotification(title = "Pulse is connected", text = "Recording your heart rate", channelName = "Heart rate strap")
    }
  }
})
