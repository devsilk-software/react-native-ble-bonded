# Getting started

This guide builds a small app that finds a heart-rate monitor, connects to it, shows the heart rate live, and comes
back to it on the next launch. Any Bluetooth LE heart-rate strap or watch works while it's advertising the heart-rate
service: a strap while it's worn, a watch while it broadcasts heart rate. nRF Connect's GATT server on an Android phone
works too, with the Heart Rate service in its advertisement.

Install Bonded first: [Install](./install.md). The finished app is the repository's example,
[`example/src/App.tsx`](https://github.com/devsilk-software/react-native-ble-bonded/blob/master/example/src/App.tsx).

All the code goes in one file, `App.tsx`, with these imports at the top:

```tsx
import { Alert, Button, FlatList, Pressable, Text, View } from 'react-native'
import { ble, BleError } from 'react-native-ble-bonded'
import { useConnectedDevices, useDevice, useNotifications, useRememberedDevices, useScan } from 'react-native-ble-bonded/hooks'

const HEART_RATE = '180D'
const MEASUREMENT = '2A37'
```

## 1. Find the device and connect

`useScan()` scans while the component is mounted. It asks for Bluetooth permission and, on Android, asks the user to
turn Bluetooth on, then lists each device once. Filtering by the heart-rate service (`180D`) keeps the list to
heart-rate monitors. `connect()` resolves once the device is connected and its services are discovered, and remembers
the device, so the app finds it again after a restart. `useConnectedDevices()` says whether one is connecting:

```tsx
function Nearby() {
  const { devices, isScanning, error, restart } = useScan({ services: [HEART_RATE], sort: 'signal' })
  const connectedDevices = useConnectedDevices()
  const isConnecting = connectedDevices.some((device) => device.connectionState === 'connecting')

  const connect = async (id: string) => {
    if (isConnecting) return
    try {
      await ble.device(id).connect()
    } catch (failure) {
      Alert.alert("Couldn't connect", failure instanceof BleError ? failure.message : String(failure))
    }
  }

  if (error != null) {
    return (
      <View>
        <Text>{error.message}</Text>
        {error.code === 'unauthorized' && <Button title='Open settings' onPress={() => ble.openSettings()} />}
      </View>
    )
  }
  return (
    <FlatList
      data={devices}
      keyExtractor={(device) => device.id}
      ListHeaderComponent={isConnecting ? <Text>Connecting…</Text> : undefined}
      ListFooterComponent={isScanning ? <Text>Looking for heart-rate monitors…</Text> : <Button title='Scan again' onPress={restart} />}
      renderItem={({ item }) => (
        <Pressable onPress={() => connect(item.id)}>
          <Text>
            {item.name ?? 'Unnamed'} ({item.rssi} dBm)
          </Text>
        </Pressable>
      )}
    />
  )
}
```

`useScan()` never throws: when Bluetooth is off, the permission is blocked or the phone has no Bluetooth LE, `error`
says so, and the scan starts by itself once that's fixed. A blocked permission can only be granted in the app's
settings, hence the button. The scan stops after 30 seconds; `restart()` scans again.

Every Bluetooth failure is a `BleError`. Its `code`, such as `timeout` or `bluetoothOff`, means the same on iOS and
Android, and its `message` is written for people.

## 2. Show the heart rate

`useDevice(id)` re-renders when the connection changes. `useNotifications()` subscribes to the measurement
characteristic once the device is connected, and keeps the subscription while the component is mounted, across
disconnects:

```tsx
function Monitor({ id }: { id: string }) {
  const device = useDevice(id)
  const { value, error } = useNotifications(device, HEART_RATE, MEASUREMENT)

  const forget = async () => {
    try {
      await device.forget()
    } catch (failure) {
      Alert.alert("Couldn't forget the monitor", failure instanceof BleError ? failure.message : String(failure))
    }
  }

  return (
    <View>
      <Text>{device.connectionState}</Text>
      <Text>{value == null ? '–' : `${heartRate(value)} bpm`}</Text>
      {error != null && <Text>{error.message}</Text>}
      <Button title='Forget this monitor' onPress={forget} />
    </View>
  )
}

// The heart-rate measurement: a flags byte, then the rate in one byte, or two when the first flag is set.
function heartRate(value: ArrayBuffer): number {
  const bytes = new DataView(value)
  const isTwoBytes = (bytes.getUint8(0) & 0x01) !== 0
  return isTwoBytes ? bytes.getUint16(1, true) : bytes.getUint8(1)
}
```

When the strap goes out of range, `connectionState` turns `reconnecting`, and Bonded connects again by itself when
it's back; the heart rate continues without any code of yours. `forget()` disconnects, ends the device's
subscriptions and forgets it, so the app is back at the list.

## 3. Come back on the next launch

The app shows the monitor when one is remembered, and the list otherwise. The remembered devices load as the app
starts, so it waits for them before choosing a screen:

```tsx
export default function App() {
  const { devices, isLoaded } = useRememberedDevices()
  const monitor = devices[0] // most recently connected first

  if (!isLoaded) return null
  return monitor == null ? <Nearby /> : <Monitor id={monitor.id} />
}
```

A connection the app didn't end continues after a restart: Bonded connects to the device again as the app starts,
before your code asks. When the app ended it with `disconnect()`, `ble.connect()` connects to the remembered device
again.

## Next

- [Using Bonded](./usage.md): reading, writing, chunked writes, signal strength and pairing.
- [In the background](./background.md): keeping the heart rate coming while the app is in the background.
