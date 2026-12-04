package com.margelo.nitro.blebonded.features.background

import com.margelo.nitro.blebonded.features.background.application.services.KeepAlive
import com.margelo.nitro.blebonded.mocks.FakeBackgroundEnvironment
import com.margelo.nitro.blebonded.mocks.FakeConnectionService
import com.margelo.nitro.blebonded.mocks.eventually
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

private val first = DeviceId("A")
private val second = DeviceId("B")
private const val STOP_DELAY_MS = 50L

class KeepAliveTest : BehaviorSpec({
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  afterSpec { scope.cancel() }

  fun keepAlive(service: FakeConnectionService, bus: EventBus, environment: FakeBackgroundEnvironment = FakeBackgroundEnvironment()) =
    KeepAlive(service, environment, bus, scope, STOP_DELAY_MS).also { it.start() }

  given("an app that declares background connections") {
    then("keeps the app running while a device is connected or reconnecting") {
      val service = FakeConnectionService()
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      bus.publish(DomainEvent(DomainEvent.Kind.RECONNECTING, second))
      bus.publish(DomainEvent(DomainEvent.Kind.DISCONNECTED, first))
      eventually { service.calls.isNotEmpty() }
      delay(STOP_DELAY_MS * 3)

      service.calls shouldBe listOf("start")
    }

    then("keeps the app running through a drop that's followed by reconnecting") {
      val service = FakeConnectionService()
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      bus.publish(DomainEvent(DomainEvent.Kind.DISCONNECTED, first))
      bus.publish(DomainEvent(DomainEvent.Kind.RECONNECTING, first))
      eventually { service.calls.isNotEmpty() }
      delay(STOP_DELAY_MS * 3)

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

    then("starts the service again when the app returns after Android stopped it") {
      val service = FakeConnectionService()
      val bus = EventBus()
      val environment = FakeBackgroundEnvironment()
      keepAlive(service, bus, environment)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      eventually { service.calls.size == 1 }
      service.isRunningNow = false
      environment.changes.emit(false)
      eventually { service.calls.size == 2 }

      service.calls shouldBe listOf("start", "start")
    }
  }

  given("an app that doesn't declare background connections") {
    then("doesn't keep the app running when its manifest doesn't ask for it") {
      val service = FakeConnectionService(isDeclaredByApp = false)
      val bus = EventBus()
      keepAlive(service, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, first))
      delay(STOP_DELAY_MS)

      service.calls shouldBe emptyList()
    }
  }
})
