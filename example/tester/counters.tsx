import { createContext, useContext, useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactNode } from 'react'
import { ble, BleError } from 'react-native-ble-bonded'
import { useDevice } from 'react-native-ble-bonded/hooks'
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

// Subscribes itself rather than through useNotifications: values arrive in batches, and React would render only the
// last of each, so the ones before it would count as skipped.
function CounterSubscription({ id, onEnd }: { id: string; onEnd: () => void }) {
  const device = useDevice(id)
  const { service, counter, counterNumber } = useTestPeripheral(id)
  const isConnected = device.connectionState === 'connected'
  const last = useRef<number>(undefined)
  const onEndRef = useRef(onEnd)
  onEndRef.current = onEnd

  // A subscription that failed, as when the device dropped meanwhile, is tried again on the next connection.
  const [attempt, setAttempt] = useState(0)
  const hasFailed = useRef(false)
  useEffect(() => {
    if (!isConnected) last.current = undefined
    else if (hasFailed.current) {
      hasFailed.current = false
      setAttempt((count) => count + 1)
    }
  }, [isConnected])

  useEffect(() => {
    let isActive = true
    let subscription: { remove(): void } | undefined
    let current: Counter = { isSubscribed: false, skipped: 0, repeated: 0 }
    const update = (change: Partial<Counter>) => {
      current = { ...current, ...change }
      publish(id, current)
    }
    const onValue = (value: ArrayBuffer) => {
      if (!isActive) return
      const next = counterNumber(value)
      const { skipped, repeated } = current
      const previous = last.current
      last.current = next
      update({
        value,
        error: undefined,
        repeated: previous != null && next === previous ? repeated + 1 : repeated,
        skipped: previous != null && next != null && next > previous + 1 ? skipped + next - previous - 1 : skipped,
      })
    }
    publish(id, current)
    ble
      .device(id)
      .subscribe(service, counter, onValue, {
        onError: (error) => isActive && update({ error }),
        // Ended without Stop: the device was forgotten.
        onEnd: () => isActive && onEndRef.current(),
      })
      .then(
        (started) => {
          if (isActive) {
            subscription = started
            update({ isSubscribed: true })
          } else {
            started.remove()
          }
        },
        (error: unknown) => {
          if (!isActive) return
          hasFailed.current = true
          update({ error: error instanceof BleError ? error : undefined })
        }
      )
    return () => {
      isActive = false
      subscription?.remove()
      publish(id, undefined)
    }
  }, [id, service, counter, counterNumber, attempt])
  return null
}
