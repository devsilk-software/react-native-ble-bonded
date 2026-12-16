package com.margelo.nitro.blebonded.features.gatt

import com.margelo.nitro.blebonded.features.gatt.application.services.SubscriptionRegistry
import com.margelo.nitro.blebonded.features.gatt.domain.SavedSubscription
import com.margelo.nitro.blebonded.features.gatt.domain.SubscriptionEvent
import com.margelo.nitro.blebonded.features.gatt.domain.ValueBuffer
import com.margelo.nitro.blebonded.mocks.FakeCharacteristicSource
import com.margelo.nitro.blebonded.mocks.FakeSubscriptionStore
import com.margelo.nitro.blebonded.mocks.eventually
import com.margelo.nitro.blebonded.mocks.testCharacteristic
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.CharacteristicProperty
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

private val device = DeviceId("A")
private val saved = SavedSubscription(device, testCharacteristic, isIndication = false)
private val otherSaved = SavedSubscription(DeviceId("B"), testCharacteristic, isIndication = false)

private fun source() =
  FakeCharacteristicSource(mapOf(testCharacteristic to listOf(CharacteristicProperty.READ, CharacteristicProperty.NOTIFY)))

private fun registry(
  source: FakeCharacteristicSource,
  store: FakeSubscriptionStore,
  bus: EventBus = EventBus(),
  bufferLimit: Int = 1_048_576,
) = SubscriptionRegistry(source, bus, CoroutineScope(SupervisorJob() + Dispatchers.Default), store, bufferLimit)

private fun record(subscription: SubscriptionRegistry.Subscription): List<SubscriptionEvent> {
  val events = CopyOnWriteArrayList<SubscriptionEvent>()
  CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) { subscription.events.collect { events.add(it) } }
  return events
}

private fun List<SubscriptionEvent>.values() = filterIsInstance<SubscriptionEvent.Value>().map { it.value.toList() }

class RestoredSubscriptionTest : BehaviorSpec({
  given("subscriptions across launches") {
    then("keeps a subscription the app didn't remove for the next start") {
      val store = FakeSubscriptionStore()
      val registry = registry(source(), store)

      val subscription = registry.subscribe(testCharacteristic, device)
      store.saved shouldBe listOf(saved)

      registry.remove(subscription.id)
      store.saved shouldBe emptyList()
    }

    then("delivers every value received before the app subscribed again, in order, then the new ones") {
      val source = source()
      val registry = registry(source, FakeSubscriptionStore(listOf(saved)))
      registry.restore()

      for (value in 1..5) source.notify(byteArrayOf(value.toByte()), testCharacteristic, device)
      delay(20)
      val events = record(registry.subscribe(testCharacteristic, device))
      source.notify(byteArrayOf(6), testCharacteristic, device)
      eventually { events.size == 6 }

      events.values() shouldBe (1..6).map { listOf(it.toByte()) }
      // Notifications were on already: the device wasn't asked again.
      source.switchAttempts.get() shouldBe 0
    }

    then("keeps a detached subscription's notifications on and hands its values to the next subscribe, in order") {
      val source = source()
      val store = FakeSubscriptionStore()
      val registry = registry(source, store)
      val first = registry.subscribe(testCharacteristic, device)
      val before = record(first)
      source.notify(byteArrayOf(1), testCharacteristic, device)
      eventually { before.size == 1 }

      registry.detach(first.id)
      for (value in 2..3) source.notify(byteArrayOf(value.toByte()), testCharacteristic, device)
      delay(20)
      val after = record(registry.subscribe(testCharacteristic, device))
      source.notify(byteArrayOf(4), testCharacteristic, device)
      eventually { after.size == 3 }

      before.values() shouldBe listOf(listOf<Byte>(1))
      after.values() shouldBe (2..4).map { listOf(it.toByte()) }
      source.notificationSwitches.map { it.first } shouldBe listOf(true)
      store.saved shouldBe listOf(saved)
    }

    then("switches a restored subscription back on when its device connects") {
      val source = source()
      val bus = EventBus()
      val registry = registry(source, FakeSubscriptionStore(listOf(saved)), bus)
      registry.restore()

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, device))
      eventually { source.switchAttempts.get() == 1 }

      source.notificationSwitches.map { it.first } shouldBe listOf(true)
    }

    then("says how many values it dropped when more arrived than it keeps") {
      val source = source()
      val registry = registry(source, FakeSubscriptionStore(listOf(saved)), bufferLimit = 4 * (1 + ValueBuffer.COST_PER_VALUE))
      registry.restore()

      for (value in 1..6) source.notify(byteArrayOf(value.toByte()), testCharacteristic, device)
      delay(20)
      val events = record(registry.subscribe(testCharacteristic, device))
      eventually { events.size == 5 }

      val failure = events.first().shouldBeInstanceOf<SubscriptionEvent.Failed>()
      failure.error.code shouldBe BleError.Code.VALUES_DROPPED
      failure.error.message shouldStartWith "2 values"
      events.drop(1).values() shouldBe (3..6).map { listOf(it.toByte()) }
    }

    then("tells the app when notifications couldn't be switched back on before it subscribed again") {
      val source = source()
      val bus = EventBus()
      val registry = registry(source, FakeSubscriptionStore(listOf(saved)), bus)
      registry.restore()
      val refusal = BleError(BleError.Code.PAIRING_REQUIRED, "Pairing required", deviceId = device, operation = "subscribe")
      source.switchFailure = refusal

      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, device))
      eventually { source.switchAttempts.get() == 1 }
      delay(20)
      val events = record(registry.subscribe(testCharacteristic, device))
      eventually { events.size == 1 }

      events shouldBe listOf(SubscriptionEvent.Failed(refusal))
    }

    then("drops a forgotten device's saved subscriptions") {
      val store = FakeSubscriptionStore()
      val bus = EventBus()
      val registry = registry(source(), store, bus)
      registry.subscribe(testCharacteristic, device)

      bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, device))
      eventually { store.saved.isEmpty() }

      store.saved shouldBe emptyList()
    }

    then("forgets a device's saved subscriptions even while they are still loading, and keeps the other devices'") {
      val store = FakeSubscriptionStore(listOf(saved, otherSaved)).apply { holdLoad() }
      val bus = EventBus()
      val source = source()
      val registry = registry(source, store, bus)
      val restoring = CoroutineScope(Dispatchers.Default).launch { registry.restore() }
      eventually { store.isLoading }

      bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, device))
      delay(20)
      store.releaseLoad()
      restoring.join()
      eventually { store.saved == listOf(otherSaved) }

      store.saved shouldBe listOf(otherSaved)
      // Nothing of the forgotten device came back, so subscribing again asks the device.
      registry.subscribe(testCharacteristic, device)
      source.switchAttempts.get() shouldBe 1
    }

    then("forgets a device's saved subscriptions when the forget comes before they start loading") {
      val store = FakeSubscriptionStore(listOf(saved, otherSaved))
      val bus = EventBus()
      val source = source()
      val registry = registry(source, store, bus)

      bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, device))
      registry.restore()
      eventually { store.saved == listOf(otherSaved) }

      store.saved shouldBe listOf(otherSaved)
      registry.subscribe(testCharacteristic, device)
      source.switchAttempts.get() shouldBe 1
    }
  }
})
