package com.margelo.nitro.blebonded.features.gatt.application.services

import com.margelo.nitro.blebonded.features.gatt.application.interfaces.CharacteristicNotification
import com.margelo.nitro.blebonded.features.gatt.application.interfaces.CharacteristicSource
import com.margelo.nitro.blebonded.features.gatt.application.interfaces.SubscriptionStore
import com.margelo.nitro.blebonded.features.gatt.domain.CharacteristicAddress
import com.margelo.nitro.blebonded.features.gatt.domain.CharacteristicOperation
import com.margelo.nitro.blebonded.features.gatt.domain.OperationCheck
import com.margelo.nitro.blebonded.features.gatt.domain.SavedSubscription
import com.margelo.nitro.blebonded.features.gatt.domain.SubscriptionEvent
import com.margelo.nitro.blebonded.features.gatt.domain.ValueBuffer
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.CharacteristicProperty
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * The app's subscriptions: one per characteristic, kept until removed, across disconnects and across launches.
 * Switches notifications back on after each reconnect, which the `connection` feature announces on the event bus, and
 * drops a device's subscriptions when the app forgets it. A subscription nothing in the app listens to, as after the
 * app started again, keeps every value it receives until the app subscribes again (decision A12).
 */
class SubscriptionRegistry(
  private val source: CharacteristicSource,
  private val bus: EventBus,
  private val scope: CoroutineScope,
  private val store: SubscriptionStore,
  private val bufferLimit: Int = ValueBuffer.DEFAULT_LIMIT,
) {
  private val lock = Mutex()
  private var nextId = 1
  private val entries = HashMap<Int, SubscriptionEntry>()

  /** Held through each save, which writes the list as it is then, so saves never land out of order. */
  private val saving = Mutex()

  /** Held through the load of the saved subscriptions, so every caller waits for it and nothing saves before it. */
  private val loading = Mutex()
  private var hasLoaded = false

  init {
    // From the moment it exists, so an event published before the restore runs, such as a forget, isn't missed.
    scope.launch(start = CoroutineStart.UNDISPATCHED) { source.notifications().collect { deliver(it) } }
    scope.launch(start = CoroutineStart.UNDISPATCHED) { bus.events().collect { handle(it) } }
  }

  private class SubscriptionEntry(val device: DeviceId, val address: CharacteristicAddress, val isIndication: Boolean, bufferLimit: Int) {
    /** Where values go; null while nothing in the app listens, when they wait in [buffer]. */
    var events: Channel<SubscriptionEvent>? = null
    var buffer = ValueBuffer(bufferLimit)

    /** Why notifications couldn't be switched back on while nothing listened, told to the app when it subscribes. */
    var failure: BleError? = null
  }

  /**
   * Takes back the subscriptions the app made and didn't remove before it last stopped. Nothing listens to them until
   * the app subscribes again; their values wait meanwhile. Call once, when the app starts, before the `connection`
   * feature restores the connections.
   */
  suspend fun restore() {
    loadSaved()
  }

  private suspend fun loadSaved() {
    loading.withLock {
      if (lock.withLock { hasLoaded }) return
      val saved = store.load()
      lock.withLock {
        for (subscription in saved) {
          val (device, address) = subscription.target ?: continue
          if (isSubscribed(address, device)) continue
          entries[nextId++] = SubscriptionEntry(device, address, subscription.isIndication, bufferLimit)
        }
        hasLoaded = true
      }
    }
  }

  /** A running subscription: its ID, for removing it, and what it reports. */
  class Subscription(val id: Int, val events: Flow<SubscriptionEvent>)

  /**
   * Subscribes and returns once the device switched notifications on. Throws `alreadySubscribed` when the
   * characteristic has one, or the usual checks' errors.
   */
  suspend fun subscribe(address: CharacteristicAddress, id: DeviceId): Subscription {
    loadSaved()
    lock.withLock {
      val existing = entries.entries.firstOrNull { (_, entry) -> entry.device == id && entry.address == address }
      if (existing != null) {
        if (existing.value.events != null) throw alreadySubscribed(address, id)
        return attach(existing.key, existing.value)
      }
    }
    val properties = source.properties(address, id)
    OperationCheck.failure(CharacteristicOperation.SUBSCRIBE, address, id, properties)?.let { throw it }
    val isIndication = properties?.contains(CharacteristicProperty.NOTIFY) != true
    switch(true, isIndication, address, id)
    val subscription =
      lock.withLock {
        // Another call may have subscribed while this one waited for the device.
        if (isSubscribed(address, id)) throw alreadySubscribed(address, id)
        val entry = SubscriptionEntry(id, address, isIndication, bufferLimit)
        val events = Channel<SubscriptionEvent>(Channel.UNLIMITED).also { entry.events = it }
        val subscription = nextId++
        entries[subscription] = entry
        Subscription(subscription, events.receiveAsFlow())
      }
    persist()
    return subscription
  }

  /**
   * Starts listening to a subscription that kept running without a listener, with the lock held: what it received
   * meanwhile comes first, in order, then each new value. When it received more than it keeps, an error says how many
   * of the oldest were dropped. Notifications are already on, so the device isn't asked again.
   */
  private fun attach(subscription: Int, entry: SubscriptionEntry): Subscription {
    val events = Channel<SubscriptionEvent>(Channel.UNLIMITED)
    val buffer = entry.buffer
    if (buffer.dropped > 0) {
      events.trySend(
        SubscriptionEvent.Failed(
          BleError(
            BleError.Code.VALUES_DROPPED,
            "${buffer.dropped} values of characteristic ${entry.address.characteristic} arrived while nothing in the app listened, more than the ${buffer.limit / 1024} KB Bonded keeps; the oldest were dropped. The values after them are complete.",
            deviceId = entry.device,
            operation = "subscribe",
          ),
        ),
      )
    }
    buffer.values.forEach { events.trySend(SubscriptionEvent.Value(it)) }
    entry.failure?.let { events.trySend(SubscriptionEvent.Failed(it)) }
    entry.failure = null
    entry.buffer = ValueBuffer(bufferLimit)
    entry.events = events
    return Subscription(subscription, events.receiveAsFlow())
  }

  /** Saves the subscriptions as they are once the previous save has finished. */
  private suspend fun persist() {
    saving.withLock {
      store.save(lock.withLock { entries.entries.sortedBy { it.key }.map { (_, entry) -> SavedSubscription(entry.device, entry.address, entry.isIndication) } })
    }
  }

  /** Stops listening to the subscription and keeps it: notifications stay on, and its values wait until the app subscribes again. */
  suspend fun detach(subscription: Int) {
    lock.withLock {
      val entry = entries[subscription] ?: return
      entry.events?.close()
      entry.events = null
    }
  }

  /** Removes the subscription and switches notifications off when the device is connected. */
  suspend fun remove(subscription: Int) {
    val entry = lock.withLock { entries.remove(subscription) } ?: return
    entry.events?.close()
    persist()
    runCatching { switch(false, entry.isIndication, entry.address, entry.device) }
  }

  /** Switches notifications on or off, giving up after [SWITCH_TIMEOUT_MS] like a read or write. */
  private suspend fun switch(isOn: Boolean, isIndication: Boolean, address: CharacteristicAddress, id: DeviceId) {
    try {
      withTimeout(SWITCH_TIMEOUT_MS) { source.setNotifications(isOn, isIndication, address, id) }
    } catch (expired: TimeoutCancellationException) {
      throw BleError(
        BleError.Code.TIMEOUT,
        "The device didn't switch notifications ${if (isOn) "on" else "off"} for characteristic ${address.characteristic} within $SWITCH_TIMEOUT_MS ms",
        deviceId = id,
        operation = "subscribe",
      )
    }
  }

  private fun isSubscribed(address: CharacteristicAddress, id: DeviceId) = entries.values.any { it.device == id && it.address == address }

  private suspend fun deliver(notification: CharacteristicNotification) {
    lock.withLock {
      entries.values
        .filter { it.device == notification.id && it.address == notification.address }
        .forEach { entry -> entry.events?.trySend(SubscriptionEvent.Value(notification.value)) ?: entry.buffer.append(notification.value) }
    }
  }

  private suspend fun handle(event: DomainEvent) {
    val device = event.deviceId ?: return
    when (event.kind) {
      DomainEvent.Kind.CONNECTED -> {
        val forDevice = lock.withLock { entries.values.filter { it.device == device } }
        for (entry in forDevice) {
          // The app may have removed it while an earlier one was switched on.
          if (lock.withLock { entry !in entries.values }) continue
          try {
            switch(true, entry.isIndication, entry.address, device)
            lock.withLock { entry.failure = null }
          } catch (failure: BleError) {
            // A disconnect isn't an error: the next reconnect switches notifications on again.
            if (failure.code != BleError.Code.NOT_CONNECTED) {
              lock.withLock { entry.events?.trySend(SubscriptionEvent.Failed(failure)) ?: run { entry.failure = failure } }
            }
          }
        }
      }
      DomainEvent.Kind.FORGOTTEN -> {
        // A load still running would bring the forgotten device's subscriptions back, and a save before it would
        // write only what had loaded, erasing the other devices'.
        loadSaved()
        lock.withLock {
          entries.entries.removeAll { (_, entry) ->
            (entry.device == device).also {
              if (it) {
                entry.events?.trySend(SubscriptionEvent.Ended)
                entry.events?.close()
              }
            }
          }
        }
        persist()
      }
      else -> Unit
    }
  }

  private companion object {
    const val SWITCH_TIMEOUT_MS = 10_000L
  }

  private fun alreadySubscribed(address: CharacteristicAddress, id: DeviceId) =
    BleError(
      BleError.Code.ALREADY_SUBSCRIBED,
      "Characteristic ${address.characteristic} already has a subscription. Remove it first, or share its values in your app.",
      deviceId = id,
      operation = "subscribe",
    )
}
