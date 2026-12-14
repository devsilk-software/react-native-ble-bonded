package com.margelo.nitro.blebonded.features.connection

import com.margelo.nitro.blebonded.features.connection.application.services.ConnectionCoordinator
import com.margelo.nitro.blebonded.features.connection.domain.ActiveConnection
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOptions
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOverrides
import com.margelo.nitro.blebonded.features.connection.domain.ConnectOptions
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionPriority
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionReadiness
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionState
import com.margelo.nitro.blebonded.features.connection.domain.Disconnect
import com.margelo.nitro.blebonded.features.connection.domain.DisconnectReason
import com.margelo.nitro.blebonded.features.connection.domain.RetryPolicy
import com.margelo.nitro.blebonded.features.connection.domain.ServiceCacheRefresh
import com.margelo.nitro.blebonded.features.connection.domain.isBondRemoved
import com.margelo.nitro.blebonded.mocks.ConnectionRecorder
import com.margelo.nitro.blebonded.mocks.FakeActiveConnectionStore
import com.margelo.nitro.blebonded.mocks.FakeAndroidDefaultsStore
import com.margelo.nitro.blebonded.mocks.FakeConnectionSource
import com.margelo.nitro.blebonded.mocks.FakeRememberedDeviceStore
import com.margelo.nitro.blebonded.mocks.eventually
import com.margelo.nitro.blebonded.mocks.heartRateService
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout

private val device = DeviceId("A")
private val lost = Disconnect(DisconnectReason.OUT_OF_RANGE, BleError(BleError.Code.DISCONNECTED, "Out of range", 8))
private val services = listOf(heartRateService)

private fun background() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

private fun coordinator(
  source: FakeConnectionSource,
  bus: EventBus = EventBus(),
  active: FakeActiveConnectionStore = FakeActiveConnectionStore(),
  defaults: FakeAndroidDefaultsStore = FakeAndroidDefaultsStore(),
) = ConnectionCoordinator(source, bus, background(), FakeRememberedDeviceStore(), active, defaults, RetryPolicy(directAttempts = 2)) { 5_000 }

/** A connected device that then dropped, with the coordinator reconnecting. */
private suspend fun dropped(source: FakeConnectionSource, options: ConnectOptions = ConnectOptions()): Pair<ConnectionCoordinator, ConnectionRecorder> {
  val coordinator = coordinator(source)
  val recorder = ConnectionRecorder(coordinator.changes())
  coordinator.connect(device, options)
  source.drop(device, lost)
  eventually { recorder.states.last() == ConnectionState.RECONNECTING }
  return coordinator to recorder
}

class ReconnectionTest : BehaviorSpec({
  given("a connected device that drops") {
    then("connects again by itself after a drop") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val (coordinator, recorder) = dropped(source)
      recorder.changes.last().lastDisconnect shouldBe lost
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      recorder.states.takeLast(3) shouldBe listOf(ConnectionState.CONNECTED, ConnectionState.RECONNECTING, ConnectionState.CONNECTED)
      coordinator.services(device) shouldBe services
    }

    then("keeps the priority the app chose through a reconnection, and starts a new connection without it") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device)
      coordinator.requestPriority(device, ConnectionPriority.HIGH)
      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      coordinator.disconnect(device)
      source.add(Result.success(services))
      coordinator.connect(device)
      source.priorities shouldBe listOf(null, ConnectionPriority.HIGH, null)
    }

    then("doesn't connect again when the app turned reconnecting off") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device, ConnectOptions(autoReconnect = false))
      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }
      source.attemptCount shouldBe 1
    }

    then("stops reconnecting when disconnect is called") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val (coordinator, recorder) = dropped(source)
      coordinator.disconnect(device)
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }
      recorder.changes.last().lastDisconnect shouldBe Disconnect(DisconnectReason.REQUESTED)
      source.add(Result.success(services))
      delay(50)
      recorder.states.last() shouldBe ConnectionState.DISCONNECTED
    }

    then("stops reconnecting after its timeout and keeps why the connection dropped") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val (_, recorder) = dropped(source, ConnectOptions(reconnectTimeoutMs = 50))
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }
      recorder.changes.last().lastDisconnect shouldBe lost
    }

    then("stops reconnecting when the device removed its bond") {
      val unbonded = BleError(BleError.Code.PAIRING_REQUIRED, "The device and the phone no longer share a bond", 6)
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services), Result.failure(unbonded)))
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device)
      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }
      recorder.changes.last().lastDisconnect shouldBe Disconnect(DisconnectReason.FAILED, unbonded)

      // A drop that already says the bond is gone doesn't start reconnecting at all.
      source.add(Result.success(services))
      coordinator.connect(device)
      source.drop(device, Disconnect(DisconnectReason.FAILED, unbonded))
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }
      source.attemptCount shouldBe 3
    }

    then("keeps reconnecting through failures") {
      val refused = BleError(BleError.Code.CONNECTION_FAILED, "Couldn't connect", 2)
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services), Result.failure(refused), Result.success(services)))
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device)
      source.drop(device, lost)
      eventually { source.attemptCount == 3 }
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      recorder.states.takeLast(3) shouldBe listOf(ConnectionState.CONNECTED, ConnectionState.RECONNECTING, ConnectionState.CONNECTED)
    }

    then("waits for Bluetooth to come back while reconnecting") {
      val off = BleError(BleError.Code.BLUETOOTH_OFF, "Bluetooth is off", operation = "connect")
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services), Result.failure(off)))
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device)
      source.currentReadiness = ConnectionReadiness.BLUETOOTH_OFF
      source.drop(device, Disconnect(DisconnectReason.BLUETOOTH_OFF, off))
      eventually { source.attemptCount == 2 }
      recorder.states.last() shouldBe ConnectionState.RECONNECTING
      source.currentReadiness = ConnectionReadiness.READY
      source.add(Result.success(services))
      withTimeout(5_000) { while (recorder.states.last() != ConnectionState.CONNECTED) delay(10) }
    }

    then("shares the reconnection with a connect call") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val (coordinator, _) = dropped(source)
      val joined = background().async { coordinator.connect(device) }
      source.add(Result.success(services))
      withTimeout(2_000) { joined.await() }
      source.attemptCount shouldBe 2
    }

    then("connects again when the link dropped just as it connected") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      source.lostOnArrival.set(1)
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device)
      eventually { recorder.states.last() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      recorder.states.takeLast(3) shouldBe listOf(ConnectionState.CONNECTED, ConnectionState.RECONNECTING, ConnectionState.CONNECTED)
    }

    then("keeps the reason of a drop that arrived just as the device connected") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      source.lateSuccessMs = 50
      source.lostOnArrival.set(1)
      val coordinator = coordinator(source)
      val recorder = ConnectionRecorder(coordinator.changes())
      val connecting = background().async { coordinator.connect(device) }
      eventually { source.attemptCount == 1 }
      source.drop(device, lost)
      withTimeout(2_000) { connecting.await() }
      eventually { recorder.states.last() == ConnectionState.RECONNECTING }
      recorder.changes.last().lastDisconnect shouldBe lost
    }

    then("gives a connect call its own timeout while reconnecting, and keeps reconnecting") {
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val (coordinator, recorder) = dropped(source)
      shouldThrow<BleError> { coordinator.connect(device, ConnectOptions(timeoutMs = 50)) }.code shouldBe BleError.Code.TIMEOUT
      recorder.states.last() shouldBe ConnectionState.RECONNECTING
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      recorder.states.last() shouldBe ConnectionState.CONNECTED
    }

    then("publishes the drop and the reconnection") {
      val bus = EventBus()
      val published = background().async(start = CoroutineStart.UNDISPATCHED) { bus.events().map { it.kind }.take(5).toList() }
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val coordinator = coordinator(source, bus)
      coordinator.connect(device)
      source.drop(device, lost)
      source.add(Result.success(services))
      withTimeout(2_000) { published.await() } shouldBe
        listOf(
          DomainEvent.Kind.CONNECTING,
          DomainEvent.Kind.CONNECTED,
          DomainEvent.Kind.DISCONNECTED,
          DomainEvent.Kind.RECONNECTING,
          DomainEvent.Kind.CONNECTED,
        )
    }

    then("pauses longer each time a device drops right after connecting") {
      val retry = RetryPolicy()
      retry.pauseMs(0) shouldBe null
      retry.pauseMs(1) shouldBe 250
      retry.pauseMs(2) shouldBe 500
      retry.pauseMs(10) shouldBe 2_000
      retry.pauseMs(1_000) shouldBe 2_000
      retry.backoffMs(100_000) shouldBe 2_000
    }

    then("keeps a connection the app didn't end for the next start") {
      val active = FakeActiveConnectionStore()
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services), Result.success(services)))
      val coordinator = coordinator(source, active = active)

      coordinator.connect(device, ConnectOptions(reconnectTimeoutMs = 60_000))
      active.saved shouldBe listOf(ActiveConnection(device, 60_000))

      coordinator.disconnect(device)
      active.saved shouldBe emptyList()

      coordinator.connect(device, ConnectOptions(autoReconnect = false))
      active.saved shouldBe emptyList()
    }

    then("stops keeping a connection that ended without the app") {
      val active = FakeActiveConnectionStore()
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val coordinator = coordinator(source, active = active)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.connect(device, ConnectOptions(reconnectTimeoutMs = 50))
      active.saved.size shouldBe 1

      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.DISCONNECTED }

      active.saved shouldBe emptyList()
    }

    then("continues the connections the app didn't end when it starts again") {
      val active = FakeActiveConnectionStore(listOf(ActiveConnection(device, null)))
      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = active)
      val recorder = ConnectionRecorder(coordinator.changes())

      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      recorder.states shouldBe listOf(ConnectionState.RECONNECTING, ConnectionState.CONNECTED)
      coordinator.services(device) shouldBe services
      active.saved shouldBe listOf(ActiveConnection(device, null))
    }

    then("doesn't continue a connection the app ended before it was restored") {
      val active = FakeActiveConnectionStore(listOf(ActiveConnection(device, null)))
      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = active)
      val recorder = ConnectionRecorder(coordinator.changes())

      coordinator.disconnect(device)
      coordinator.restore()
      delay(50)

      recorder.states shouldBe emptyList()
      active.saved shouldBe emptyList()
    }

    then("applies the options of a connect call to a connection that's already up") {
      val active = FakeActiveConnectionStore()
      val source = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val coordinator = coordinator(source, active = active)
      coordinator.connect(device)
      active.saved.size shouldBe 1

      coordinator.connect(device, ConnectOptions(autoReconnect = false))

      active.saved shouldBe emptyList()
    }

    then("continues a connection after a restart with the priority the app chose") {
      val active = FakeActiveConnectionStore()
      val first = FakeConnectionSource(outcomes = listOf(Result.success(services)))
      val before = coordinator(first, active = active)
      before.connect(device)
      before.requestPriority(device, ConnectionPriority.HIGH)
      active.saved shouldBe listOf(ActiveConnection(device, null, priority = ConnectionPriority.HIGH))

      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = FakeActiveConnectionStore(active.saved))
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      source.priorities shouldBe listOf(ConnectionPriority.HIGH)
    }

    then("continues a connection after a restart with its own Android workarounds") {
      val overrides = AndroidConnectionOverrides(refreshServiceCache = ServiceCacheRefresh.ALWAYS, mtu = 247)
      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = FakeActiveConnectionStore(listOf(ActiveConnection(device, null, overrides))))
      val recorder = ConnectionRecorder(coordinator.changes())

      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      source.options.last().refreshServiceCache shouldBe ServiceCacheRefresh.ALWAYS
      source.options.last().mtu shouldBe 247
    }

    then("continues a connection after a restart with the Android workarounds set for every connection") {
      val active = FakeActiveConnectionStore()
      val defaults = FakeAndroidDefaultsStore()
      val before = coordinator(FakeConnectionSource(outcomes = listOf(Result.success(services))), active = active, defaults = defaults)
      before.configureAndroid(AndroidConnectionOverrides(mtu = 0, discoveryDelayMs = 0))
      before.connect(device)
      eventually { defaults.saved != null }

      // A new start begins with the built-in workarounds: the restore comes before the app configures again.
      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = FakeActiveConnectionStore(active.saved), defaults = FakeAndroidDefaultsStore(defaults.saved))
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      source.options.last().mtu shouldBe 0
      source.options.last().discoveryDelayMs shouldBe 0
    }

    then("applies Android workarounds set after a restart to a continued connection's next reconnection") {
      val saved = AndroidConnectionOptions(mtu = 0)
      val source = FakeConnectionSource()
      val coordinator =
        coordinator(source, active = FakeActiveConnectionStore(listOf(ActiveConnection(device, null))), defaults = FakeAndroidDefaultsStore(saved))
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      coordinator.configureAndroid(AndroidConnectionOverrides(mtu = 185))
      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      source.options.map { it.mtu } shouldBe listOf(0, 185)
    }

    then("builds Android workarounds set after a restart on the built-in ones, not on those set before it") {
      val defaults = FakeAndroidDefaultsStore(AndroidConnectionOptions(discoveryDelayMs = 0))
      val source = FakeConnectionSource()
      val coordinator = coordinator(source, active = FakeActiveConnectionStore(listOf(ActiveConnection(device, null))), defaults = defaults)
      val recorder = ConnectionRecorder(coordinator.changes())
      coordinator.restore()
      eventually { recorder.states.lastOrNull() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }

      coordinator.configureAndroid(AndroidConnectionOverrides(mtu = 185))
      source.drop(device, lost)
      eventually { recorder.states.last() == ConnectionState.RECONNECTING }
      source.add(Result.success(services))
      eventually { recorder.states.last() == ConnectionState.CONNECTED }
      eventually { defaults.saved == AndroidConnectionOptions(mtu = 185) }

      source.options.map { it.discoveryDelayMs to it.mtu } shouldBe listOf(0L to 517, 600L to 185)
      defaults.saved shouldBe AndroidConnectionOptions(mtu = 185)
    }

    then("tells a removed bond from other failures") {
      // Android dropped the bond, or the link ended with "PIN or key missing".
      isBondRemoved(wasBonded = true, isBonded = false, linkEndedWith = 22) shouldBe true
      isBondRemoved(wasBonded = true, isBonded = true, linkEndedWith = 6) shouldBe true
      // A failed integrity check on a healthy bond is radio trouble, and a device that never bonded has no bond to lose.
      isBondRemoved(wasBonded = true, isBonded = true, linkEndedWith = 61) shouldBe false
      isBondRemoved(wasBonded = false, isBonded = false, linkEndedWith = 6) shouldBe false
      // From service discovery 6 means "request not supported", so it isn't passed as how the link ended.
      isBondRemoved(wasBonded = true, isBonded = true) shouldBe false
    }
  }
})
