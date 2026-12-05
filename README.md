# react-native-ble-bonded

Bluetooth Low Energy for React Native, built for connections that stay up.

> **Status: preview (`0.1.0-beta.1`).** [This preview](#this-preview) lists what's in it; the API may still change
> before 0.1. Feedback and bug reports are welcome in [issues](https://github.com/devsilk-software/react-native-ble-bonded/issues).

Maintained by [Albert Liberski](https://github.com/aliberski) ([Devsilk](https://github.com/devsilk-software)), a former maintainer of
react-native-ble-plx.

## Built on

- **[Nitro Modules](https://nitro.margelo.com):** calls go straight from JavaScript to Swift and Kotlin through JSI,
  on the New Architecture. The Swift and Kotlin interfaces are generated from one TypeScript spec, so the JavaScript
  and native sides can't drift apart.
- **Swift Package Manager on iOS:** the library is a Swift package and builds with React Native's Swift Package
  Manager support, without CocoaPods.
- **Swift 6 and Kotlin coroutines:** the native code passes Swift 6's strict concurrency checks on iOS and uses
  coroutines on Android, with the same structure and the same behaviours on both.

## Requirements

| | Minimum |
|---|---|
| React Native | 0.88, New Architecture (the old architecture isn't supported) |
| Nitro Modules | `react-native-nitro-modules` and `nitro-core` `1.0.0-alpha.nightly.136.gdb81de61bd32`, exactly |
| iOS | 16.0, built with Xcode 26 (Swift 6.2) or newer, through Swift Package Manager (not CocoaPods) |
| Android | 7.0 (API 24); compileSdk 36; JDK 17 |
| Node | 22.13, React Native 0.88's own minimum |
| Expo | not supported yet: Expo can't build Nitro v1 modules |

## Install

```sh
npm install react-native-ble-bonded@next react-native-nitro-modules@1.0.0-alpha.nightly.136.gdb81de61bd32 nitro-core@1.0.0-alpha.nightly.136.gdb81de61bd32
```

**iOS:** Nitro v1 builds only through Swift Package Manager, and needs iOS 16:

1. Switch the app to Swift Package Manager once: `npx react-native spm add --deintegrate`. A new React Native app is
   set up for CocoaPods; this removes that setup, and needs CocoaPods (`pod`) installed to do it.
2. Set the app target's minimum deployment to iOS 16.0 (Xcode › the app target › General › Minimum Deployments). A
   new React Native 0.88 app starts at 15.1, and the build then fails with "requires minimum platform version 16.0".
3. Run `npx react-native spm` again, so the linked packages pick up iOS 16.
4. Add `NSBluetoothAlwaysUsageDescription` to `Info.plist`, saying why your app uses Bluetooth.

**Android:** add the permissions to `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.BLUETOOTH_SCAN" android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />
```

Bonded asks for the runtime permissions itself when you scan or connect, or earlier with `ble.requestPermissions()`.

## A quick tour

```tsx
import { ble } from 'react-native-ble-bonded'
import { useDevice, useNotifications, useRssi, useScan } from 'react-native-ble-bonded/hooks'

const HEART_RATE = '180D'
const MEASUREMENT = '2A37'

function Nearby({ onPick }: { onPick: (id: string) => void }) {
  // Each device once, strongest first; asks for permission and Bluetooth when needed.
  const { devices, isScanning } = useScan({ services: [HEART_RATE], sort: 'signal' })
  return devices.map((device) => <Row key={device.id} title={device.name} onPress={() => onPick(device.id)} />)
}

function Monitor({ id }: { id: string }) {
  const device = useDevice(id) // re-renders when the connection changes
  const { value } = useNotifications(device, HEART_RATE, MEASUREMENT) // subscribes once connected
  const { rssi } = useRssi(device) // signal strength in dBm, every second
  // …
}

const device = ble.device(id)
await device.connect() // remembered for next time; ble.connect() reconnects to it
const value = await device.read(service, characteristic) // ArrayBuffer
await device.write(service, characteristic, new Uint8Array([1, 2, 3]))
await device.writeChunked(service, characteristic, firmwareBlock, { withoutResponse: true }) // cut to the max write length
await device.createBond({ trigger: { service, characteristic: encryptedCharacteristic } }) // pairs on both platforms
```

Every Bluetooth or platform failure is a `BleError` with a `code` that means the same on iOS and Android, the
platform's own code, and a message that says what to do. A mistake in the call itself, such as a negative
`timeout`, throws at once instead. Diagnostics record connections, disconnections and bond changes natively, also in
the background, for a bug report: `ble.configure({ diagnostics: { enabled: true } })`, then
`ble.getDiagnostics()`.

New to Bluetooth? [`docs/glossary.md`](docs/glossary.md) explains the terms the API and docs use.

## In the background

A connection your app didn't end stays up in the background and comes back after the app restarts. Bonded saves the
connections and subscriptions you haven't ended, and when the app starts again it reconnects them before your code
asks, with the options they connected with; there's nothing to call. `disconnect()`, `forget()`, a
`reconnectTimeout` that ran out and a removed bond end a connection for good; a connection made with
`autoReconnect: false` isn't brought back after a drop or a restart. Values that arrive while no JavaScript listens
wait natively and reach your `onValue` first, in order, once you subscribe again. Each subscription keeps up to 1 MB,
counting 32 bytes per value on top of its length; past that the oldest values go, and `onError` reports how many.

You turn the background on in the native project; JavaScript has no switch for it.

**iOS:** add the `bluetooth-central` background mode to `Info.plist`:

```xml
<key>UIBackgroundModes</key>
<array>
  <string>bluetooth-central</string>
</array>
```

Bonded then uses Core Bluetooth's state restoration: when iOS ends the app to free memory, it keeps the connections,
and relaunches the app in the background when one of them has something to deliver. iOS doesn't relaunch an app the
user swiped away, until the user opens it again.

**Android:** declare the foreground service's permissions in `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
```

Bonded then runs a foreground service of type `connectedDevice` while a device is connected or reconnecting, which
keeps the app's process, and its connections, running. Android requires a notification while it runs; set its text
with `<meta-data>` inside `<application>`:

```xml
<meta-data android:name="com.devsilk.bonded.notification.text" android:value="Keeping your sensor connected" />
```

`com.devsilk.bonded.notification.title` (the app's name by default) and `.channel` (the channel's name in the system
settings, "Bluetooth connections" by default) work the same way. The icon is a drawable, so it takes
`android:resource`: `<meta-data android:name="com.devsilk.bonded.notification.icon" android:resource="@drawable/ic_sensor" />`
(Bonded's Bluetooth icon by default). An app with its own foreground service turns Bonded's off with
`<meta-data android:name="com.devsilk.bonded.foregroundService" android:value="false" />`. Android starts a
foreground service only while the app is visible and allowed to connect (`BLUETOOTH_CONNECT`), so it starts when a
device connects, and its notification shows from then on. A connection restored while the app isn't visible gets the
service the next time the app is opened, or at once for an associated device (below).

**After a swipe on Android:** the service usually keeps the app running, but some makers stop apps anyway. For a
device to wake the app after that, associate it once with Android's Companion Device Manager:

```ts
await ble.device(id).android.associate() // shows Android's dialog; the device must be nearby and advertising
```

An associated device wakes the app when it comes near (Android 12 and later), and Bonded reconnects it if the app
hadn't ended the connection. `disassociate()` and `forget()` end the association. A force stop in the system settings
stops everything until the user opens the app; the association stays, but wakes nothing until then.

**Running your code in the background:** on Android, without a screen open, your components don't run. Set a
background task in `index.js` for code that should:

```ts
AppRegistry.registerComponent(appName, () => App)
ble.setBackgroundTask(async () => {
  // Subscribe once the device is connected again; the values received meanwhile arrive first.
  // Remove the subscription when the app opens, so a screen can subscribe: one subscription per characteristic.
})
```

On Android it runs when an associated device comes near while no screen is open, starting JavaScript without a
screen (Headless JS) when needed. On iOS it runs when iOS launches the app in the background; such a launch mounts
your components too, so keep each characteristic's subscription in one place. Without a task, values wait until the
app subscribes.

### Makers that stop apps on Android

Some Android makers stop apps in the background despite the foreground service. Ask your users to exempt your app:

- **Samsung:** Settings › Battery › Background usage limits: not in "Sleeping apps" or "Deep sleeping apps"; add
  it to "Never sleeping apps".
- **Xiaomi, Redmi, POCO:** the app's settings › Autostart on, and Battery saver › No restrictions.
- **Huawei, Honor:** Settings › Battery › App launch › the app: Manage manually, with all three switches on.
- **OnePlus, Oppo, Realme, Vivo:** the app's battery settings: allow background activity, and don't optimise.

[dontkillmyapp.com](https://dontkillmyapp.com) keeps the steps for each maker and Android version.

### App review

- **Apple** reviews the `bluetooth-central` background mode. Say in the review notes which Bluetooth accessory the app
  stays connected to, and what the user gets from it in the background.
- **Google Play** asks for the `connectedDevice` foreground service in the Play Console (App content › Foreground
  service permissions): what the service does for the user, and a short video of it in use.

## This preview

- Bluetooth state and permissions, with hooks
- Scanning with filters, deduplicated and sorted for lists (`useScan`)
- Connecting, disconnecting, connection state (`useDevice`), with Android's connection workarounds built in
- Reconnecting by itself after a drop, with the subscriptions switched back on
- Remembered devices: reconnect with `ble.connect()`; on iOS, found again by name and services when iOS changes the
  device's ID
- Reading and writing, with and without response; long writes up to 512 bytes; chunked writes
- Notifications and indications that survive disconnects (`useNotifications`)
- Descriptors
- Maximum write length and signal strength (`useRssi`)
- Pairing with `createBond`, and Android's bond state under `device.android`
- Connections that stay up in the background and continue after the app restarts, with values kept until the app
  listens
- Android's foreground service and Companion Device Manager; a background task for your own code
- Typed errors and native diagnostics

Not in this preview:

- Expo: Expo can't build Nitro v1 modules yet

## Developing

```sh
yarn install
yarn specs              # regenerate Nitro's code after changing src/specs
yarn typecheck && yarn lint && yarn test
yarn test:ios           # Swift tests, on the Mac
yarn test:android       # Kotlin tests, on the JVM
yarn check:behaviours   # every behaviour tested on both platforms
```

The example app in `example/` is the device-test app, a bare React Native app, with a Mac test peripheral in
[`tools/test-peripheral`](tools/test-peripheral):

```sh
yarn build              # compile src into lib, which the example app's Metro loads
cd example
yarn spm --yes          # once after cloning: sets up Swift Package Manager for iOS
yarn ios                # or: yarn android
```

Read [`docs/architecture.md`](docs/architecture.md) before adding a feature. The decisions behind the
design are in [`docs/decisions.md`](docs/decisions.md).

## Licence

MIT © Devsilk
