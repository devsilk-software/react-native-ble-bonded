package com.margelo.nitro.blebonded.features.connection.application.services

import com.margelo.nitro.blebonded.features.connection.application.interfaces.ActiveConnectionStore
import com.margelo.nitro.blebonded.features.connection.application.interfaces.AndroidDefaultsStore
import com.margelo.nitro.blebonded.features.connection.application.interfaces.ConnectionSource
import com.margelo.nitro.blebonded.features.connection.application.interfaces.PlatformDisconnect
import com.margelo.nitro.blebonded.features.connection.application.interfaces.RememberedDeviceStore
import com.margelo.nitro.blebonded.features.connection.domain.ActiveConnection
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOptions
import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOverrides
import com.margelo.nitro.blebonded.features.connection.domain.ConnectOptions
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionChange
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionPriority
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionReadiness
import com.margelo.nitro.blebonded.features.connection.domain.ConnectionState
import com.margelo.nitro.blebonded.features.connection.domain.DeviceIdentity
import com.margelo.nitro.blebonded.features.connection.domain.Disconnect
import com.margelo.nitro.blebonded.features.connection.domain.DisconnectReason
import com.margelo.nitro.blebonded.features.connection.domain.GattService
import com.margelo.nitro.blebonded.features.connection.domain.RememberedDevice
import com.margelo.nitro.blebonded.features.connection.domain.RetryPolicy
import com.margelo.nitro.blebonded.features.connection.domain.SystemConnectedDevice
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import com.margelo.nitro.blebonded.shared.domain.ServiceUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Owns every device's connection: connects and discovers in one step, gives up after the timeout, retries
 * failures that may pass on their own, shares one attempt between callers, cancels an attempt on `disconnect`,
 * connects again by itself after a drop the app didn't ask for (decision R1), and reports each change, current state
 * first (decision A6), and publishes it for diagnostics.
 */
class ConnectionCoordinator(
  private val source: ConnectionSource,
  private val bus: EventBus,
  private val scope: CoroutineScope,
  private val store: RememberedDeviceStore,
  private val activeStore: ActiveConnectionStore,
  private val defaultsStore: AndroidDefaultsStore,
  private val retry: RetryPolicy = RetryPolicy(),
  /** Nanoseconds that keep counting while the phone sleeps, to tell how long a connection lasted. */
  private val elapsedNanos: () -> Long = System::nanoTime,
  private val now: () -> Long = System::currentTimeMillis,
) {
  private val lock = Mutex()
  private val devices = HashMap<DeviceId, Entry>()
  private val remembered = HashMap<DeviceId, RememberedDevice>()
  private var hasLoaded = false

  /** Held through each save, which writes the list as it is then, so saves never land out of order. */
  private val saving = Mutex()

  /** The connections the app hasn't ended, as saved for the next start; with the lock held. */
  private val active = HashMap<DeviceId, ActiveConnection>()
  private var hasUnsavedActive = false
  private var hasLoadedActive = false

  /** Held through the load of the saved connections, so every caller waits for it and nothing changes them first. */
  private val loadingActive = Mutex()
  private val savingActive = Mutex()
  private val changes = MutableSharedFlow<ConnectionChange>(extraBufferCapacity = 64)
  private var watching: Job? = null

  /** The workarounds every connection uses unless its own options say otherwise. */
  @Volatile var androidDefaults = AndroidConnectionOptions()
    private set
  private val configuring = Any()
  private var isConfigured = false

  /**
   * The workarounds the app set before this start, loaded by the restore. Only the connections it continues use them,
   * until the app sets workarounds again, which start from the built-in ones like at any start.
   */
  @Volatile private var savedDefaults: AndroidConnectionOptions? = null
  private val savingDefaults = Mutex()

  private class Entry {
    var name: String? = null
    var state = ConnectionState.DISCONNECTED
    var lastDisconnect: Disconnect? = null
    var services: List<GattService> = emptyList()
    var attempt: Deferred<List<GattService>>? = null
    var work: Job? = null
    var isCancelling = false

    /** A `disconnect()` still under way; a new connection waits for it. */
    var disconnecting: Deferred<Unit>? = null

    /** How the device connected, kept to connect the same way again after a drop. */
    var options: ConnectOptions? = null

    /** [elapsedNanos] when the device connected. */
    var connectedAt: Long? = null

    /** Connections in a row that each dropped right after connecting. */
    var quickDrops = 0

    /** A drop that arrived during the attempt under way, which ignores drops; kept in case the attempt still ends connected. */
    var missedDrop: Disconnect? = null

    /** The priority the app chose, applied again after each reconnection; a new `connect()` starts without one. */
    var priority: ConnectionPriority? = null

    /** Continued by the restore, and not connected again by the app since. */
    var isRestored = false
  }

  fun configureAndroid(overrides: AndroidConnectionOverrides) {
    synchronized(configuring) {
      androidDefaults = androidDefaults.with(overrides)
      isConfigured = true
    }
    scope.launch { saveDefaults() }
  }

  /** Saves the workarounds as they are once the previous save has finished, so the last one set is the one kept. */
  private suspend fun saveDefaults() {
    savingDefaults.withLock { defaultsStore.save(androidDefaults) }
  }

  private suspend fun loadDefaults() {
    savedDefaults = defaultsStore.load()
  }

  private fun defaults(isRestored: Boolean): AndroidConnectionOptions =
    synchronized(configuring) {
      if (isRestored && !isConfigured) savedDefaults ?: androidDefaults else androidDefaults
    }

  /** Disconnects the device and forgets it. The system's pairing stays. */
  suspend fun forget(id: DeviceId) {
    loadRemembered()
    disconnect(id)
    bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, id))
    lock.withLock {
      if (remembered.remove(id) == null) return
      emit(id)
    }
    persist()
  }

  /**
   * Continues the connections the app made and didn't end before it last stopped: each reconnects as after a drop
   * (decision R1), before the app asks. Call once, when the app starts.
   */
  suspend fun restore() {
    loadRemembered()
    // Before reconnecting: the app sets the workarounds only once its JavaScript runs, after the restore.
    loadDefaults()
    watchDisconnections()
    loadActive()
    val reconnections =
      lock.withLock {
        active.values.sortedBy { it.id.rawValue }.filter { it.id !in devices }.map { connection ->
          val options =
            ConnectOptions(
              android = connection.android,
              remember = connection.id in remembered,
              reconnectTimeoutMs = connection.reconnectTimeoutMs,
            )
          val reconnection = scope.async(start = CoroutineStart.LAZY) { run(connection.id, options, isReconnecting = true) }
          val entry = devices.getOrPut(connection.id) { Entry() }
          entry.state = ConnectionState.RECONNECTING
          entry.attempt = reconnection
          entry.options = options
          entry.priority = connection.priority
          entry.isRestored = true
          emit(connection.id, entry)
          reconnection
        }
      }
    reconnections.forEach { it.start() }
  }

  /** Loads the saved connections once, before anything changes them, so a `disconnect()` at start can't be undone by it. */
  private suspend fun loadActive() {
    loadingActive.withLock {
      if (lock.withLock { hasLoadedActive }) return
      val saved = activeStore.load()
      lock.withLock {
        saved.forEach { active.putIfAbsent(it.id, it) }
        hasLoadedActive = true
      }
    }
  }

  /**
   * Keeps [id] among the connections that continue at the next start, or drops it, in memory, with the lock held and
   * together with the connection's state; [saveActive] writes it once the change is published.
   */
  private fun markActive(id: DeviceId, connection: ActiveConnection?) {
    if (active[id] == connection) return
    if (connection == null) active.remove(id) else active[id] = connection
    hasUnsavedActive = true
  }

  /** Saves the connections as they are, after the previous save, when they changed since. */
  private suspend fun saveActive() {
    savingActive.withLock {
      val connections =
        lock.withLock {
          if (!hasUnsavedActive) return
          hasUnsavedActive = false
          active.values.sortedBy { it.id.rawValue }
        }
      activeStore.save(connections)
    }
  }

  private fun activeConnection(id: DeviceId, options: ConnectOptions, priority: ConnectionPriority?) =
    if (options.autoReconnect) ActiveConnection(id, options.reconnectTimeoutMs, options.android, priority) else null

  /** Every known device's current connection, remembered devices included. */
  suspend fun connections(): List<ConnectionChange> {
    loadRemembered()
    return lock.withLock { (devices.keys + remembered.keys).sortedBy { it.rawValue }.map { snapshot(it) } }
  }

  /** Saves the remembered devices as they are once the previous save has finished. */
  private suspend fun persist() {
    saving.withLock { store.save(lock.withLock { remembered.values.toList() }) }
  }

  /** The remembered devices, most recently connected first. */
  suspend fun rememberedDevices(): List<RememberedDevice> {
    loadRemembered()
    return lock.withLock { remembered.values.sortedByDescending { it.lastConnectedAt } }
  }

  private suspend fun loadRemembered() {
    if (lock.withLock { hasLoaded }) return
    val stored = store.load()
    lock.withLock {
      if (hasLoaded) return
      hasLoaded = true
      stored.forEach { remembered.putIfAbsent(it.id, it) }
    }
  }

  /**
   * Connects and discovers the device's services; returns once it's ready. Returns at once when it's already
   * connected, and shares the running attempt when one is under way, a reconnection included. Throws a [BleError].
   */
  suspend fun connect(id: DeviceId, options: ConnectOptions = ConnectOptions()) {
    loadRemembered()
    loadActive()
    watchDisconnections()
    while (true) {
      val disconnecting = lock.withLock { devices[id]?.disconnecting } ?: break
      disconnecting.await()
    }
    source.readiness().error?.let { throw it }
    var isNew = false
    var isReconnection = false
    val attempt =
      lock.withLock {
        val entry = devices.getOrPut(id) { Entry() }
        if (entry.state == ConnectionState.CONNECTED) {
          // The latest options apply to the connection from now on, as to one continued after a restart.
          entry.options = options
          markActive(id, activeConnection(id, options, entry.priority))
          return@withLock null
        }
        isReconnection = entry.state == ConnectionState.RECONNECTING
        entry.attempt ?: scope.async(start = CoroutineStart.LAZY) { run(id, options) }.also {
          isNew = true
          entry.attempt = it
          entry.isRestored = false
          entry.name = source.name(id) ?: entry.name
          entry.state = ConnectionState.CONNECTING
          emit(id, entry)
        }
      }
    if (attempt == null) {
      saveActive()
      return
    }
    if (isNew) {
      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTING, id))
      attempt.start()
    }
    val timeoutMs = options.timeoutMs
    if (!isReconnection || timeoutMs == null) {
      attempt.await()
      return
    }
    // A reconnection has no timeout of its own, so the caller's applies to its wait; the reconnection goes on.
    try {
      withTimeout(timeoutMs) { attempt.await() }
    } catch (expired: TimeoutCancellationException) {
      throw BleError(BleError.Code.TIMEOUT, "The device is still reconnecting after $timeoutMs ms; Bonded keeps trying", deviceId = id, operation = "connect")
    }
  }

  /**
   * Disconnects the device and returns once it has. An attempt under way, a reconnection included, is cancelled; its
   * callers get `cancelled`.
   */
  suspend fun disconnect(id: DeviceId) {
    loadActive()
    val waitFor: Deferred<*> =
      lock.withLock {
        val entry =
          devices[id] ?: run {
            // Not restored yet: it mustn't be.
            markActive(id, null)
            null
          }
        entry ?: return@withLock null
        entry.attempt?.let {
          entry.isCancelling = true
          entry.work?.cancel()
          it
        } ?: entry.disconnecting ?: run {
          if (entry.state != ConnectionState.CONNECTED) return
          entry.state = ConnectionState.DISCONNECTING
          emit(id, entry)
          scope.async(start = CoroutineStart.LAZY) { finishDisconnect(id) }.also { entry.disconnecting = it }
        }
      } ?: return saveActive()
    waitFor.start()
    runCatching { waitFor.await() }
  }

  private suspend fun finishDisconnect(id: DeviceId) {
    source.disconnect(id)
    lock.withLock {
      val entry = devices.getValue(id)
      entry.state = ConnectionState.DISCONNECTED
      entry.lastDisconnect = Disconnect(DisconnectReason.REQUESTED)
      entry.services = emptyList()
      entry.disconnecting = null
      markActive(id, null)
      emit(id, entry)
    }
    bus.publish(DomainEvent(DomainEvent.Kind.DISCONNECTED, id, detail = DisconnectReason.REQUESTED.publicName))
    saveActive()
  }

  /** The services discovered when the device connected. Throws `notConnected` while it isn't connected. */
  suspend fun services(id: DeviceId): List<GattService> =
    lock.withLock {
      val entry = devices[id]
      if (entry == null || entry.state != ConnectionState.CONNECTED) {
        throw BleError(BleError.Code.NOT_CONNECTED, "The device isn't connected", deviceId = id, operation = "getServices")
      }
      entry.services
    }

  /**
   * Asks Android for [priority] on the connection, kept through reconnections and restarts until a new `connect()`.
   * Throws `notConnected` while it isn't connected, and a [BleError] when Android refuses.
   */
  suspend fun requestPriority(id: DeviceId, priority: ConnectionPriority) {
    lock.withLock {
      val entry = devices[id]
      if (entry == null || entry.state != ConnectionState.CONNECTED) {
        throw BleError(BleError.Code.NOT_CONNECTED, "The device isn't connected", deviceId = id, operation = "requestConnectionPriority")
      }
      if (!source.requestPriority(id, priority)) {
        throw BleError(BleError.Code.GATT_ERROR, "Android refused the connection priority", deviceId = id, operation = "requestConnectionPriority")
      }
      entry.priority = priority
      active[id]?.let { markActive(id, it.copy(priority = priority)) }
    }
    saveActive()
  }

  /** The services, with each characteristic's descriptors when [descriptors]. Throws `notConnected` while it isn't connected. */
  suspend fun services(id: DeviceId, descriptors: Boolean): List<GattService> {
    val services = services(id)
    return if (descriptors) source.withDescriptors(services, id) else services
  }

  /** The devices connected to the phone by any app or by the system. Throws a [BleError] when Bluetooth is off or not permitted. */
  fun systemConnected(services: List<ServiceUuid>): List<SystemConnectedDevice> {
    source.readiness().error?.let { throw it }
    return source.systemConnected(services)
  }

  /** Every known device's current connection, remembered devices included, then every change. */
  fun changes(): Flow<ConnectionChange> =
    changes.onSubscription {
      loadRemembered()
      val current = lock.withLock { (devices.keys + remembered.keys).sortedBy { it.rawValue }.map { snapshot(it) } }
      current.forEach { emit(it) }
    }

  // Attempts

  /**
   * One connection, from the first attempt to connected or given up. With [isReconnecting], it's a reconnection, after
   * [drop] or at the app's start: it waits for the device without the connect timeout, and through Bluetooth being off
   * or not permitted.
   */
  private suspend fun run(id: DeviceId, options: ConnectOptions, isReconnecting: Boolean = false, drop: Disconnect? = null): List<GattService> {
    val started = System.currentTimeMillis()
    val android = defaults(lock.withLock { devices[id]?.isRestored == true }).with(options.android)
    if (isReconnecting) {
      // Published from here, in order, so diagnostics never show `reconnecting` after what ended it.
      drop?.let { publish(it, id) }
      bus.publish(DomainEvent(DomainEvent.Kind.RECONNECTING, id))
    }
    val pauseMs = if (isReconnecting) retry.pauseMs(lock.withLock { devices[id]?.quickDrops ?: 0 }) else null
    val priority =
      lock.withLock {
        val entry = devices[id]
        if (!isReconnecting) entry?.priority = null
        entry?.priority
      }
    val work =
      scope.async {
        pauseMs?.let { delay(it) }
        attempts(id, android, priority, isWaiting = isReconnecting || options.timeoutMs == null, isReconnecting = isReconnecting)
      }
    lock.withLock {
      val entry = devices[id]
      entry?.work = work
      // `disconnect()` may have come before the work existed.
      if (entry?.isCancelling == true) work.cancel()
    }
    val timeoutMs = if (isReconnecting) options.reconnectTimeoutMs else options.timeoutMs
    try {
      val services = if (timeoutMs == null) work.await() else withTimeout(timeoutMs) { work.await() }
      // One locked section from this check to `connected`: a `disconnect()` or `forget()` either comes before it,
      // and the failure path drops the link, or after it, and finds the device connected.
      lock.withLock {
        val entry = devices.getValue(id)
        if (entry.isCancelling) throw CancellationException("disconnected while connecting")
        entry.name = source.name(id) ?: entry.name
        if (options.remember) {
          val known = remembered[id]?.identity ?: DeviceIdentity(name = entry.name)
          remembered[id] = RememberedDevice(id, entry.name, known.updated(options.identity), now())
        }
        entry.state = ConnectionState.CONNECTED
        entry.services = services
        entry.attempt = null
        entry.work = null
        entry.options = options
        entry.connectedAt = elapsedNanos()
        markActive(id, activeConnection(id, options, entry.priority))
        emit(id, entry)
      }
      // Published before the saves, so a drop during them can't put its events ahead of this one.
      bus.publish(DomainEvent(DomainEvent.Kind.CONNECTED, id, detail = "in ${System.currentTimeMillis() - started} ms"))
      saveActive()
      if (options.remember) persist()
      catchMissedDrop(id)
      return services
    } catch (failure: Throwable) {
      work.cancel()
      if (failure is CancellationException && failure !is TimeoutCancellationException) currentCoroutineContext().ensureActive()
      // Whatever the platform had connected by now goes, so nothing holds the device after `disconnect()`, or after
      // a timeout that ran out just as the attempt connected.
      if (failure is TimeoutCancellationException || lock.withLock { devices.getValue(id).isCancelling }) source.disconnect(id)
      val disconnect: Disconnect
      val error: BleError
      val hasGivenUp: Boolean
      lock.withLock {
        val entry = devices.getValue(id)
        val expired = if (isReconnecting) "Stopped reconnecting after $timeoutMs ms" else "Couldn't connect within $timeoutMs ms"
        error =
          when {
            entry.isCancelling -> cancelled(id)
            failure is TimeoutCancellationException -> BleError(BleError.Code.TIMEOUT, expired, deviceId = id, operation = "connect")
            failure is BleError -> failure
            failure is CancellationException -> cancelled(id)
            else -> BleError(BleError.Code.UNKNOWN, failure.toString(), deviceId = id, operation = "connect")
          }
        hasGivenUp = isReconnecting && !entry.isCancelling && failure is TimeoutCancellationException
        disconnect =
          when {
            entry.isCancelling -> Disconnect(DisconnectReason.REQUESTED)
            // Reconnecting ran out of time: why the connection dropped is still the news.
            hasGivenUp -> drop ?: Disconnect(DisconnectReason.FAILED, error)
            else -> Disconnect(DisconnectReason.FAILED, error)
          }
        entry.state = ConnectionState.DISCONNECTED
        entry.attempt = null
        entry.work = null
        entry.isCancelling = false
        entry.lastDisconnect = disconnect
        markActive(id, null)
        emit(id, entry)
      }
      bus.publish(
        DomainEvent(
          DomainEvent.Kind.DISCONNECTED,
          id,
          detail = if (hasGivenUp) "stopped reconnecting" else disconnect.reason.publicName,
          errorCode = if (hasGivenUp) BleError.Code.TIMEOUT else disconnect.error?.code,
          platformCode = if (hasGivenUp) null else disconnect.error?.platformCode,
        ),
      )
      saveActive()
      throw error
    }
  }

  /**
   * With [isWaiting], the caller waits for the device without a timeout, so Bluetooth going off doesn't fail the
   * attempt: it waits for Bluetooth to come back and tries again. With [isReconnecting], it also waits while the
   * permission is revoked, and tries again after every failure that trying again can help.
   */
  private suspend fun attempts(
    id: DeviceId,
    options: AndroidConnectionOptions,
    priority: ConnectionPriority?,
    isWaiting: Boolean,
    isReconnecting: Boolean = false,
  ): List<GattService> {
    var attempt = 1
    while (true) {
      try {
        lock.withLock { devices[id]?.missedDrop = null }
        return source.attempt(id, retry.mode(attempt), options, priority)
      } catch (error: BleError) {
        if (isWaiting && (error.code == BleError.Code.BLUETOOTH_OFF || (isReconnecting && error.code == BleError.Code.UNAUTHORIZED))) {
          while (source.readiness() != ConnectionReadiness.READY) delay(1_000)
          continue
        }
        if (!source.isTransient(error, options) && !(isReconnecting && retry.canReconnect(error))) throw error
        currentCoroutineContext().ensureActive()
        attempt += 1
        bus.publish(
          DomainEvent(DomainEvent.Kind.CONNECTION_RETRIED, id, detail = "attempt $attempt", errorCode = error.code, platformCode = error.platformCode),
        )
        delay(retry.backoffMs(attempt))
      }
    }
  }

  private fun cancelled(id: DeviceId) =
    BleError(BleError.Code.CANCELLED, "The connection attempt was cancelled", deviceId = id, operation = "connect")

  // Disconnections the app didn't ask for

  private suspend fun watchDisconnections() {
    lock.withLock {
      if (watching != null) return
      watching = scope.launch(start = CoroutineStart.UNDISPATCHED) { source.disconnections().collect { handle(it) } }
    }
  }

  private suspend fun handle(disconnection: PlatformDisconnect) {
    val id = disconnection.id
    val drop = disconnection.disconnect
    val reconnection =
      lock.withLock {
        // During an attempt the attempt itself fails; during `disconnect()` the reason is `requested`.
        val entry = devices[id] ?: return
        if (entry.state != ConnectionState.CONNECTED) {
          if (entry.attempt != null) entry.missedDrop = drop
          return
        }
        val options = entry.options?.takeIf { it.autoReconnect && retry.canReconnect(drop.error) }
        // The reconnection is in place before the lock is released, so a `disconnect()` right after the drop finds it.
        val reconnection = options?.let { scope.async(start = CoroutineStart.LAZY) { run(id, it, isReconnecting = true, drop = drop) } }
        val isQuick = entry.connectedAt?.let { elapsedNanos() - it < RetryPolicy.QUICK_DROP_MS * 1_000_000 } ?: false
        entry.quickDrops = if (isQuick) entry.quickDrops + 1 else 0
        entry.state = if (reconnection == null) ConnectionState.DISCONNECTED else ConnectionState.RECONNECTING
        entry.lastDisconnect = drop
        entry.services = emptyList()
        entry.attempt = reconnection
        if (reconnection == null) markActive(id, null)
        emit(id, entry)
        reconnection
      }
    if (reconnection == null) {
      publish(drop, id)
      saveActive()
    } else {
      reconnection.start()
    }
  }

  private suspend fun publish(drop: Disconnect, id: DeviceId) {
    bus.publish(
      DomainEvent(DomainEvent.Kind.DISCONNECTED, id, detail = drop.reason.publicName, errorCode = drop.error?.code, platformCode = drop.error?.platformCode),
    )
  }

  /**
   * A drop that arrived while the attempt was finishing was ignored, as drops during attempts are. If the link is gone
   * although the device counts as connected, that happened: it's handled as the drop it was, with its own reason when
   * the drop was seen.
   */
  private suspend fun catchMissedDrop(id: DeviceId) {
    if (source.isConnected(id)) return
    val error = BleError(BleError.Code.DISCONNECTED, "The connection dropped as it was established", deviceId = id)
    val drop =
      lock.withLock {
        val entry = devices[id]
        if (entry?.state != ConnectionState.CONNECTED) return
        (entry.missedDrop ?: Disconnect(DisconnectReason.FAILED, error)).also { entry.missedDrop = null }
      }
    handle(PlatformDisconnect(id, drop))
  }

  // State, with the lock held

  private fun emit(id: DeviceId, entry: Entry) {
    changes.tryEmit(snapshot(id, entry))
  }

  private fun emit(id: DeviceId) {
    changes.tryEmit(snapshot(id))
  }

  private fun snapshot(id: DeviceId): ConnectionChange =
    devices[id]?.let { snapshot(id, it) }
      ?: remembered[id]?.let { ConnectionChange(id, it.name, ConnectionState.DISCONNECTED, null, it) }
      ?: ConnectionChange(id, null, ConnectionState.DISCONNECTED, null)

  private fun snapshot(id: DeviceId, entry: Entry): ConnectionChange {
    val saved = remembered[id]
    return ConnectionChange(id, entry.name ?: saved?.name, entry.state, entry.lastDisconnect, saved)
  }
}
