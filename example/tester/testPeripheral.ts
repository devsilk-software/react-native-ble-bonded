import { useEffect, useState } from 'react'
import { ble } from 'react-native-ble-bonded'
import { useDevice } from 'react-native-ble-bonded/hooks'

// The two peripherals the example tests against, and which characteristic of each does what.
export interface TestPeripheral {
  name: string
  service: string
  readable: string
  writable: string
  writeOnly: string
  counter: string
  secure: string
  counterText: (value: ArrayBuffer) => string
  counterNumber: (value: ArrayBuffer) => number | undefined
}

// tools/test-peripheral, on this Mac.
export const macPeripheral: TestPeripheral = {
  name: 'Mac test peripheral',
  service: 'b0ed0001-0000-4000-8000-00000000b0ed',
  readable: 'b0ed0002-0000-4000-8000-00000000b0ed',
  writable: 'b0ed0003-0000-4000-8000-00000000b0ed',
  writeOnly: 'b0ed0003-0000-4000-8000-00000000b0ed',
  counter: 'b0ed0004-0000-4000-8000-00000000b0ed',
  secure: 'b0ed0006-0000-4000-8000-00000000b0ed',
  counterText: (value) => String.fromCharCode(...new Uint8Array(value)),
  counterNumber: (value) => {
    const digits = String.fromCharCode(...new Uint8Array(value)).match(/^tick (\d+)$/)?.[1]
    return digits == null ? undefined : Number(digits)
  },
}

// The nRF52840 development kit running the ble-bonded-firmware test peripheral.
export const developmentKit: TestPeripheral = {
  name: 'development kit',
  service: '8e7f0001-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  readable: '8e7f0002-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  writable: '8e7f0002-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  // Its commands drop the connection or erase the bonds, so the example only reads it, which fails.
  writeOnly: '8e7f0005-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  counter: '8e7f0003-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  secure: '8e7f0006-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  // Each value starts with a 32-bit little-endian counter; the rest is padding up to the configured length.
  counterText: (value) =>
    value.byteLength < 4 ? `${value.byteLength} bytes` : `#${new DataView(value).getUint32(0, true)} (${value.byteLength} bytes)`,
  counterNumber: (value) => (value.byteLength < 4 ? undefined : new DataView(value).getUint32(0, true)),
}

export const testServices = [macPeripheral.service, developmentKit.service]

// What each device turned out to be once connected; the name can be missing or stale, its services can't.
const found = new Map<string, TestPeripheral>()

// Before the device's first connection only its name can tell; afterwards its services do.
export function testPeripheralOf(id: string, name: string | undefined): TestPeripheral {
  return found.get(id) ?? (name === 'Bonded DK' ? developmentKit : macPeripheral)
}

export async function findTestPeripheral(id: string, name: string | undefined): Promise<TestPeripheral> {
  const services = (await ble.device(id).getServices()).map((service) => service.uuid)
  const peripheral = [developmentKit, macPeripheral].find((candidate) => services.includes(candidate.service))
  if (peripheral != null) found.set(id, peripheral)
  return testPeripheralOf(id, name)
}

// The peripheral this device is, from its services once it has connected.
export function useTestPeripheral(id: string): TestPeripheral {
  const device = useDevice(id)
  const isConnected = device.connectionState === 'connected'
  const [, setFound] = useState<TestPeripheral>()
  useEffect(() => {
    if (!isConnected) return
    let isCurrent = true
    findTestPeripheral(id, ble.device(id).name).then(
      (peripheral) => isCurrent && setFound(peripheral),
      () => {}
    )
    return () => {
      isCurrent = false
    }
  }, [id, isConnected])
  return testPeripheralOf(id, device.name)
}
