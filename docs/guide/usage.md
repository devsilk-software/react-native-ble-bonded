# Using Bonded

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

New to Bluetooth? The [glossary](../glossary.md) explains the terms the API and docs use.
