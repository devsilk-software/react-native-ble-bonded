# Getting started

This guide builds a small app that finds a heart-rate monitor, connects to it, shows the heart rate live, and comes
back to it on the next launch. Any Bluetooth LE heart-rate strap or watch in pairing mode works, or an Android phone
running nRF Connect's heart-rate server.

Install Bonded first: [Install](./install.md).

## 1. Find the device

`useScan()` scans while the component is mounted. It asks for Bluetooth permission and, on Android, asks the user to
turn Bluetooth on, then lists each device once. Filtering by the heart-rate service (`180D`) keeps the list to
heart-rate monitors:

```tsx
import { FlatList, Pressable, Text } from 'react-native'
import { useScan } from 'react-native-ble-bonded/hooks'

const HEART_RATE = '180D'
const MEASUREMENT = '2A37'

function Nearby() {
  const { devices, isScanning, error, restart } = useScan({ services: [HEART_RATE], sort: 'signal' })
  if (error != null) return <Text onPress={restart}>{error.message} Tap to try again.</Text>
  return (
    <FlatList
      data={devices}
      keyExtractor={(device) => device.id}
      ListEmptyComponent={<Text>{isScanning ? 'Looking for heart-rate monitors…' : 'None found.'}</Text>}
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

`useScan()` never throws: Bluetooth off, a blocked permission or a failure is in `error`, with a message that says
what to do. The scan stops after 30 seconds; `restart()` scans again.

## 2. Connect

`connect()` resolves once the device is connected and its services are discovered. Bonded remembers the device, so
the app finds it again after a restart:

```ts
import { ble, BleError } from 'react-native-ble-bonded'

async function connect(id: string) {
  try {
    await ble.device(id).connect()
  } catch (error) {
    if (error instanceof BleError) console.warn(error.code, error.message)
  }
}
```

Every Bluetooth failure is a `BleError`. Its `code`, such as `timeout` or `bluetoothOff`, means the same on iOS and
Android.

## 3. Show the heart rate

`useDevice(id)` re-renders when the connection changes. `useNotifications()` subscribes to the measurement
characteristic once the device is connected, and keeps the subscription while the component is mounted, across
disconnects:

```tsx
import { Pressable, Text, View } from 'react-native'
import { useDevice, useNotifications } from 'react-native-ble-bonded/hooks'

function Monitor({ id }: { id: string }) {
  const device = useDevice(id)
  const { value, error } = useNotifications(device, HEART_RATE, MEASUREMENT)
  return (
    <View>
      <Text>{device.connectionState}</Text>
      <Text>{value == null ? '–' : `${heartRate(value)} bpm`}</Text>
      {error != null && <Text>{error.message}</Text>}
      <Pressable onPress={() => device.forget()}>
        <Text>Forget this monitor</Text>
      </Pressable>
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
it's back; the heart rate continues without any code of yours.

## 4. Come back on the next launch

`useDevice()` without an ID gives the remembered device, so the app shows the monitor straight away once one is
remembered:

```tsx
import { useDevice } from 'react-native-ble-bonded/hooks'

export function HeartRateApp() {
  const device = useDevice() // the remembered device, or undefined
  return device == null ? <Nearby /> : <Monitor id={device.id} />
}
```

A connection the app didn't end continues after a restart: Bonded connects to the device again as the app starts,
before your code asks. When the app ended it, `ble.connect()` connects to the remembered device again.

`forget()` disconnects, ends the device's subscriptions and forgets it, so the app is back at the list.

## Next

- [Using Bonded](./usage.md): reading, writing, chunked writes, signal strength and pairing.
- [In the background](./background.md): keeping the heart rate coming while the app is in the background.
