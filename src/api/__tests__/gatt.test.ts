import { ble, BleError } from '../ble'
import { toBleError } from '../BleError'
import { Gatt } from '../../specs/Gatt.nitro'
import type { NativeConnectionChange } from '../../specs/Connection.nitro'

jest.mock('react-native', () => ({ Linking: { openSettings: jest.fn() } }))
jest.mock('../../specs/BluetoothState.nitro', () => ({ BluetoothState: {} }))
jest.mock('../../specs/Permissions.nitro', () => ({ Permissions: {} }))
jest.mock('../../specs/Diagnostics.nitro', () => ({ Diagnostics: {} }))
jest.mock('../../specs/Scanner.nitro', () => ({ Scanner: {} }))
jest.mock('../../specs/Bonding.nitro', () => ({ Bonding: {} }))
jest.mock('../../specs/Gatt.nitro', () => ({
  Gatt: {
    read: jest.fn(),
    write: jest.fn(),
    writeChunked: jest.fn(),
    getMaxWriteLength: jest.fn(),
    readRssi: jest.fn(),
    readDescriptor: jest.fn(),
    writeDescriptor: jest.fn(),
    subscribe: jest.fn(),
    unsubscribe: jest.fn(),
    detach: jest.fn(),
    cancel: jest.fn(),
  },
}))

let report: (change: Omit<NativeConnectionChange, 'isRemembered'>) => void = () => {}
jest.mock('../../specs/Connection.nitro', () => ({
  Connection: {
    addListener: jest.fn((onChange: (change: NativeConnectionChange) => void) => {
      report = (change) => onChange({ isRemembered: false, ...change })
      return Promise.resolve(1)
    }),
    getConnections: jest.fn().mockResolvedValue([]),
  },
}))

const native = jest.mocked(Gatt)
const service = 'b0ed0001-0000-4000-8000-00000000b0ed'

beforeEach(async () => {
  jest.clearAllMocks()
  await ble.getConnectedDevices()
  report({ id: 'A', state: 'connected' })
})

describe('Read and write', () => {
  it('reads a value from the connected device, waiting 10 s by default', async () => {
    const value = new Uint8Array([1, 2, 3]).buffer
    native.read.mockResolvedValue(value)

    await expect(ble.device('A').read(service, '2a37')).resolves.toBe(value)
    expect(native.read).toHaveBeenCalledWith('A', service, '2a37', 10_000, undefined)
  })

  it('rejects at once with notConnected when the device is not connected, even while connecting', async () => {
    report({ id: 'A', state: 'connecting' })

    await expect(ble.device('A').read(service, '2a37')).rejects.toMatchObject({
      code: 'notConnected',
      message: 'The device is connecting; connect it before you read.',
    })
    await expect(ble.device('B').write(service, '2a37', new Uint8Array([1]))).rejects.toMatchObject({ code: 'notConnected' })
    expect(native.read).not.toHaveBeenCalled()
    expect(native.write).not.toHaveBeenCalled()
  })

  it('rejects at once while the device is reconnecting, saying to wait', async () => {
    report({ id: 'A', state: 'reconnecting' })

    await expect(ble.device('A').read(service, '2a37')).rejects.toMatchObject({
      code: 'notConnected',
      message: "The device is reconnecting; wait until it's connected again before you read.",
    })
    expect(native.read).not.toHaveBeenCalled()
  })

  it('writes with response unless told otherwise, sending only the bytes a view covers', async () => {
    native.write.mockResolvedValue(undefined)
    const larger = new Uint8Array([9, 1, 2, 9])

    await ble.device('A').write(service, '2a37', larger.subarray(1, 3))
    await ble.device('A').write(service, '2a37', new Uint8Array([3]).buffer, { withoutResponse: true, timeout: 2_000 })

    const [first, second] = native.write.mock.calls
    expect(Array.from(new Uint8Array(first![3]))).toEqual([1, 2])
    expect(first![4]).toBe(true)
    expect(second![4]).toBe(false)
    expect(second![5]).toBe(2_000)
  })

  it('carries how long a value was and the most the write allows', async () => {
    native.write.mockRejectedValue(
      new Error(
        '[valueTooLong {"length":600,"maxLength":182}] Value is 600 bytes; a write without response to this device allows at most 182.'
      )
    )

    const failure = ble.device('A').write(service, '2a37', new Uint8Array(600), { withoutResponse: true })

    await expect(failure).rejects.toBeInstanceOf(BleError)
    await expect(failure).rejects.toMatchObject({ code: 'valueTooLong', length: 600, maxLength: 182, deviceId: 'A' })
  })

  it("names the device's own error and keeps its number", () => {
    const error = toBleError(new Error('[gattError:13 {"attError":"invalidAttributeValueLength"}] The device refused the value\'s length.'))

    expect(error).toMatchObject({ code: 'gattError', platformCode: 13, attError: 'invalidAttributeValueLength' })
  })

  it('refuses a timeout that is not more than 0 milliseconds', async () => {
    await expect(ble.device('A').read(service, '2a37', { timeout: 0 })).rejects.toThrow(RangeError)
  })
})

describe('Cancelling an operation', () => {
  it('rejects with cancelled at once when its signal aborts, and has native code cancel it', async () => {
    native.read.mockReturnValue(new Promise(() => {}))
    const controller = new AbortController()

    const reading = ble.device('A').read(service, '2a37', { signal: controller.signal })
    controller.abort()

    await expect(reading).rejects.toMatchObject({ code: 'cancelled', operation: 'read', deviceId: 'A' })
    const operation = native.read.mock.calls[0]![4]
    expect(operation).toEqual(expect.any(Number))
    expect(native.cancel).toHaveBeenCalledWith(operation)
  })

  it("doesn't start an operation whose signal already aborted", async () => {
    const controller = new AbortController()
    controller.abort()

    await expect(ble.device('A').writeChunked(service, '2a37', new Uint8Array([1]), { signal: controller.signal })).rejects.toMatchObject({
      code: 'cancelled',
      operation: 'writeChunked',
    })
    expect(native.writeChunked).not.toHaveBeenCalled()
  })

  it('gives each cancellable operation its own number, and settles normally when the signal never aborts', async () => {
    native.readRssi.mockResolvedValue(-50)
    native.readDescriptor.mockResolvedValue(new ArrayBuffer(1))
    const controller = new AbortController()

    await expect(ble.device('A').readRssi({ signal: controller.signal })).resolves.toBe(-50)
    await ble.device('A').readDescriptor(service, '2a37', '2901', { signal: controller.signal })
    controller.abort()

    expect(native.readRssi.mock.calls[0]![2]).not.toBe(native.readDescriptor.mock.calls[0]![5])
    expect(native.cancel).not.toHaveBeenCalled()
  })
})

describe('Subscriptions', () => {
  /** Makes the native side subscribe and hands the test its callbacks. */
  function subscribing() {
    const callbacks: { onValues?: (values: ArrayBuffer[]) => void; onError?: (message: string) => void; onEnd?: () => void } = {}
    native.subscribe.mockImplementation(async (_id, _service, _characteristic, onValues, onError, onEnd) => {
      callbacks.onValues = onValues
      callbacks.onError = onError
      callbacks.onEnd = onEnd
      return 3
    })
    native.unsubscribe.mockResolvedValue(undefined)
    native.detach.mockResolvedValue(undefined)
    return callbacks
  }

  it('calls onValue once per value, in order, though values arrive in batches', async () => {
    const native = subscribing()
    const onValue = jest.fn()

    await ble.device('A').subscribe(service, '2a37', onValue)
    const [one, two, three] = [new ArrayBuffer(1), new ArrayBuffer(2), new ArrayBuffer(3)]
    native.onValues?.([one, two])
    native.onValues?.([three])

    expect(onValue.mock.calls.map(([value]) => value)).toEqual([one, two, three])
  })

  it('stops calling back and unsubscribes once, however often remove() is called', async () => {
    const callbacks = subscribing()
    const onValue = jest.fn()

    const subscription = await ble.device('A').subscribe(service, '2a37', onValue)
    subscription.remove()
    subscription.remove()
    callbacks.onValues?.([new ArrayBuffer(1)])

    expect(native.unsubscribe).toHaveBeenCalledTimes(1)
    expect(native.unsubscribe).toHaveBeenCalledWith(3)
    expect(onValue).not.toHaveBeenCalled()
  })

  it('keeps calling onValue with what was on its way until native ends the stream, then stops, and keeps the subscription', async () => {
    const callbacks = subscribing()
    const onValue = jest.fn()
    const onEnd = jest.fn()
    const [onItsWay, afterwards] = [new ArrayBuffer(1), new ArrayBuffer(2)]

    const subscription = await ble.device('A').subscribe(service, '2a37', onValue, { onEnd })
    subscription.detach()
    subscription.remove()
    await Promise.resolve()
    callbacks.onValues?.([onItsWay])
    callbacks.onEnd?.()
    callbacks.onValues?.([afterwards])

    expect(native.detach).toHaveBeenCalledWith(3)
    expect(native.unsubscribe).not.toHaveBeenCalled()
    expect(onValue.mock.calls.map(([value]) => value)).toEqual([onItsWay])
    expect(onEnd).not.toHaveBeenCalled()
  })

  it('subscribes again only once the detached subscription handed over its last value', async () => {
    const callbacks = subscribing()

    const first = await ble.device('A').subscribe(service, '2a37', jest.fn())
    first.detach()
    const second = ble.device('A').subscribe(service, '2a37', jest.fn())
    await Promise.resolve()
    await Promise.resolve()
    expect(native.subscribe).toHaveBeenCalledTimes(1)

    callbacks.onEnd?.()
    await second
    expect(native.subscribe).toHaveBeenCalledTimes(2)
  })

  it('calls onEnd when the device is forgotten', async () => {
    const callbacks = subscribing()
    const onEnd = jest.fn()

    await ble.device('A').subscribe(service, '2a37', jest.fn(), { onEnd })
    callbacks.onEnd?.()
    callbacks.onEnd?.()

    expect(onEnd).toHaveBeenCalledTimes(1)
  })

  it('reports a failure to switch notifications back on as a BleError', async () => {
    const callbacks = subscribing()
    const onError = jest.fn()

    await ble.device('A').subscribe(service, '2a37', jest.fn(), { onError })
    callbacks.onError?.('[pairingRequired:5 {"attError":"insufficientAuthentication"}] The device refused the subscribe.')

    expect(onError.mock.calls[0]![0]).toMatchObject({ code: 'pairingRequired', attError: 'insufficientAuthentication', deviceId: 'A' })
  })

  it('rejects a second subscription with alreadySubscribed', async () => {
    native.subscribe.mockRejectedValue(
      new Error('[alreadySubscribed] Characteristic 2a37 already has a subscription. Remove it first, or share its values in your app.')
    )

    await expect(ble.device('A').subscribe(service, '2a37', jest.fn())).rejects.toMatchObject({ code: 'alreadySubscribed' })
  })

  it('subscribes again only once the previous subscription to the characteristic is removed', async () => {
    subscribing()
    let finishRemoval: () => void = () => {}
    native.unsubscribe.mockReturnValue(new Promise<void>((resolve) => (finishRemoval = resolve)))

    const first = await ble.device('A').subscribe(service, '2a37', jest.fn())
    first.remove()
    const second = ble.device('A').subscribe(service, '2A37', jest.fn())
    await Promise.resolve()
    expect(native.subscribe).toHaveBeenCalledTimes(1)

    finishRemoval()
    await second
    expect(native.subscribe).toHaveBeenCalledTimes(2)
  })

  it('rejects at once with notConnected when the device is not connected', async () => {
    report({ id: 'A', state: 'disconnected' })

    await expect(ble.device('A').subscribe(service, '2a37', jest.fn())).rejects.toMatchObject({ code: 'notConnected' })
    expect(native.subscribe).not.toHaveBeenCalled()
  })
})

describe('Chunked writes, maximum write length and signal strength', () => {
  it('writes chunked with response unless told otherwise, each chunk waiting 10 s by default', async () => {
    native.writeChunked.mockResolvedValue(undefined)
    const larger = new Uint8Array([9, 1, 2, 3, 9])

    await ble.device('A').writeChunked(service, '2a37', larger.subarray(1, 4))
    await ble.device('A').writeChunked(service, '2a37', new Uint8Array([4]).buffer, { withoutResponse: true, timeout: 2_000 })

    const [first, second] = native.writeChunked.mock.calls
    expect(Array.from(new Uint8Array(first![3]))).toEqual([1, 2, 3])
    expect(first![4]).toBe(true)
    expect(first![5]).toBe(10_000)
    expect(second![4]).toBe(false)
    expect(second![5]).toBe(2_000)
  })

  it('names the chunk that failed, how many there were and the bytes sent before it', async () => {
    native.writeChunked.mockRejectedValue(
      new Error(
        '[gattError:14 {"attError":"unlikelyError","chunkCount":12,"chunkIndex":3,"sentLength":732}] Chunk 3 of 12 (counting from 0) failed after 732 bytes were sent: refused'
      )
    )

    await expect(ble.device('A').writeChunked(service, '2a37', new Uint8Array(2_000))).rejects.toMatchObject({
      code: 'gattError',
      chunkIndex: 3,
      chunkCount: 12,
      sentLength: 732,
      platformCode: 14,
      operation: 'writeChunked',
      deviceId: 'A',
    })
  })

  it('reports the maximum write length and the signal strength of the connected device', async () => {
    native.getMaxWriteLength.mockResolvedValue(182)
    native.readRssi.mockResolvedValue(-57)

    await expect(ble.device('A').getMaxWriteLength()).resolves.toBe(182)
    await expect(ble.device('A').readRssi({ timeout: 3_000 })).resolves.toBe(-57)
    expect(native.readRssi).toHaveBeenCalledWith('A', 3_000, undefined)
  })

  it('rejects at once with notConnected when the device is not connected', async () => {
    report({ id: 'A', state: 'disconnected' })

    await expect(ble.device('A').writeChunked(service, '2a37', new Uint8Array([1]))).rejects.toMatchObject({ code: 'notConnected' })
    await expect(ble.device('A').getMaxWriteLength()).rejects.toMatchObject({ code: 'notConnected' })
    await expect(ble.device('A').readRssi()).rejects.toMatchObject({ code: 'notConnected' })
    expect(native.writeChunked).not.toHaveBeenCalled()
    expect(native.getMaxWriteLength).not.toHaveBeenCalled()
    expect(native.readRssi).not.toHaveBeenCalled()
  })
})

describe('Descriptors', () => {
  it('reads and writes a descriptor of the connected device, waiting 10 s by default', async () => {
    const value = new Uint8Array([67]).buffer
    native.readDescriptor.mockResolvedValue(value)
    native.writeDescriptor.mockResolvedValue(undefined)

    await expect(ble.device('A').readDescriptor(service, '2a37', '2901')).resolves.toBe(value)
    await ble.device('A').writeDescriptor(service, '2a37', 'b0ed0005', new Uint8Array([9, 1, 2]).subarray(1), { timeout: 2_000 })

    expect(native.readDescriptor).toHaveBeenCalledWith('A', service, '2a37', '2901', 10_000, undefined)
    const [write] = native.writeDescriptor.mock.calls
    expect(Array.from(new Uint8Array(write![4]))).toEqual([1, 2])
    expect(write![5]).toBe(2_000)
  })

  it('names a missing descriptor with descriptorNotFound', async () => {
    native.readDescriptor.mockRejectedValue(new Error('[descriptorNotFound] Characteristic 2a37 has no descriptor 2904; it has 2901.'))

    await expect(ble.device('A').readDescriptor(service, '2a37', '2904')).rejects.toMatchObject({
      code: 'descriptorNotFound',
      operation: 'readDescriptor',
      deviceId: 'A',
    })
  })

  it('rejects at once with notConnected when the device is not connected', async () => {
    report({ id: 'A', state: 'disconnected' })

    await expect(ble.device('A').readDescriptor(service, '2a37', '2901')).rejects.toMatchObject({
      code: 'notConnected',
      operation: 'readDescriptor',
      message: 'The device is disconnected; connect it before you read a descriptor.',
    })
    await expect(ble.device('A').writeDescriptor(service, '2a37', '2901', new Uint8Array([1]))).rejects.toMatchObject({
      code: 'notConnected',
    })
    expect(native.readDescriptor).not.toHaveBeenCalled()
    expect(native.writeDescriptor).not.toHaveBeenCalled()
  })
})
