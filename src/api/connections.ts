// The connection store and the device handle. One native listener feeds the store for the app's lifetime, so a
// handle's fields read synchronously and every handle for an ID agrees.
import {
  Connection,
  type CharacteristicProperty,
  type ConnectionPriority,
  type ConnectionState,
  type DisconnectReason,
  type NativeAndroidConnectionOptions,
  type NativeConnectionChange,
  type ServiceCacheRefresh,
} from '../specs/Connection.nitro'
import { Platform } from 'react-native'
import { Bonding, type BondState } from '../specs/Bonding.nitro'
import { Gatt } from '../specs/Gatt.nitro'
import { BleError, toBleError, type BleErrorCode } from './BleError'
import { prepare, type PrepareOptions } from './prepare'

export type { BondState, CharacteristicProperty, ConnectionPriority, ConnectionState, DisconnectReason, ServiceCacheRefresh }

export interface CreateBondOptions {
  /**
   * A characteristic that needs an encrypted connection, so reading it starts pairing: iOS has no call to pair and
   * shows its dialog only when the device asks for encryption. Required on both platforms, so one call works on both.
   */
  trigger: { service: string; characteristic: string }
}

/** The last time a device disconnected, and why. `error` is set for every reason but `requested`. */
export interface LastDisconnect {
  reason: DisconnectReason
  error?: BleError
}

/** A device's connection, as listeners see it. */
export interface ConnectionChange {
  state: ConnectionState
  lastDisconnect?: LastDisconnect
}

/** Android's connection workarounds. All on by default; iOS ignores them. */
export interface AndroidConnectionOptions {
  /** Retry GATT status 133 and similar failures that pass on their own. */
  retryTransientErrors?: boolean
  /** Close the GATT client after a disconnection; a leaked client causes later failures. */
  closeGattOnDisconnect?: boolean
  /** Discover services only once pairing has finished. */
  waitForBonding?: boolean
  /** Milliseconds to wait before discovery on a bonded device; `0` for none. Default 600. */
  discoveryDelay?: number
  /** High connection priority until the device is ready, then balanced. */
  highPriorityDuringSetup?: boolean
  /** When to refresh Android's cache of the device's services. Default `onFailure`. */
  refreshServiceCache?: ServiceCacheRefresh
  /**
   * The MTU to ask for once connected, so writes without response carry more than 20 bytes. Default 517, the most
   * Bluetooth allows; `0` keeps 23. iOS negotiates by itself.
   */
  mtu?: number
}

export interface ConnectOptions extends PrepareOptions {
  /** Give up after this many milliseconds; `0` to wait until the device appears. Default 30,000. */
  timeout?: number
  /** Remember the device once connected, so `ble.connect()` finds it after a relaunch. Default `true`. */
  remember?: boolean
  /**
   * Connect again by itself when the connection drops without the app asking: out of range, the device ending the
   * connection, Bluetooth going off. The state is `reconnecting` meanwhile; `disconnect()` and `forget()` stop it.
   * Default `true`, or what `ble.configure({ autoReconnect })` set. A later `connect()` on a device that's
   * connected replaces `autoReconnect` and `reconnectTimeout`, with the defaults for any it leaves out; one on a
   * device that's connecting or reconnecting joins that attempt, which keeps the options it started with.
   */
  autoReconnect?: boolean
  /**
   * Stop reconnecting this many milliseconds after a drop; the state is then `disconnected`, and `lastDisconnect`
   * still says why the connection dropped. `0` keeps trying for as long as it takes, which is the default, or what
   * `ble.configure({ reconnectTimeout })` set. Ignored when `autoReconnect` is `false`.
   */
  reconnectTimeout?: number
  /** This connection's Android workarounds, over those set with `ble.configure({ android })`. */
  android?: AndroidConnectionOptions
}

export interface Characteristic {
  /** Full lowercase UUID. */
  uuid: string
  properties: CharacteristicProperty[]
  /** Its descriptors' full lowercase UUIDs; only with `getServices({ descriptors: true })`. */
  descriptors?: string[]
}

export interface GetServicesOptions {
  /**
   * Also list each characteristic's descriptors. On iOS this asks the device for them the first time, one request per
   * characteristic, so it's off by default; Android has them already.
   */
  descriptors?: boolean
}

export interface Service {
  /** Full lowercase UUID. */
  uuid: string
  characteristics: Characteristic[]
}

export const defaultConnectTimeout = 30_000

/** How connections reconnect unless their own options say otherwise; `ble.configure()` changes it. */
export const reconnectDefaults = { autoReconnect: true, reconnectTimeout: 0 }

/** Checks a `reconnectTimeout`, in milliseconds; `0` for no limit. */
export function checkedReconnectTimeout(timeout: number): number {
  if (!(Number.isFinite(timeout) && timeout >= 0)) {
    throw new RangeError(`reconnectTimeout must be 0 or more milliseconds, got ${timeout}`)
  }
  return Math.round(timeout)
}

/** How long a read or a write waits for the device by default. */
export const defaultOperationTimeout = 10_000

export interface OperationOptions {
  /** Give up after this many milliseconds. Default 10,000. */
  timeout?: number
  /**
   * Cancels the operation when aborted: it rejects with `cancelled`, at once. Still queued behind other operations
   * on the device, it's never sent; already sent, the device's answer is dropped. A chunked write stops between
   * chunks, so the device may have received some of them.
   */
  signal?: AbortSignal
}

export interface SubscribeOptions {
  /**
   * Called when switching notifications back on after a reconnect failed, such as when the device now wants
   * pairing. The subscription stays and Bonded tries again after the next reconnect. A disconnect itself isn't an
   * error: connection listeners report it.
   */
  onError?: (error: BleError) => void
  /** Called once when Bonded removed the subscription itself, because the app forgot the device. */
  onEnd?: () => void
}

export interface WriteOptions extends OperationOptions {
  /**
   * Write without asking the device to confirm. Faster; resolves once the phone has sent the value. A value longer
   * than the device's maximum write length rejects with `valueTooLong`; Bonded never splits it.
   */
  withoutResponse?: boolean
}

/** One device's connection, as the store keeps it. Replaced, never changed, so hooks can compare it. */
export interface DeviceConnection extends ConnectionChange {
  id: string
  name?: string
  isRemembered: boolean
  /** How the device was found; kept while it's remembered, to find it again when its ID changes. */
  identity?: DeviceIdentity
  /** Milliseconds since the Unix epoch; set while the device is remembered. */
  lastConnectedAt?: number
}

/** How a device was found: its advertised name, services and manufacturer company ID. */
export interface DeviceIdentity {
  name?: string
  services: string[]
  companyId?: number
}

/** Calls each listener with every known device's current connection, then every change. */
class ConnectionStore {
  private readonly devices = new Map<string, DeviceConnection>()
  private readonly names = new Map<string, string>()
  /** What scans saw of each device, passed to `connect()` so a remembered device can be found again. */
  private readonly identities = new Map<string, DeviceIdentity>()
  /** Devices known only by a name a scan saw, kept so reading one twice returns the same object. */
  private readonly named = new Map<string, DeviceConnection>()
  private readonly listeners = new Set<(connection: DeviceConnection) => void>()
  /** Counts each device's `disconnect()` and `forget()` calls, so work in JavaScript can see it was cancelled. */
  private readonly cancellations = new Map<string, number>()
  private registration: Promise<void> | undefined
  private isListening = false
  private hasLoaded = false
  private readonly loadListeners = new Set<() => void>()
  private list: DeviceConnection[] = []

  /**
   * Starts the native listener once; resolves when it's registered and has reported the current state. A failure
   * isn't kept, so the next call tries again.
   */
  start(): Promise<void> {
    this.registration ??= this.load().catch((error: unknown) => {
      this.registration = undefined
      this.markLoaded()
      throw error
    })
    return this.registration
  }

  private async load(): Promise<void> {
    if (!this.isListening) {
      await Connection.addListener((change) => this.apply(change))
      this.isListening = true
    }
    // The listener's first reports can arrive after its registration resolves; the snapshot can't. A device the
    // listener already reported is newer than the snapshot, so only the others are taken from it.
    const current = await Connection.getConnections()
    current.filter((change) => !this.devices.has(change.id)).forEach((change) => this.apply(change))
    this.markLoaded()
  }

  /** A failed load counts too, so a screen waiting for the devices goes on with none instead of waiting for good. */
  private markLoaded(): void {
    if (this.hasLoaded) return
    this.hasLoaded = true
    this.loadListeners.forEach((listener) => listener())
  }

  /** Starts the listener for a synchronous read; a failure shows up on the next awaited call instead. */
  private startQuietly(): void {
    this.start().catch(() => {})
  }

  get(id: string): DeviceConnection | undefined {
    this.startQuietly()
    return this.devices.get(id) ?? this.named.get(id)
  }

  /** Every known device, in a list that's replaced on every change. */
  all(): DeviceConnection[] {
    this.startQuietly()
    return this.list
  }

  /** Whether loading the known devices, remembered ones included, has finished since the app started. */
  isLoaded(): boolean {
    this.startQuietly()
    return this.hasLoaded
  }

  /** Calls `listener` when loading finishes; one added after that isn't called. */
  onLoaded(listener: () => void): { remove(): void } {
    this.startQuietly()
    this.loadListeners.add(listener)
    return { remove: () => this.loadListeners.delete(listener) }
  }

  subscribe(listener: (connection: DeviceConnection) => void): { remove(): void } {
    this.startQuietly()
    this.listeners.add(listener)
    this.devices.forEach(listener)
    return { remove: () => this.listeners.delete(listener) }
  }

  /** A name a scan saw, so a handle shows it before the device has connected. */
  /** What a scan saw of a device: its name, so a handle shows it before connecting, and its identity. */
  rememberScan(id: string, scanned: { name?: string; serviceUuids: string[]; manufacturerData?: { companyId: number } }): void {
    this.identities.set(id, {
      name: scanned.name,
      services: scanned.serviceUuids,
      companyId: scanned.manufacturerData?.companyId,
    })
    if (scanned.name != null) this.rememberName(id, scanned.name)
  }

  cancel(id: string): void {
    this.cancellations.set(id, this.cancelCount(id) + 1)
  }

  cancelCount(id: string): number {
    return this.cancellations.get(id) ?? 0
  }

  /** The identity scans saw, if any. */
  scannedIdentity(id: string): DeviceIdentity | undefined {
    return this.identities.get(id)
  }

  rememberName(id: string, name: string): void {
    if (this.names.get(id) === name) return
    this.names.set(id, name)
    const known = this.devices.get(id)
    if (known == null) {
      this.named.set(id, { id, name, state: 'disconnected', isRemembered: false })
      this.listeners.forEach((listener) => listener(this.named.get(id)!))
    } else if (known.name == null) {
      this.set({ ...known, name })
    }
  }

  private apply(change: NativeConnectionChange): void {
    this.set({
      id: change.id,
      name: change.name ?? this.names.get(change.id),
      state: change.state,
      lastDisconnect: change.reason == null ? undefined : { reason: change.reason, error: errorOf(change) },
      isRemembered: change.isRemembered,
      identity: change.identity,
      lastConnectedAt: change.lastConnectedAt,
    })
  }

  private set(connection: DeviceConnection): void {
    this.devices.set(connection.id, connection)
    this.list = [...this.devices.values()]
    this.listeners.forEach((listener) => listener(connection))
  }
}

function errorOf(change: NativeConnectionChange): BleError | undefined {
  if (change.errorCode == null) return undefined
  return new BleError(change.errorCode as BleErrorCode, change.errorMessage ?? 'Disconnected', {
    platformCode: change.platformCode,
    deviceId: change.id,
  })
}

export const connectionStore = new ConnectionStore()

export function toNativeAndroid(options: AndroidConnectionOptions | undefined): NativeAndroidConnectionOptions | undefined {
  if (options == null) return undefined
  const delay = options.discoveryDelay
  if (delay != null && !(Number.isFinite(delay) && delay >= 0)) {
    throw new RangeError(`android.discoveryDelay must be 0 or more milliseconds, got ${delay}`)
  }
  const mtu = options.mtu
  if (mtu != null && !(Number.isInteger(mtu) && (mtu === 0 || (mtu >= 23 && mtu <= 517)))) {
    throw new RangeError(`android.mtu must be 0 or a whole number from 23 to 517, got ${mtu}`)
  }
  return {
    retryTransientErrors: options.retryTransientErrors,
    closeGattOnDisconnect: options.closeGattOnDisconnect,
    waitForBonding: options.waitForBonding,
    discoveryDelayMs: delay,
    highPriorityDuringSetup: options.highPriorityDuringSetup,
    refreshServiceCache: options.refreshServiceCache,
    mtu: options.mtu,
  }
}

/** Subscriptions being removed natively, per device and characteristic. */
const unsubscribing = new Map<string, Promise<void>>()

/**
 * A device, addressed by its ID. The handle holds only the ID and reads the live state, so it never goes stale
 * and every handle for an ID agrees. Create one anywhere with `ble.device(id)`.
 */
export class Device {
  constructor(readonly id: string) {}

  /** The name a scan or the platform last saw. */
  get name(): string | undefined {
    return connectionStore.get(this.id)?.name
  }

  get connectionState(): ConnectionState {
    return connectionStore.get(this.id)?.state ?? 'disconnected'
  }

  get lastDisconnect(): LastDisconnect | undefined {
    return connectionStore.get(this.id)?.lastDisconnect
  }

  /** Whether Bonded remembers the device, so `ble.connect()` finds it after a relaunch. */
  get isRemembered(): boolean {
    return connectionStore.get(this.id)?.isRemembered ?? false
  }

  /** Disconnects the device and forgets it. The system's pairing stays. */
  forget(): Promise<void> {
    connectionStore.cancel(this.id)
    return Connection.forget(this.id)
  }

  /**
   * Connects and discovers the device's services; resolves once it's ready. Waits for the device to advertise,
   * so no scan is needed for a device seen before. Resolves at once when already connected and shares a running
   * attempt. Unless switched off, first asks for permission and to turn Bluetooth on. Rejects with a `BleError`
   * (`timeout` after 30 s by default, `cancelled` when `disconnect()` is called meanwhile).
   *
   * Once connected, the device stays connected: when the connection drops without the app asking, Bonded connects
   * again by itself (`autoReconnect`), and switches the subscriptions back on. A first attempt that fails isn't
   * retried. While `reconnecting`, `connect()` waits for the reconnection, up to its own `timeout`; when that runs
   * out it rejects with `timeout` and Bonded keeps reconnecting.
   */
  async connect(options: ConnectOptions = {}): Promise<void> {
    const timeout = options.timeout ?? defaultConnectTimeout
    if (!(Number.isFinite(timeout) && timeout >= 0)) {
      throw new RangeError(`timeout must be 0 or more milliseconds, got ${timeout}`)
    }
    const android = toNativeAndroid(options.android)
    const autoReconnect = options.autoReconnect ?? reconnectDefaults.autoReconnect
    const reconnectTimeoutMs = checkedReconnectTimeout(options.reconnectTimeout ?? reconnectDefaults.reconnectTimeout)
    await connectionStore.start()
    await prepare(options)
    try {
      const identity = connectionStore.scannedIdentity(this.id)
      await Connection.connect(this.id, {
        timeoutMs: Math.round(timeout),
        remember: options.remember !== false,
        autoReconnect,
        reconnectTimeoutMs,
        identity,
        android,
      })
    } catch (error) {
      throw toBleError(error, 'connect')
    }
  }

  /**
   * Disconnects, or cancels a connection attempt, also one `ble.connect()` is still finding, and stops reconnecting;
   * resolves once disconnected.
   */
  disconnect(): Promise<void> {
    connectionStore.cancel(this.id)
    return Connection.disconnect(this.id)
  }

  /**
   * The services discovered when the device connected. With `{ descriptors: true }`, each characteristic also lists
   * its descriptors. Rejects with `notConnected` while the device isn't connected.
   */
  async getServices(options: GetServicesOptions = {}): Promise<Service[]> {
    try {
      return await Connection.getServices(this.id, options.descriptors === true)
    } catch (error) {
      throw toBleError(error, 'getServices')
    }
  }

  /**
   * Reads a characteristic's value. The device must be connected; otherwise it rejects at once with `notConnected`.
   * Rejects with `characteristicNotFound` for a UUID the device doesn't have, `unsupported` when the characteristic
   * can't be read, `timeout` after 10 s by default, `pairingRequired` or `gattError` when the device refuses.
   */
  async read(service: string, characteristic: string, options: OperationOptions = {}): Promise<ArrayBuffer> {
    this.requireConnected('read')
    try {
      const timeoutMs = operationTimeout(options)
      return await cancellable(options.signal, 'read', this.id, (operation) =>
        Gatt.read(this.id, service, characteristic, timeoutMs, operation)
      )
    } catch (error) {
      throw toBleError(error, 'read', this.id)
    }
  }

  /**
   * Writes a value, waiting for the device to confirm unless `withoutResponse`. Values up to 512 bytes go as a long
   * write when they need to. The device must be connected; otherwise it rejects at once with `notConnected`. Also
   * rejects with `valueTooLong`, `characteristicNotFound`, `unsupported`, `timeout`, `pairingRequired` or `gattError`.
   */
  async write(service: string, characteristic: string, value: ArrayBuffer | Uint8Array, options: WriteOptions = {}): Promise<void> {
    const operation = options.withoutResponse === true ? 'write without response' : 'write'
    this.requireConnected(operation)
    const buffer = value instanceof Uint8Array ? copyToBuffer(value) : value
    try {
      const timeoutMs = operationTimeout(options)
      await cancellable(options.signal, operation, this.id, (token) =>
        Gatt.write(this.id, service, characteristic, buffer, options.withoutResponse !== true, timeoutMs, token)
      )
    } catch (error) {
      throw toBleError(error, operation, this.id)
    }
  }

  /**
   * Subscribes to the characteristic's notifications (or indications; Bonded picks) and resolves once the device
   * switched them on. `onValue` gets each value in order. The subscription lives until `remove()`, across
   * disconnects: after every reconnect Bonded switches notifications back on, and `onValue` keeps firing. One
   * subscription per characteristic: a second rejects with `alreadySubscribed`. The device must be connected;
   * otherwise it rejects at once with `notConnected`. `forget()` removes the device's subscriptions.
   *
   * `remove()` ends the subscription and switches notifications off. `detach()` only stops calling `onValue` and keeps
   * the subscription: notifications stay on, values wait natively, and the next `subscribe` on the characteristic
   * gets them in order, then the new ones. A value already on its way still reaches `onValue`. Either ends this handle.
   * Detach only when something subscribes again soon: until then the device keeps sending, and Bonded keeps up to 1 MB
   * of values per characteristic. To stop for good, use `remove()`.
   */
  async subscribe(
    service: string,
    characteristic: string,
    onValue: (value: ArrayBuffer) => void,
    options: SubscribeOptions = {}
  ): Promise<{ remove(): void; detach(): void }> {
    this.requireConnected('subscribe')
    const deviceId = this.id
    const key = `${deviceId}\n${service.toLowerCase()}\n${characteristic.toLowerCase()}`
    let isRemoved = false
    // Set while detaching: native's onEnd then says every value on its way has arrived, not that the device was forgotten.
    let onDetached: (() => void) | undefined
    let id: number
    try {
      // Removing or detaching a subscription finishes natively a moment later; subscribing again waits for it.
      await unsubscribing.get(key)
      id = await Gatt.subscribe(
        deviceId,
        service,
        characteristic,
        (values) => {
          if (!isRemoved) values.forEach(onValue)
        },
        (message) => {
          const error = toBleError(new Error(message), 'subscribe', deviceId)
          if (!isRemoved && error instanceof BleError) options.onError?.(error)
        },
        () => {
          if (isRemoved) return
          isRemoved = true
          if (onDetached != null) onDetached()
          else options.onEnd?.()
        }
      )
    } catch (error) {
      throw toBleError(error, 'subscribe', deviceId)
    }
    let isEnding = false
    const end = (ending: Promise<void>) => {
      isEnding = true
      unsubscribing.set(key, ending)
      void ending.then(() => {
        if (unsubscribing.get(key) === ending) unsubscribing.delete(key)
      })
    }
    return {
      remove() {
        if (isRemoved || isEnding) return
        isRemoved = true
        end(Gatt.unsubscribe(id).catch(() => {}))
      },
      detach() {
        if (isRemoved || isEnding) return
        end(
          new Promise<void>((resolve) => {
            onDetached = resolve
            Gatt.detach(id).catch(() => {
              isRemoved = true
              resolve()
            })
          })
        )
      },
    }
  }

  /**
   * Reads a descriptor's value, such as a characteristic's user description (2901). Bonded finds the characteristic's
   * descriptors itself the first time. The device must be connected; otherwise it rejects at once with `notConnected`.
   * Rejects with `characteristicNotFound`, `descriptorNotFound` (naming the descriptors the characteristic has),
   * `timeout` after 10 s by default, `pairingRequired` or `gattError` when the device refuses.
   */
  async readDescriptor(service: string, characteristic: string, descriptor: string, options: OperationOptions = {}): Promise<ArrayBuffer> {
    this.requireConnected('readDescriptor', 'read a descriptor')
    try {
      const timeoutMs = operationTimeout(options)
      return await cancellable(options.signal, 'readDescriptor', this.id, (operation) =>
        Gatt.readDescriptor(this.id, service, characteristic, descriptor, timeoutMs, operation)
      )
    } catch (error) {
      throw toBleError(error, 'readDescriptor', this.id)
    }
  }

  /**
   * Writes a descriptor's value and resolves once the device confirmed. The notification descriptor (2902) is
   * Bonded's: writing it rejects with `unsupported`; `subscribe()` switches notifications on and off. Values up to 512
   * bytes. The device must be connected; otherwise it rejects at once with `notConnected`. Also rejects with
   * `characteristicNotFound`, `descriptorNotFound`, `valueTooLong`, `timeout`, `pairingRequired` or `gattError`.
   */
  async writeDescriptor(
    service: string,
    characteristic: string,
    descriptor: string,
    value: ArrayBuffer | Uint8Array,
    options: OperationOptions = {}
  ): Promise<void> {
    this.requireConnected('writeDescriptor', 'write a descriptor')
    const buffer = value instanceof Uint8Array ? copyToBuffer(value) : value
    try {
      const timeoutMs = operationTimeout(options)
      await cancellable(options.signal, 'writeDescriptor', this.id, (operation) =>
        Gatt.writeDescriptor(this.id, service, characteristic, descriptor, buffer, timeoutMs, operation)
      )
    } catch (error) {
      throw toBleError(error, 'writeDescriptor', this.id)
    }
  }

  /**
   * Cuts `data` to the maximum write length and writes the chunks in order, as one operation: no other read or write
   * on the device gets between them, so firmware that puts them back together can rely on that. Waits for the
   * device to confirm each chunk unless `withoutResponse`; the timeout applies to each chunk, from when it's sent. Empty data resolves
   * without sending anything. Stops at the first chunk that fails and rejects with its error plus `chunkIndex`
   * (counting from 0), `chunkCount` and `sentLength`, the bytes sent before it (confirmed by the device unless `withoutResponse`). The device must be
   * connected; otherwise it rejects at once with `notConnected`.
   */
  async writeChunked(service: string, characteristic: string, data: ArrayBuffer | Uint8Array, options: WriteOptions = {}): Promise<void> {
    this.requireConnected('writeChunked')
    const buffer = data instanceof Uint8Array ? copyToBuffer(data) : data
    try {
      const timeoutMs = operationTimeout(options)
      await cancellable(options.signal, 'writeChunked', this.id, (operation) =>
        Gatt.writeChunked(this.id, service, characteristic, buffer, options.withoutResponse !== true, timeoutMs, operation)
      )
    } catch (error) {
      throw toBleError(error, 'writeChunked', this.id)
    }
  }

  /**
   * The most one write carries without being split, in bytes: the connection's MTU minus 3, and never more than 512,
   * the longest value Bluetooth allows. The phone and the device agree on the MTU each time they connect, so the length
   * differs between devices and phones; read it while connected. A write with response still takes up to 512 bytes
   * as a long write. Rejects with `notConnected` while the device isn't
   * connected.
   */
  async getMaxWriteLength(): Promise<number> {
    this.requireConnected('getMaxWriteLength')
    try {
      return await Gatt.getMaxWriteLength(this.id)
    } catch (error) {
      throw toBleError(error, 'getMaxWriteLength', this.id)
    }
  }

  /**
   * The connected device's signal strength in dBm: closer to 0 is stronger, such as -50 next to the phone and -90
   * near the edge of range. Rejects with `notConnected` while the device isn't connected and `timeout` after 10 s by
   * default. In components, `useRssi()` reads it on an interval.
   */
  async readRssi(options: OperationOptions = {}): Promise<number> {
    this.requireConnected('readRssi')
    try {
      const timeoutMs = operationTimeout(options)
      return await cancellable(options.signal, 'readRssi', this.id, (operation) => Gatt.readRssi(this.id, timeoutMs, operation))
    } catch (error) {
      throw toBleError(error, 'readRssi', this.id)
    }
  }

  /**
   * Pairs with the device and resolves once encrypted reads of the trigger work; at once when already paired. iOS
   * reads the trigger, which shows the system's pairing dialog; Android bonds, then reads the trigger to confirm.
   * Settles on the system's outcome, so there's no timeout to set; Android gives up on a pairing that never reports
   * after 120 seconds with `timeout`. The device must be connected; otherwise it
   * rejects at once with `notConnected`. Rejects with `pairingRequired` when the user declines or pairing fails,
   * `characteristicNotFound` or `unsupported` for a trigger the device doesn't have or that can't be read. After the
   * user declined, iOS doesn't ask again on that connection: it rejects at once with `pairingRequired` until the device
   * has disconnected and connected again.
   */
  async createBond(options: CreateBondOptions): Promise<void> {
    this.requireConnected('createBond', 'pair')
    try {
      await Bonding.createBond(this.id, options.trigger.service, options.trigger.characteristic)
    } catch (error) {
      throw toBleError(error, 'createBond', this.id)
    }
  }

  /** Calls that work on Android only. On iOS each rejects with `unsupported`, as iOS doesn't let apps see bonds. */
  get android(): AndroidDevice {
    return new AndroidDevice(this.id)
  }

  /** `action` is how the message words `operation`, when its name doesn't read as plain words. */
  private requireConnected(operation: string, action = operation): void {
    const state = this.connectionState
    if (state === 'connected') return
    const fix = state === 'reconnecting' ? `wait until it's connected again before you ${action}` : `connect it before you ${action}`
    throw new BleError('notConnected', `The device is ${state}; ${fix}.`, {
      deviceId: this.id,
      operation,
    })
  }

  /** Calls `onChange` with the device's current connection, then every change. In components, prefer `useDevice()`. */
  onConnectionStateChange(onChange: (change: ConnectionChange) => void): { remove(): void } {
    return connectionStore.subscribe((connection) => {
      if (connection.id === this.id) onChange({ state: connection.state, lastDisconnect: connection.lastDisconnect })
    })
  }
}

// Random per load: native code outlives a JavaScript reload, and an operation from before it may still be running.
let nextOperation = Math.floor(Math.random() * 2 ** 40)

/**
 * Starts a GATT operation that `signal` can cancel: aborted, it rejects with `cancelled` at once and tells native code,
 * which takes the operation out of the device's queue, or drops its answer when it's already sent.
 */
function cancellable<T>(
  signal: AbortSignal | undefined,
  operation: string,
  deviceId: string,
  start: (operation: number | undefined) => Promise<T>
): Promise<T> {
  if (signal == null) return start(undefined)
  const cancelled = () => new BleError('cancelled', `The app cancelled the ${operation}`, { operation, deviceId })
  if (signal.aborted) return Promise.reject(cancelled())
  const token = nextOperation++
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => {
      Gatt.cancel(token)
      reject(cancelled())
    }
    signal.addEventListener('abort', onAbort)
    let started: Promise<T>
    try {
      started = start(token)
    } catch (error) {
      signal.removeEventListener('abort', onAbort)
      reject(error)
      return
    }
    started.then(resolve, reject).finally(() => signal.removeEventListener('abort', onAbort))
  })
}

function operationTimeout(options: OperationOptions): number {
  const timeout = options.timeout ?? defaultOperationTimeout
  if (!(Number.isFinite(timeout) && timeout > 0)) throw new RangeError(`timeout must be more than 0 milliseconds, got ${timeout}`)
  return Math.round(timeout)
}

/** The bytes a view covers, as their own buffer: a view can cover part of a larger one. */
function copyToBuffer(view: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(view.byteLength)
  copy.set(view)
  return copy.buffer
}

/**
 * A device's Android-only calls, as `device.android`. On iOS the promises reject with `unsupported` and
 * `onBondStateChange` throws it: iOS doesn't let apps see or remove bonds, the user removes a device in Settings ›
 * Bluetooth, and iOS has no Companion Device Manager.
 */
export class AndroidDevice {
  constructor(readonly id: string) {}

  /**
   * Asks Android how often the phone and the device exchange packets: `high` is faster and uses more power, `lowPower`
   * the opposite, `balanced` is Android's default. Kept through reconnections, also after the app restarts; a new
   * `connect()` starts at `balanced`. Rejects with `notConnected` while the device isn't connected, and with
   * `unsupported` on iOS.
   */
  async requestConnectionPriority(priority: ConnectionPriority): Promise<void> {
    try {
      await Connection.requestConnectionPriority(this.id, priority)
    } catch (error) {
      throw toBleError(error, 'requestConnectionPriority', this.id)
    }
  }

  /** Whether Android has a bond with the device: `bonded`, `bonding` or `none`. The device needn't be connected. */
  async getBondState(): Promise<BondState> {
    try {
      return await Bonding.getBondState(this.id)
    } catch (error) {
      throw toBleError(error, 'getBondState', this.id)
    }
  }

  /**
   * Removes Android's bond with the device and resolves once Android reports none. It first disconnects as
   * `disconnect()` does, also cancelling a connection attempt or reconnection, since Android drops the link along with
   * the bond. Uses a hidden Android API, so it's best-effort: where Android doesn't allow it, it rejects with
   * `unsupported`. `forget()` keeps the bond; this is the explicit way to remove it.
   */
  async removeBond(): Promise<void> {
    try {
      // Ended by the app, the link Android drops isn't a drop to reconnect from. Not skipped for a device that looks
      // disconnected: before the connections have loaded, or while one waits to be restored, it may still connect.
      if (Platform.OS === 'android') await new Device(this.id).disconnect()
      await Bonding.removeBond(this.id)
    } catch (error) {
      throw toBleError(error, 'removeBond', this.id)
    }
  }

  /**
   * Shows Android's Companion Device Manager dialog for the device and resolves once the user allowed it; at once when
   * it's already associated. The device must be nearby and advertising. Associated, it wakes the app when it comes
   * near, even after the user swiped the app away (Android 12 and later), and Bonded continues the connection.
   * Rejects with `cancelled` when the user declines. `forget()` ends the association too.
   */
  async associate(): Promise<void> {
    try {
      await Bonding.associate(this.id)
    } catch (error) {
      throw toBleError(error, 'associate', this.id)
    }
  }

  /** Whether the app has an association with the device, from `associate()` until `disassociate()` or `forget()`. */
  async isAssociated(): Promise<boolean> {
    try {
      return await Bonding.isAssociated(this.id)
    } catch (error) {
      throw toBleError(error, 'isAssociated', this.id)
    }
  }

  /** Ends the device's association with the app; resolves at once when there's none. */
  async disassociate(): Promise<void> {
    try {
      await Bonding.disassociate(this.id)
    } catch (error) {
      throw toBleError(error, 'disassociate', this.id)
    }
  }

  /**
   * Calls `onChange` with the bond state now, then every change. Returns `{ remove() }`. `onError` hears why
   * listening couldn't start, such as `unauthorized` without the Bluetooth permission.
   */
  onBondStateChange(onChange: (state: BondState) => void, options: { onError?: (error: BleError) => void } = {}): { remove(): void } {
    if (Platform.OS !== 'android') {
      throw new BleError('unsupported', "device.android.onBondStateChange() works on Android only. iOS doesn't let apps see bonds.", {
        deviceId: this.id,
        operation: 'onBondStateChange',
      })
    }
    let isRemoved = false
    let listener: number | undefined
    Bonding.addBondStateListener(this.id, (state) => {
      if (!isRemoved) onChange(state)
    }).then(
      (id) => {
        if (isRemoved) Bonding.removeBondStateListener(id)
        else listener = id
      },
      (failure: unknown) => {
        const error = toBleError(failure, 'onBondStateChange', this.id)
        if (!isRemoved && error instanceof BleError) options.onError?.(error)
      }
    )
    return {
      remove() {
        if (isRemoved) return
        isRemoved = true
        if (listener != null) Bonding.removeBondStateListener(listener)
      },
    }
  }
}
