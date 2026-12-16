import { useSyncExternalStore } from 'react'
import { AppState } from 'react-native'
import { ble, type Subscription } from 'react-native-ble-bonded'
import { findTestPeripheral } from './testPeripheral'

// What the background task received. JavaScript keeps it until the app quits, so opening the app shows it.
let log: string[] = []
const listeners = new Set<() => void>()

function record(value: string) {
  log = [...log, value]
  listeners.forEach((listener) => listener())
}

export function useBackgroundLog(): string[] {
  return useSyncExternalStore(
    (listener) => (listeners.add(listener), () => listeners.delete(listener)),
    () => log
  )
}

/**
 * Logs the test peripheral's counter while the app runs without a screen, and detaches when the user opens the app, so
 * the device screen can subscribe to the counter itself (one subscription per characteristic) and gets the values
 * received in between.
 */
export async function logCounterInBackground(): Promise<void> {
  const subscriptions = new Map<string, Promise<{ detach(): void } | undefined>>()
  // Bonded brings back the connections the app didn't end; each is connected a moment after JavaScript starts.
  const connections: Subscription = ble.onConnectionStateChange((id, { state }) => {
    if (state !== 'connected' || subscriptions.has(id)) return
    const device = ble.device(id)
    const subscribing = findTestPeripheral(id, device.name)
      .then((peripheral) => device.subscribe(peripheral.service, peripheral.counter, (value) => record(peripheral.counterText(value))))
      .catch(() => {
        subscriptions.delete(id)
        return undefined
      })
    subscriptions.set(id, subscribing)
  })
  await new Promise<void>((resolve) => {
    if (AppState.currentState === 'active') return resolve()
    const opening = AppState.addEventListener('change', (state) => {
      if (state !== 'active') return
      opening.remove()
      resolve()
    })
  })
  connections.remove()
  for (const subscribing of subscriptions.values()) (await subscribing)?.detach()
}
