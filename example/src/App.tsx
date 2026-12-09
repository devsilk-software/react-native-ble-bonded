// The app the getting-started guide builds (docs/guide/getting-started.md), block for block.
import { Alert, Button, FlatList, Pressable, Text, View } from 'react-native'
import { ble, BleError } from 'react-native-ble-bonded'
import { useConnectedDevices, useDevice, useNotifications, useRememberedDevices, useScan } from 'react-native-ble-bonded/hooks'

const HEART_RATE = '180D'
const MEASUREMENT = '2A37'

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

export default function App() {
  const { devices, isLoaded } = useRememberedDevices()
  const monitor = devices[0] // most recently connected first

  if (!isLoaded) return null
  return monitor == null ? <Nearby /> : <Monitor id={monitor.id} />
}
