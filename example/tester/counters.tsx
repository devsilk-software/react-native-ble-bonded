import { createContext, useContext, useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactNode } from 'react'
import type { BleError } from 'react-native-ble-bonded'
import { useDevice, useNotifications } from 'react-native-ble-bonded/hooks'
import { useTestPeripheral } from './testPeripheral'

// One device's counter as the app receives it. Skipped and repeated values are counted within each connection only:
// values sent while disconnected are lost by design, and a new connection may start the counter over.
export interface Counter {
  isSubscribed: boolean
  value?: ArrayBuffer
  error?: BleError
  skipped: number
  repeated: number
}

const counters = new Map<string, Counter>()
const listeners = new Set<() => void>()

function publish(id: string, counter: Counter | undefined) {
  if (counter == null) counters.delete(id)
  else counters.set(id, counter)
  listeners.forEach((listener) => listener())
}

function listen(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

interface Subscriptions {
  subscribedIds: string[]
  setSubscribed: (id: string, isSubscribed: boolean) => void
}

const SubscriptionsContext = createContext<Subscriptions>({ subscribedIds: [], setSubscribed: () => {} })

// The counter subscriptions sit above the screens, so each keeps running while another device or tab is shown.
export function CounterSubscriptions({ children }: { children: ReactNode }) {
  const [subscribedIds, setSubscribedIds] = useState<string[]>([])
  const subscriptions = useMemo<Subscriptions>(
    () => ({
      subscribedIds,
      setSubscribed: (id, isSubscribed) =>
        setSubscribedIds((ids) => (isSubscribed ? (ids.includes(id) ? ids : [...ids, id]) : ids.filter((other) => other !== id))),
    }),
    [subscribedIds]
  )
  return (
    <SubscriptionsContext.Provider value={subscriptions}>
      {children}
      {subscribedIds.map((id) => (
        <CounterSubscription key={id} id={id} onEnd={() => subscriptions.setSubscribed(id, false)} />
      ))}
    </SubscriptionsContext.Provider>
  )
}

export function useCounterSubscription(id: string): { isSubscribed: boolean; setSubscribed: (isSubscribed: boolean) => void } {
  const { subscribedIds, setSubscribed } = useContext(SubscriptionsContext)
  return { isSubscribed: subscribedIds.includes(id), setSubscribed: (isSubscribed) => setSubscribed(id, isSubscribed) }
}

export function useCounter(id: string): Counter | undefined {
  return useSyncExternalStore(listen, () => counters.get(id))
}

function CounterSubscription({ id, onEnd }: { id: string; onEnd: () => void }) {
  const device = useDevice(id)
  const peripheral = useTestPeripheral(id)
  const { isSubscribed, value, error } = useNotifications(device, peripheral.service, peripheral.counter)
  const isConnected = device.connectionState === 'connected'
  const counts = useRef<{ value?: ArrayBuffer; last?: number; skipped: number; repeated: number }>({ skipped: 0, repeated: 0 })

  useEffect(() => {
    if (!isConnected) counts.current.last = undefined
  }, [isConnected])

  useEffect(() => {
    const current = counts.current
    // Each notification is a new buffer; the effect also runs for the other values, which must not count.
    const next = value == null || value === current.value ? undefined : counterNumber(peripheral.counterText(value))
    current.value = value
    if (next != null) {
      if (current.last != null && next === current.last) current.repeated += 1
      else if (current.last != null && next > current.last + 1) current.skipped += next - current.last - 1
      current.last = next
    }
    publish(id, { isSubscribed, value, error, skipped: current.skipped, repeated: current.repeated })
  }, [id, isSubscribed, value, error, peripheral])

  useEffect(() => () => publish(id, undefined), [id])

  // The subscription ended without Stop: the device was forgotten.
  const wasSubscribed = useRef(false)
  useEffect(() => {
    if (isSubscribed) wasSubscribed.current = true
    else if (wasSubscribed.current) onEnd()
  }, [isSubscribed, onEnd])
  return null
}

// Both test peripherals' counter texts start with the count: "tick 12", "#12 (20 bytes)".
function counterNumber(text: string): number | undefined {
  const digits = text.match(/\d+/)?.[0]
  return digits == null ? undefined : Number(digits)
}
