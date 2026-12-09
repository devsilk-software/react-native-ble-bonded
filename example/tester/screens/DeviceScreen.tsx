import { useEffect, useRef, useState } from 'react'
import { Platform, StyleSheet, View } from 'react-native'
import { Button, Chip, Divider, List, Text } from 'react-native-paper'
import { ble, BleError, type BondState, type ConnectionPriority, type Device, type Service } from 'react-native-ble-bonded'
import { useDevice, useNotifications, useRssi } from 'react-native-ble-bonded/hooks'
import { OutcomeCard, outcomeOf, type Outcome } from '../components/Outcome'
import { ButtonRow } from '../components/Row'
import { Section } from '../components/Section'
import { Toggle } from '../components/Toggle'
import { findTestPeripheral, macPeripheral, testPeripheralOf, type TestPeripheral } from '../testPeripheral'

const ascii = (text: string) => Uint8Array.from(text, (character) => character.charCodeAt(0))

// Long enough to tell a limit from no limit, short enough to wait for in a test.
const reconnectLimit = 20_000

// 0, 1, 2, … 255, 0, …: the Mac test peripheral checks that the chunks arrive in this order.
const countingPattern = Uint8Array.from({ length: 2_000 }, (_, index) => index % 256)

export function DeviceScreen({ id }: { id: string }) {
  const device = useDevice(id)
  const peripheral = useTestPeripheral(id)
  const [services, setServices] = useState<Service[]>()
  // Where the last action's outcome shows: next to the buttons that caused it.
  const [outcome, setOutcome] = useState<{ section: Area; outcome: Outcome }>()
  const [busy, setBusy] = useState<string>()
  const chunkedWrite = useRef<AbortController>(undefined)
  // Reconnecting after a drop is Bonded's default; the switch is here to try a connection without it.
  const [isReconnectOn, setIsReconnectOn] = useState(true)
  const [isReconnectLimited, setIsReconnectLimited] = useState(false)
  const [isAssociated, setIsAssociated] = useState(false)
  useEffect(() => {
    if (Platform.OS !== 'android') return
    // Read again after forget(), which ends the association too.
    ble
      .device(id)
      .android.isAssociated()
      .then(setIsAssociated, () => setIsAssociated(false))
  }, [id, device.isRemembered])

  const run = (name: string, section: Area, action: () => Promise<string | undefined>) => async () => {
    setBusy(name)
    setOutcome(undefined)
    try {
      const text = await action()
      if (text != null) setOutcome({ section, outcome: { kind: 'result', text } })
    } catch (error) {
      setOutcome({ section, outcome: outcomeOf(error) })
    } finally {
      setBusy(undefined)
    }
  }

  const isConnected = device.connectionState === 'connected'
  const bondState = useBondState(id)
  const last = device.lastDisconnect

  return (
    <View>
      <Section title={device.name ?? '(no name)'}>
        <Text variant='bodySmall' selectable style={styles.id}>
          {id}
        </Text>
        <View style={styles.chips}>
          <Chip compact testID='connection-state'>
            {device.connectionState}
          </Chip>
          {device.isRemembered && (
            <Chip compact testID='is-remembered'>
              remembered
            </Chip>
          )}
          {isConnected && <SignalChip id={id} />}
        </View>
        {last != null && (
          <Text variant='bodySmall' style={styles.last} testID='last-disconnect'>
            Last disconnect: {last.reason}
            {last.error != null
              ? ` (${last.error.code}${last.error.platformCode != null ? `, platform code ${last.error.platformCode}` : ''})`
              : ''}
          </Text>
        )}
        {device.connectionState === 'reconnecting' && (
          <Text variant='bodySmall' style={styles.last} testID='reconnecting'>
            Reconnecting: Bonded connects again by itself when the device is back.
          </Text>
        )}
        {/* It takes effect when connecting, so it's offered only then. */}
        {device.connectionState === 'disconnected' && (
          <View style={styles.setting}>
            <Text variant='bodyMedium'>Reconnect after a drop</Text>
            <Toggle value={isReconnectOn} onValueChange={setIsReconnectOn} testID='auto-reconnect' />
          </View>
        )}
        {device.connectionState === 'disconnected' && isReconnectOn && (
          <View style={styles.setting}>
            <Text variant='bodyMedium'>Stop reconnecting after {reconnectLimit / 1000} s</Text>
            <Toggle value={isReconnectLimited} onValueChange={setIsReconnectLimited} testID='reconnect-timeout' />
          </View>
        )}
        {/* Only the actions that can work now: no Connect while connected, no Disconnect while disconnected. */}
        <ButtonRow>
          {device.connectionState === 'disconnected' && (
            <Button
              mode='contained'
              onPress={run(
                'connect',
                'connection',
                async () => (
                  await device.connect({ autoReconnect: isReconnectOn, reconnectTimeout: isReconnectLimited ? reconnectLimit : undefined }),
                  'Connected'
                )
              )}
              testID='connect'
            >
              Connect
            </Button>
          )}
          {device.connectionState === 'reconnecting' && (
            <Button
              mode='outlined'
              onPress={run('disconnect', 'connection', async () => (await device.disconnect(), 'Stopped reconnecting'))}
              testID='disconnect'
            >
              Stop reconnecting
            </Button>
          )}
          {device.connectionState === 'connecting' && (
            <Button
              mode='outlined'
              onPress={run('disconnect', 'connection', async () => (await device.disconnect(), 'Cancelled'))}
              testID='disconnect'
            >
              Cancel connecting
            </Button>
          )}
          {isConnected && (
            <Button
              mode='outlined'
              onPress={run('disconnect', 'connection', async () => (await device.disconnect(), 'Disconnected'))}
              testID='disconnect'
            >
              Disconnect
            </Button>
          )}
          {device.isRemembered && device.connectionState !== 'disconnecting' && (
            <Button mode='outlined' onPress={run('forget', 'connection', async () => (await device.forget(), 'Forgotten'))} testID='forget'>
              Forget
            </Button>
          )}
        </ButtonRow>
        {/* Each fails on purpose: they show what an app sees when it doesn't wait for the reconnection. */}
        {device.connectionState === 'reconnecting' && (
          <>
            <Text variant='bodySmall' style={styles.subtitle}>
              While reconnecting
            </Text>
            <ButtonRow>
              <Button
                mode='outlined'
                onPress={run('connectWithin', 'connection', async () => (await device.connect({ timeout: 5_000 }), 'Connected'))}
                loading={busy === 'connectWithin'}
                testID='connect-within'
              >
                Connect within 5 s
              </Button>
              <Button
                mode='outlined'
                onPress={run(
                  'readWhileReconnecting',
                  'connection',
                  async () => `Read "${printable(await device.read(peripheral.service, peripheral.readable))}"`
                )}
                loading={busy === 'readWhileReconnecting'}
                testID='read-while-reconnecting'
              >
                Read
              </Button>
            </ButtonRow>
          </>
        )}
        {outcome?.section === 'connection' && <OutcomeCard outcome={outcome.outcome} testID='connection-outcome' />}
      </Section>

      {isConnected && (
        <Section title='Read and write'>
          <Text variant='bodySmall' style={styles.hint}>
            Against the {peripheral.name}.
          </Text>
          <ButtonRow>
            <Button
              mode='contained-tonal'
              onPress={run('read', 'gatt', async () => `Read "${printable(await device.read(peripheral.service, peripheral.readable))}"`)}
              loading={busy === 'read'}
              testID='read'
            >
              Read
            </Button>
            <Button
              mode='contained-tonal'
              onPress={run(
                'write',
                'gatt',
                async () => (await device.write(peripheral.service, peripheral.writable, ascii('hello')), 'Wrote "hello"')
              )}
              loading={busy === 'write'}
              testID='write'
            >
              Write
            </Button>
            <Button
              mode='contained-tonal'
              onPress={run(
                'writeNoResponse',
                'gatt',
                async () => (
                  await device.write(peripheral.service, peripheral.writable, ascii('no response'), { withoutResponse: true }),
                  'Wrote "no response" without response'
                )
              )}
              loading={busy === 'writeNoResponse'}
              testID='write-no-response'
            >
              Write without response
            </Button>
          </ButtonRow>
          <Text variant='bodySmall' style={styles.subtitle}>
            Longer than one write
          </Text>
          <ButtonRow>
            <Button
              mode='contained-tonal'
              onPress={run('maxWriteLength', 'gatt', async () => `One write carries at most ${await device.getMaxWriteLength()} bytes`)}
              loading={busy === 'maxWriteLength'}
              testID='max-write-length'
            >
              Max write length
            </Button>
            <Button
              mode='contained-tonal'
              onPress={run('chunked', 'gatt', async () => {
                chunkedWrite.current = new AbortController()
                const size = await device.getMaxWriteLength()
                await device.writeChunked(peripheral.service, peripheral.writable, countingPattern, { signal: chunkedWrite.current.signal })
                return `Wrote ${countingPattern.length} bytes in ${Math.ceil(countingPattern.length / size)} chunks of up to ${size}`
              })}
              loading={busy === 'chunked'}
              testID='write-chunked'
            >
              Write 2,000 bytes in chunks
            </Button>
            {busy === 'chunked' && (
              <Button mode='outlined' onPress={() => chunkedWrite.current?.abort()} testID='cancel-chunked'>
                Cancel
              </Button>
            )}
          </ButtonRow>
          {/* Only the Mac test peripheral can answer late, which keeps the second read waiting long enough to cancel. */}
          {peripheral === macPeripheral && (
            <>
              <Text variant='bodySmall' style={styles.subtitle}>
                Cancelling
              </Text>
              <ButtonRow>
                <Button
                  mode='contained-tonal'
                  onPress={run('queuedReads', 'gatt', async () => {
                    // Each read starts on its own native task, so the pauses set the order. With the peripheral answering
                    // late (the flow asks it to), the first read is still under way when the second is cancelled in the queue.
                    const second = new AbortController()
                    const first = device.read(peripheral.service, peripheral.readable)
                    await pause(300)
                    const reads = [first, device.read(peripheral.service, peripheral.readable, { signal: second.signal })]
                    await pause(300)
                    reads.push(device.read(peripheral.service, peripheral.readable))
                    await pause(300)
                    second.abort()
                    const results = await Promise.allSettled(reads)
                    return results.map((read, index) => `Read ${index + 1}: ${describeRead(read)}`).join(', ')
                  })}
                  loading={busy === 'queuedReads'}
                  testID='cancel-queued-read'
                >
                  Read three times, cancel the second while queued
                </Button>
              </ButtonRow>
            </>
          )}
          <Text variant='bodySmall' style={styles.subtitle}>
            Descriptors
          </Text>
          <ButtonRow>
            <Button
              mode='contained-tonal'
              onPress={run(
                'readDescriptor',
                'gatt',
                async () =>
                  `Read the counter's description: "${printable(await device.readDescriptor(peripheral.service, peripheral.counter, '2901'))}"`
              )}
              loading={busy === 'readDescriptor'}
              testID='read-descriptor'
            >
              Read the counter's description
            </Button>
          </ButtonRow>
          <Text variant='bodySmall' style={styles.subtitle}>
            Errors on purpose
          </Text>
          <ButtonRow>
            <Button
              mode='outlined'
              onPress={run(
                'tooLong',
                'gatt',
                async () => (
                  await device.write(peripheral.service, peripheral.writable, new Uint8Array(600), { withoutResponse: true }),
                  undefined
                )
              )}
              testID='write-too-long'
            >
              600 bytes without response
            </Button>
            <Button
              mode='outlined'
              onPress={run('wrongOp', 'gatt', async () => (await device.read(peripheral.service, peripheral.writeOnly), undefined))}
              testID='read-write-only'
            >
              Read a write-only characteristic
            </Button>
            <Button
              mode='outlined'
              onPress={run(
                'writeCccd',
                'gatt',
                async () => (
                  await device.writeDescriptor(peripheral.service, peripheral.counter, '2902', new Uint8Array([1, 0])),
                  undefined
                )
              )}
              testID='write-notification-descriptor'
            >
              Write the notification descriptor
            </Button>
            <Button
              mode='outlined'
              onPress={run(
                'writeReadOnly',
                'gatt',
                async () => (await device.writeDescriptor(peripheral.service, peripheral.counter, '2901', ascii('Count')), undefined)
              )}
              testID='write-read-only-descriptor'
            >
              Write a read-only descriptor
            </Button>
          </ButtonRow>
          {outcome?.section === 'gatt' && <OutcomeCard outcome={outcome.outcome} testID='operation-result' />}
        </Section>
      )}

      <Notifications id={id} isConnected={isConnected} />

      {isConnected && (
        <Section
          title='Bonding'
          right={
            Platform.OS === 'android' && bondState != null ? (
              <Chip compact testID='bond-state'>
                {bondState}
              </Chip>
            ) : undefined
          }
        >
          <Text variant='bodySmall' style={styles.hint}>
            Pairs by reading the test peripheral's secure characteristic, which needs encryption.
          </Text>
          <ButtonRow>
            {bondState !== 'bonded' && (
              <Button
                mode='contained-tonal'
                onPress={run(
                  'pair',
                  'bonding',
                  async () => (
                    await device.createBond({ trigger: { service: peripheral.service, characteristic: peripheral.secure } }),
                    'Paired: encrypted reads work'
                  )
                )}
                loading={busy === 'pair'}
                testID='create-bond'
              >
                Pair
              </Button>
            )}
            {bondState === 'bonded' && (
              <Button
                mode='outlined'
                onPress={run('unpair', 'bonding', async () => (await device.android.removeBond(), 'Bond removed'))}
                loading={busy === 'unpair'}
                testID='remove-bond'
              >
                Remove bond
              </Button>
            )}
          </ButtonRow>
          {outcome?.section === 'bonding' && <OutcomeCard outcome={outcome.outcome} testID='bonding-outcome' />}
        </Section>
      )}

      {Platform.OS === 'android' && (
        <Section title='Companion device'>
          <Text variant='bodySmall' style={styles.hint}>
            Associated, the device wakes the app when it comes near, even after the app was swiped away.
          </Text>
          <ButtonRow>
            {!isAssociated && (
              <Button
                mode='contained-tonal'
                onPress={run('associate', 'companion', async () => (await device.android.associate(), setIsAssociated(true), 'Associated'))}
                loading={busy === 'associate'}
                testID='associate'
              >
                Associate
              </Button>
            )}
            {isAssociated && (
              <Button
                mode='outlined'
                onPress={run(
                  'disassociate',
                  'companion',
                  async () => (await device.android.disassociate(), setIsAssociated(false), 'Disassociated')
                )}
                loading={busy === 'disassociate'}
                testID='disassociate'
              >
                Disassociate
              </Button>
            )}
          </ButtonRow>
          {outcome?.section === 'companion' && <OutcomeCard outcome={outcome.outcome} testID='companion-outcome' />}
        </Section>
      )}

      {Platform.OS === 'android' && isConnected && (
        <Section title='Connection priority'>
          <Text variant='bodySmall' style={styles.hint}>
            High is faster and uses more power, low power saves it; balanced is Android's default.
          </Text>
          <ButtonRow>
            {priorities.map(({ priority, label }) => (
              <Button
                key={priority}
                mode='outlined'
                onPress={run(
                  priority,
                  'priority',
                  async () => (await device.android.requestConnectionPriority(priority), `${label} priority`)
                )}
                loading={busy === priority}
                testID={`priority-${priority}`}
              >
                {label}
              </Button>
            ))}
          </ButtonRow>
          {outcome?.section === 'priority' && <OutcomeCard outcome={outcome.outcome} testID='priority-outcome' />}
        </Section>
      )}

      <Section
        title='Services'
        right={
          isConnected && (
            <Button
              compact
              onPress={run('services', 'services', async () => (setServices(await device.getServices({ descriptors: true })), undefined))}
              testID='services'
            >
              Load
            </Button>
          )
        }
      >
        {outcome?.section === 'services' && <OutcomeCard outcome={outcome.outcome} testID='services-outcome' />}
        {(isConnected ? services : undefined)?.map((service) => (
          <View key={service.uuid}>
            <Divider />
            <List.Item title={service.uuid} titleNumberOfLines={2} titleStyle={styles.mono} />
            {service.characteristics.map((characteristic) => (
              <List.Item
                key={characteristic.uuid}
                title={characteristic.uuid}
                titleNumberOfLines={2}
                titleStyle={styles.mono}
                description={[
                  characteristic.properties.join(', '),
                  ...(characteristic.descriptors ?? []).map((uuid) => `descriptor ${uuid}`),
                ].join('\n')}
                descriptionNumberOfLines={6}
                style={styles.characteristic}
              />
            ))}
          </View>
        )) ?? (
          <Text variant='bodySmall' style={styles.hint}>
            {isConnected ? 'Load them to see what the device offers.' : 'Connect to see what the device offers and to read and write.'}
          </Text>
        )}
      </Section>
    </View>
  )
}

type Area = 'connection' | 'gatt' | 'services' | 'bonding' | 'companion' | 'priority'

const priorities: { priority: ConnectionPriority; label: string }[] = [
  { priority: 'high', label: 'High' },
  { priority: 'balanced', label: 'Balanced' },
  { priority: 'lowPower', label: 'Low power' },
]

// Android's bond state, live; iOS doesn't let apps see bonds, so there it stays undefined.
function useBondState(id: string): BondState | undefined {
  const [state, setState] = useState<BondState>()
  useEffect(() => {
    if (Platform.OS !== 'android') return
    const subscription = ble.device(id).android.onBondStateChange(setState)
    return () => subscription.remove()
  }, [id])
  return state
}

// The test peripheral's counter, live. The subscription outlives disconnects while this stays on, and ends
// when the device is forgotten.
function Notifications({ id, isConnected }: { id: string; isConnected: boolean }) {
  const [isOn, setIsOn] = useState(false)
  const peripheral = useTestPeripheral(id)
  // Subscribe is offered only while connected; once on, it stays on across disconnects until Stop or Forget.
  if (!isOn && !isConnected) return null
  return (
    <Section title='Notifications'>
      {isOn ? (
        <LiveValue id={id} onEnd={() => setIsOn(false)} />
      ) : (
        <Text variant='bodySmall' style={styles.hint}>
          The {peripheral.name} counts up every second.
        </Text>
      )}
      <ButtonRow>
        <Button mode={isOn ? 'outlined' : 'contained-tonal'} onPress={() => setIsOn(!isOn)} testID='notifications-toggle'>
          {isOn ? 'Stop' : 'Subscribe'}
        </Button>
      </ButtonRow>
    </Section>
  )
}

// The signal strength, read every second while connected.
function SignalChip({ id }: { id: string }) {
  const { rssi } = useRssi(useDevice(id))
  if (rssi == null) return null
  return (
    <Chip compact testID='rssi'>
      {rssi} dBm
    </Chip>
  )
}

function LiveValue({ id, onEnd }: { id: string; onEnd: () => void }) {
  const device = useDevice(id)
  const peripheral = useTestPeripheral(id)
  const { isSubscribed, value, error } = useNotifications(device, peripheral.service, peripheral.counter)
  // The subscription ended without Stop: the device was forgotten.
  const wasSubscribed = useRef(false)
  useEffect(() => {
    if (isSubscribed) wasSubscribed.current = true
    else if (wasSubscribed.current) onEnd()
  }, [isSubscribed, onEnd])
  return (
    <>
      <Text variant='headlineSmall' testID='notified-value'>
        {value == null ? 'Waiting for a value…' : peripheral.counterText(value)}
      </Text>
      {device.connectionState !== 'connected' && (
        <Text variant='bodySmall' style={styles.hint} testID='notifications-paused'>
          {pausedWhy[device.connectionState] ?? 'Not connected yet'}: notifications resume when the device is connected again.
        </Text>
      )}
      {error != null && <OutcomeCard outcome={outcomeOf(error)} testID='notifications-outcome' />}
    </>
  )
}

// The peripheral this device is, from its services once it has connected.
function useTestPeripheral(id: string): TestPeripheral {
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

const pause = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms))

function describeRead(read: PromiseSettledResult<ArrayBuffer>): string {
  if (read.status === 'fulfilled') return `"${printable(read.value)}"`
  return read.reason instanceof BleError ? read.reason.code : String(read.reason)
}

const pausedWhy: Partial<Record<Device['connectionState'], string>> = { disconnected: 'Disconnected', reconnecting: 'Reconnecting' }

const styles = StyleSheet.create({
  setting: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 8 },
  id: { opacity: 0.7, marginTop: 2 },
  chips: { flexDirection: 'row', gap: 8, marginTop: 8 },
  last: { marginTop: 8 },
  hint: { opacity: 0.7 },
  subtitle: { marginTop: 16, opacity: 0.7 },
  mono: { fontFamily: 'Menlo', fontSize: 12 },
  characteristic: { paddingLeft: 16 },
})

// Bytes as text, with control bytes such as a trailing zero shown as \x00: the screen shows what arrived, and
// Maestro can't read a screen that holds a zero character.
function printable(value: ArrayBuffer): string {
  return String.fromCharCode(...new Uint8Array(value)).replace(
    /[\x00-\x1f\x7f]/g,
    (char) => `\\x${char.charCodeAt(0).toString(16).padStart(2, '0')}`
  )
}
