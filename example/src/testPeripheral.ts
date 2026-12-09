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
}

// The nRF52840 development kit running the ble-bonded-firmware test peripheral.
export const developmentKit: TestPeripheral = {
  name: 'development kit',
  service: '8e7f0001-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  readable: '8e7f0002-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  writable: '8e7f0002-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  // Writing to it drops the connection; the example only reads it, which fails.
  writeOnly: '8e7f0005-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  counter: '8e7f0003-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  secure: '8e7f0006-3a1c-4b6d-9c2e-5d1f0a7b4c10',
  // Each value starts with a 32-bit little-endian counter; the rest is padding up to the configured length.
  counterText: (value) =>
    value.byteLength < 4 ? `${value.byteLength} bytes` : `#${new DataView(value).getUint32(0, true)} (${value.byteLength} bytes)`,
}

export const testServices = [macPeripheral.service, developmentKit.service]

// By name, because a screen needs it before the device has ever connected, when its services aren't known yet.
export function testPeripheralNamed(name: string | undefined): TestPeripheral {
  return name === 'Bonded DK' ? developmentKit : macPeripheral
}
