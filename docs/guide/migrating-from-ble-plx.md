# Migrating from react-native-ble-plx

Bonded does what most apps use react-native-ble-plx for, with a different shape: no manager object, values as
`ArrayBuffer` instead of base64, and reconnection, permissions and background restore built in. Most migrations remove
code.

Bonded has no equivalent for:

- **Expo:** Expo can't build Nitro v1 modules yet, so an Expo app can't use Bonded.
- **Cancelling one operation** (`transactionId`, `cancelTransaction()`): each operation has a `timeout` instead, and
  `remove()` ends a subscription.
- **Setting the connection priority** (`requestConnectionPriority()`): Bonded raises it while it sets a connection up.
- **Devices connected by the system or other apps** (`connectedDevices()`): Bonded lists its own connections.

## What you can delete

- **Your reconnection loop.** `onDeviceDisconnected` followed by `connectToDevice` goes: Bonded connects again by
  itself after a drop (`autoReconnect`, on by default), and the state is `reconnecting` meanwhile.
- **Monitoring again after a reconnect.** A subscription lives until `remove()`, across disconnects; Bonded switches
  notifications back on after every reconnect.
- **`discoverAllServicesAndCharacteristics()`.** `connect()` discovers the services before it resolves.
- **Permission requests.** Bonded asks for the Bluetooth permissions when you scan or connect, or earlier with
  `ble.requestPermissions()`; `PermissionsAndroid` and react-native-permissions aren't needed for Bluetooth.
- **`requestMTU()`.** On Android Bonded asks for the largest MTU as it connects; iOS negotiates by itself.
  `getMaxWriteLength()` says how much one write carries.
- **`restoreStateIdentifier` and `restoreStateFunction`.** With `bluetooth-central` in `Info.plist`, Bonded restores
  by itself, and continues the connections the app didn't end after any restart. See
  [In the background](./background.md).
- **Base64 conversion.** Reads and notifications give an `ArrayBuffer`; writes take an `ArrayBuffer` or a
  `Uint8Array`.
- **`new BleManager()` and `destroy()`.** Import `ble` and use it anywhere.

## Side by side

| react-native-ble-plx | Bonded |
|---|---|
| `new BleManager()` | `import { ble } from 'react-native-ble-bonded'`; the hooks from `'react-native-ble-bonded/hooks'` |
| `manager.state()` | `ble.getState()` |
| `manager.onStateChange(listener, true)` | `ble.onStateChange(listener)`; in components `useBluetoothState()` |
| `manager.enable()` (Android) | `ble.requestBluetoothOn()` |
| `PermissionsAndroid.requestMultiple(…)` | `ble.requestPermissions()`, or nothing: scanning and connecting ask |
| `manager.startDeviceScan(uuids, options, listener)` | `const scan = await ble.startScan({ services }, onDevice)`; in components `useScan({ services })`. Bonded's scan stops after 30 s and reports each device once; `{ timeout: 0, allowDuplicates: true }` scans like ble-plx |
| `manager.stopDeviceScan()` | `scan.stop()` |
| `manager.connectToDevice(id, { timeout })` | `await ble.device(id).connect({ timeout })` |
| `connectToDevice(id, { autoConnect: true })` | `connect({ timeout: 0 })`: waits for the device without a limit |
| `connectToDevice(id, { requestMTU })` | `connect({ android: { mtu } })`; 517 by default |
| `device.discoverAllServicesAndCharacteristics()` | nothing: `connect()` discovers |
| `device.services()`, `characteristicsForService()` | `device.getServices()` |
| `manager.cancelDeviceConnection(id)` | `ble.device(id).disconnect()` |
| `manager.isDeviceConnected(id)` | `ble.device(id).connectionState === 'connected'`, once the connections have loaded: `await ble.getConnectedDevices()` first at startup |
| `manager.onDeviceDisconnected(id, listener)` | `device.onConnectionStateChange(listener)`; in components `useDevice(id)`; why in `lastDisconnect` |
| `manager.devices(ids)` | `ids.map((id) => ble.device(id))` |
| `manager.connectedDevices(uuids)` | `ble.getConnectedDevices()`: this app's connections, connecting and reconnecting ones included; no service filter |
| no equivalent | `ble.getRememberedDevices()`: the devices Bonded connected to and remembers |
| `device.readCharacteristicForService(s, c)` | `await device.read(s, c)`: an `ArrayBuffer` |
| `device.writeCharacteristicWithResponseForService(s, c, base64)` | `await device.write(s, c, bytes)` |
| `device.writeCharacteristicWithoutResponseForService(s, c, base64)` | `await device.write(s, c, bytes, { withoutResponse: true })` |
| your own chunking loop | `await device.writeChunked(s, c, data)` |
| `device.monitorCharacteristicForService(s, c, listener)` | `await device.subscribe(s, c, onValue, { onError })`; in components `useNotifications(device, s, c)` |
| `subscription.remove()` | `subscription.remove()` |
| `transactionId`, `manager.cancelTransaction(id)` | no equivalent; each operation's `{ timeout }` |
| `device.readDescriptorForService(s, c, d)` | `await device.readDescriptor(s, c, d)` |
| `device.writeDescriptorForService(s, c, d, base64)` | `await device.writeDescriptor(s, c, d, bytes)` |
| `device.requestMTU(mtu)`, `device.mtu` | nothing; `device.getMaxWriteLength()` |
| `device.readRSSI()` | `await device.readRssi()`; in components `useRssi(device)` |
| `device.requestConnectionPriority(priority)` (Android) | no equivalent; Bonded raises the priority while it sets a connection up (`android.highPriorityDuringSetup`) |
| no equivalent | `device.createBond({ trigger })`: pairs on both platforms |
| `manager.setLogLevel(LogLevel.Verbose)` | `ble.configure({ diagnostics: { enabled: true } })`, then `ble.getDiagnostics()` |
| `new BleManager({ restoreStateIdentifier, restoreStateFunction })` | `bluetooth-central` in `Info.plist` |
| `manager.destroy()` | nothing |

## Values

ble-plx passes values as base64 strings; Bonded passes bytes:

```ts
// ble-plx
const read = await device.readCharacteristicForService(service, characteristic)
const before = Buffer.from(read.value ?? '', 'base64')
await device.writeCharacteristicWithResponseForService(service, characteristic, Buffer.from([1, 2, 3]).toString('base64'))

// Bonded
const after = new Uint8Array(await ble.device(id).read(service, characteristic))
await ble.device(id).write(service, characteristic, new Uint8Array([1, 2, 3]))
```

## Errors

Both throw a `BleError`. ble-plx's `errorCode` is a number from its `BleErrorCode` enum; Bonded's `code` is a string
that means the same on iOS and Android (`timeout`, `notConnected`, `pairingRequired`…), with the platform's own code in
`platformCode` and a message written for people.

ble-plx's monitor callback gets an error when the device disconnects. In Bonded a subscription outlives disconnects:
a disconnect reaches `onConnectionStateChange()` or `useDevice()`, and `subscribe()`'s `onError` reports only that
notifications couldn't be switched back on after a reconnect, or that values waiting for the app were dropped
(`valuesDropped`).

## Device IDs

The IDs are the same as ble-plx's: the Bluetooth address on Android, the identifier iOS assigns on iOS. A device ID
your app stored works with `ble.device(id).connect()`, which waits for the device to advertise, with no scan first.
Bonded remembers a device once it connected to it, not before: after the first `connect()`, `ble.connect()` and
`ble.getRememberedDevices()` find it. When iOS changes a remembered device's ID, after a network reset, Bonded finds
it again by the name and services a scan saw; for a device connected by a stored ID with no scan, it has only the name
to go by, so scan for migrated devices once.
