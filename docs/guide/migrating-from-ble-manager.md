# Migrating from react-native-ble-manager

Bonded does what most apps use react-native-ble-manager for, with a different shape: a handle per device instead of
an ID on every call, a callback per subscription instead of one global event, values as `ArrayBuffer` instead of
`number[]`, and reconnection, permissions and background restore built in. Most migrations remove code.

An Expo app needs a development build, and on iOS an experimental setup: see [Expo](./expo.md).

## What you can delete

- **`BleManager.start()`.** There's nothing to start: import `ble` and use it anywhere.
- **Your reconnection loop.** `onDisconnectPeripheral` followed by `connect` goes: Bonded connects again by itself
  after a drop (`autoReconnect`, on by default), and the state is `reconnecting` meanwhile.
- **`startNotification()` again after a reconnect.** A subscription lives until `remove()`, across disconnects;
  Bonded switches notifications back on after every reconnect.
- **`retrieveServices()` before reading or writing.** `connect()` discovers the services before it resolves.
- **Routing `onDidUpdateValueForCharacteristic` by peripheral and characteristic.** Each subscription has its own
  callback, which gets only its characteristic's values.
- **Your own connect timer on iOS.** ble-manager's `connect()` never gives up there; Bonded's stops after 30 s by
  default, and `timeout: 0` waits without a limit on both platforms.
- **Permission requests.** Bonded asks for the Bluetooth permissions when you scan or connect, or earlier with
  `ble.requestPermissions()`; `PermissionsAndroid` and react-native-permissions aren't needed for Bluetooth.
- **`requestMTU()` and `maxByteSize`.** On Android Bonded asks for the largest MTU as it connects; iOS negotiates by
  itself. `writeChunked()` cuts data to what one write really carries, not to 20 bytes.
- **`restoreIdentifierKey`.** With `bluetooth-central` in `Info.plist`, Bonded restores by itself, and continues the
  connections the app didn't end after any restart. See [In the background](./background.md).

## Side by side

ble-manager's events are listed by their current names (`onDiscoverPeripheral(…)`); older versions take the same
events as `BleManagerDiscoverPeripheral` and so on from a `NativeEventEmitter`.

| react-native-ble-manager | Bonded |
|---|---|
| `BleManager.start(options)` | `import { ble } from 'react-native-ble-bonded'`; the hooks from `'react-native-ble-bonded/hooks'` |
| `BleManager.checkState()` | `ble.getState()`: `'poweredOn'`, `'poweredOff'`… instead of `'on'`, `'off'` |
| `onDidUpdateState(listener)` | `ble.onStateChange(listener)`; in components `useBluetoothState()` |
| `BleManager.enableBluetooth()` (Android) | `ble.requestBluetoothOn()` |
| `PermissionsAndroid.requestMultiple(…)` | `ble.requestPermissions()`, or nothing: scanning and connecting ask |
| `BleManager.scan({ serviceUUIDs, seconds })` with `onDiscoverPeripheral(listener)` | `const scan = await ble.startScan({ services, timeout }, onDevice)`, `timeout` in milliseconds; in components `useScan({ services })`. Bonded reports each device once; `{ allowDuplicates: true }` reports every advertisement |
| `scan({ exactAdvertisingName })` | `startScan({ name })`; also `{ name: { startsWith } }` |
| `scan({ manufacturerData })` (Android) | `startScan({ filter: (device) => … })` on both platforms |
| `BleManager.stopScan()`, `onStopScan` | `scan.stop()`; `startScan` resolves once the scan has started |
| `BleManager.getDiscoveredPeripherals()` | the devices `onDevice` got, or `useScan()`'s list |
| `BleManager.connect(id, options)` | `await ble.device(id).connect({ timeout })` |
| `connect(id, { autoconnect: true })` (Android) | `connect({ timeout: 0 })`: waits for the device without a limit |
| `BleManager.retrieveServices(id)` | nothing to call; `device.getServices()` lists them |
| `BleManager.disconnect(id)` | `ble.device(id).disconnect()` |
| `BleManager.isPeripheralConnected(id)` | `ble.device(id).connectionState === 'connected'`, once the connections have loaded: `await ble.getConnectedDevices()` first at startup |
| `onConnectPeripheral`, `onDisconnectPeripheral` | `device.onConnectionStateChange(listener)`; in components `useDevice(id)`; why in `lastDisconnect` |
| `BleManager.getConnectedPeripherals(uuids)` | `await ble.getSystemConnectedDevices({ services: uuids })`: devices connected by the system or any app (Android ignores the services); `ble.getConnectedDevices()` for this app's own connections |
| no equivalent | `ble.getRememberedDevices()`: the devices Bonded connected to and remembers |
| `BleManager.read(id, s, c)` | `await ble.device(id).read(s, c)`: an `ArrayBuffer` |
| `BleManager.write(id, s, c, data)` | `await device.write(s, c, bytes)` |
| `BleManager.writeWithoutResponse(id, s, c, data)` | `await device.write(s, c, bytes, { withoutResponse: true })` |
| `write(id, s, c, data, maxByteSize)` | `await device.writeChunked(s, c, data)` |
| `BleManager.startNotification(id, s, c)` with `onDidUpdateValueForCharacteristic(listener)` | `const subscription = await device.subscribe(s, c, onValue, { onError })`; in components `useNotifications(device, s, c)` |
| `BleManager.stopNotification(id, s, c)` | `subscription.remove()` |
| `BleManager.readDescriptor(id, s, c, d)` | `await device.readDescriptor(s, c, d)` |
| `BleManager.writeDescriptor(id, s, c, d, data)` | `await device.writeDescriptor(s, c, d, bytes)` |
| `BleManager.requestMTU(id, mtu)` (Android) | nothing; `connect({ android: { mtu } })` to ask for another size, and `device.getMaxWriteLength()` |
| `BleManager.readRSSI(id)` | `await device.readRssi()`; in components `useRssi(device)` |
| `BleManager.requestConnectionPriority(id, priority)` (Android) | `await device.android.requestConnectionPriority('high')`, or `'balanced'`, `'lowPower'`; kept through reconnections |
| `BleManager.createBond(id, pin)` (Android) | `await device.createBond({ trigger })` on both platforms; no PIN: the system asks the user |
| `BleManager.removeBond(id)` (Android) | `await device.android.removeBond()` |
| `BleManager.getBondedPeripherals()` (Android) | `await device.android.getBondState()` for a device you know; `device.android.onBondStateChange(listener)` to follow it |
| `start({ restoreIdentifierKey })`, `onCentralManagerWillRestoreState` | `bluetooth-central` in `Info.plist` |
| no equivalent | `ble.configure({ diagnostics: { enabled: true } })`, then `ble.getDiagnostics()` |

## Values

ble-manager passes values as arrays of numbers; Bonded passes bytes:

```ts
// ble-manager
const before = await BleManager.read(id, service, characteristic) // number[]
await BleManager.write(id, service, characteristic, [1, 2, 3])

// Bonded
const after = Array.from(new Uint8Array(await ble.device(id).read(service, characteristic)))
await ble.device(id).write(service, characteristic, new Uint8Array([1, 2, 3]))
```

A `number[]` your code already builds becomes bytes with `new Uint8Array(numbers)`.

## Notifications

ble-manager sends every characteristic's values to one event, so an app subscribes and then sorts them:

```ts
// ble-manager
await BleManager.startNotification(id, service, characteristic)
const listener = BleManager.onDidUpdateValueForCharacteristic(({ peripheral, characteristic: from, value }) => {
  if (peripheral === id && from === characteristic) show(value)
})

// Bonded
const subscription = await ble.device(id).subscribe(service, characteristic, (value) => show(new Uint8Array(value)))
```

The subscription stays through disconnects and reconnects until `subscription.remove()`, and values that arrive while
JavaScript isn't running wait for it, in order.

## Errors

ble-manager rejects with a message. Bonded rejects with a `BleError` whose `code` means the same on iOS and Android
(`timeout`, `notConnected`, `pairingRequired`…), with the platform's own code in `platformCode` and a message written
for people. A disconnect reaches `onConnectionStateChange()` or `useDevice()`, with the reason in `lastDisconnect`;
`subscribe()`'s `onError` reports only that notifications couldn't be switched back on after a reconnect, or that
values waiting for the app were dropped (`valuesDropped`).

## Device IDs

The IDs are the same as ble-manager's: the Bluetooth address on Android, the identifier iOS assigns on iOS. A device
ID your app stored works with `ble.device(id).connect()`, which waits for the device to advertise, with no scan first.
Bonded remembers a device once it connected to it, not before: after the first `connect()`, `ble.connect()` and
`ble.getRememberedDevices()` find it. When iOS changes a remembered device's ID, after a network reset, Bonded finds
it again by the name and services a scan saw; for a device connected by a stored ID with no scan, it has only the name
to go by, so scan for migrated devices once.
