import { Android, Apple, type HybridObject } from 'nitro-core'

export * from '#nitro/Gatt'

@Apple({
  language: 'swift',
  implementation: { className: 'HybridGatt' },
})
@Android({
  language: 'kotlin',
  implementation: { className: 'HybridGatt' },
})
/**
 * Every operation with a timeout also takes an `operation` number, from JavaScript, when the app may cancel it with
 * `cancel()`.
 */
export declare class Gatt extends HybridObject {
  /**
   * Cancels the operation JavaScript started with this `operation` number: it rejects with `cancelled`. Queued, it's
   * never sent; under way, it keeps its turn until the device answers, and the answer is dropped. A chunked write stops
   * between chunks. Does nothing once the operation has settled.
   */
  static cancel(operation: number): void

  /**
   * Reads a characteristic's value. Rejects with a `BleError` message: `characteristicNotFound`, `unsupported`,
   * `notConnected`, `timeout`, `pairingRequired` or `gattError`.
   */
  static read(id: string, service: string, characteristic: string, timeoutMs: number, operation?: number): Promise<ArrayBuffer>

  /**
   * Subscribes to a characteristic's notifications and resolves with the subscription's ID once the device switched
   * them on. `onValues` gets the values in order, in batches about every 16 ms; `onError` a `BleError` message when
   * switching them back on after a reconnect failed; `onEnd` once after the last value, when the subscription stops
   * handing values over: unsubscribed, detached, or removed by Bonded because the app forgot the device. Rejects with a `BleError` message, also `alreadySubscribed`.
   */
  static subscribe(
    id: string,
    service: string,
    characteristic: string,
    onValues: (values: ArrayBuffer[]) => void,
    onError: (message: string) => void,
    onEnd: () => void
  ): Promise<number>

  /** Removes the subscription and switches the device's notifications off when it's connected. */
  static unsubscribe(subscription: number): Promise<void>

  /**
   * Stops handing the subscription's values to its callbacks and keeps it: notifications stay on, and values wait
   * natively until `subscribe` on the characteristic attaches again. `onEnd` follows the values already on their way.
   */
  static detach(subscription: number): Promise<void>

  /**
   * Writes a value; without response, resolves once the platform accepted it. Rejects with a `BleError` message, also
   * `valueTooLong`.
   */
  static write(
    id: string,
    service: string,
    characteristic: string,
    value: ArrayBuffer,
    withResponse: boolean,
    timeoutMs: number,
    operation?: number
  ): Promise<void>

  /**
   * Cuts `value` to the maximum write length and writes the chunks in order as one operation; each chunk gets
   * `timeoutMs`. Rejects with a `BleError` message; when a chunk failed, its fields name the chunk (`chunkIndex`,
   * `chunkCount`, `sentLength`).
   */
  static writeChunked(
    id: string,
    service: string,
    characteristic: string,
    value: ArrayBuffer,
    withResponse: boolean,
    timeoutMs: number,
    operation?: number
  ): Promise<void>

  /** The most one write carries without being split: the connection's MTU minus 3, at most 512. Rejects with `notConnected`. */
  static getMaxWriteLength(id: string): Promise<number>

  /** The connected device's signal strength in dBm. Rejects with a `BleError` message. */
  static readRssi(id: string, timeoutMs: number, operation?: number): Promise<number>

  /**
   * Reads a descriptor's value. Rejects with a `BleError` message, also `descriptorNotFound`.
   */
  static readDescriptor(
    id: string,
    service: string,
    characteristic: string,
    descriptor: string,
    timeoutMs: number,
    operation?: number
  ): Promise<ArrayBuffer>

  /**
   * Writes a descriptor's value and resolves once the device confirmed. Rejects with a `BleError` message, also
   * `descriptorNotFound`, and `unsupported` for the notification descriptor (2902).
   */
  static writeDescriptor(
    id: string,
    service: string,
    characteristic: string,
    descriptor: string,
    value: ArrayBuffer,
    timeoutMs: number,
    operation?: number
  ): Promise<void>
}
