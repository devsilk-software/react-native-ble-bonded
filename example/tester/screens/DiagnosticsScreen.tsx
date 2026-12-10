import { useEffect, useState } from 'react'
import { AppState, PermissionsAndroid, Platform, Share, StyleSheet, View } from 'react-native'
import { Button, Divider, List, Text } from 'react-native-paper'
import { Toggle } from '../components/Toggle'
import { ble, type DiagnosticEvent } from 'react-native-ble-bonded'
import { useDiagnosticEvents } from 'react-native-ble-bonded/hooks'
import { ButtonRow } from '../components/Row'
import { Section } from '../components/Section'
import { logCounterInBackground, useBackgroundLog } from '../backgroundTask'

/** What the app turned on. Bonded keeps it natively until the app quits, so the switches outlive this screen. */
export interface DiagnosticsSettings {
  isEnabled: boolean
  isGatt: boolean
}

// Diagnostics are off by default; this screen turns them on for testing and shows what Bonded recorded.
export function DiagnosticsScreen({
  settings,
  onChange,
}: {
  settings: DiagnosticsSettings
  onChange: (settings: DiagnosticsSettings) => void
}) {
  const { isEnabled, isGatt } = settings
  const events = useDiagnosticEvents({ limit: 50 })

  const toggle = async (enabled: boolean) => {
    await ble.configure({ diagnostics: { enabled, gatt: isGatt } })
    onChange({ ...settings, isEnabled: enabled })
  }

  const toggleGatt = async (gatt: boolean) => {
    await ble.configure({ diagnostics: { gatt } })
    onChange({ ...settings, isGatt: gatt })
  }

  return (
    <View>
      <Section title='Diagnostics' right={<Toggle value={isEnabled} onValueChange={toggle} testID='diagnostics-toggle' />}>
        {isEnabled ? (
          <>
            <View style={styles.setting}>
              <Text variant='bodyMedium'>Record reads and writes too</Text>
              <Toggle value={isGatt} onValueChange={toggleGatt} testID='diagnostics-gatt-toggle' />
            </View>
            {/* Only once something is recorded: there's nothing to share or clear before. */}
            {events.length > 0 && (
              <ButtonRow>
                <Button mode='contained-tonal' onPress={share} testID='diagnostics-share'>
                  Share
                </Button>
                <Button mode='outlined' onPress={() => ble.clearDiagnostics()} testID='diagnostics-clear'>
                  Clear
                </Button>
              </ButtonRow>
            )}
          </>
        ) : (
          <Text variant='bodySmall' style={styles.hint}>
            Off: nothing is recorded. Turn it on to record what happens, for a bug report.
          </Text>
        )}
      </Section>
      <BackgroundTask />
      <NotificationPermission />
      <Section title='Events'>
        <Events events={events} />
      </Section>
    </View>
  )
}

// index.js sets the task at every start, so it's on whenever this screen first shows.
let isBackgroundTaskOn = true

function BackgroundTask() {
  const [isOn, setIsOn] = useState(isBackgroundTaskOn)
  const log = useBackgroundLog()
  const toggle = (on: boolean) => {
    ble.setBackgroundTask(on ? logCounterInBackground : null)
    isBackgroundTaskOn = on
    setIsOn(on)
  }
  return (
    <Section title='Background task' right={<Toggle value={isOn} onValueChange={toggle} testID='background-task-toggle' />}>
      <Text variant='bodySmall' style={styles.hint}>
        {isOn
          ? 'Logs the counter when the app starts without a screen: on Android when an associated device wakes it, on iOS at a background relaunch.'
          : 'Off until the app starts again: nothing runs in the background, and values wait until a screen subscribes.'}
      </Text>
      <Text variant='bodyMedium' testID='background-log'>
        {log.length === 0 ? 'Nothing logged yet.' : `${log.length} values logged, the last ${log.slice(-5).join(', ')}`}
      </Text>
    </Section>
  )
}

// From Android 13 the foreground service's notification shows only with this permission; shown only while it's missing.
function NotificationPermission() {
  const [isGranted, setIsGranted] = useState(true)
  useEffect(() => {
    if (Platform.OS !== 'android' || Platform.Version < 33) return
    const check = () => PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS).then(setIsGranted)
    check()
    // The user may allow it in the system settings meanwhile.
    const subscription = AppState.addEventListener('change', (state) => state === 'active' && check())
    return () => subscription.remove()
  }, [])
  if (isGranted) return null
  const allow = async () =>
    setIsGranted((await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS)) === 'granted')
  return (
    <Section title='Notifications'>
      <Text variant='bodySmall' style={styles.hint}>
        Android hides the notification of Bonded's foreground service until the app may show notifications.
      </Text>
      <ButtonRow>
        <Button mode='contained-tonal' onPress={allow} testID='allow-notifications'>
          Allow notifications
        </Button>
      </ButtonRow>
    </Section>
  )
}

// The whole record as JSON, through the system share sheet: what a bug report attaches.
async function share() {
  const record = await ble.getDiagnostics()
  await Share.share({ title: 'Bonded diagnostics', message: JSON.stringify(record, null, 2) })
}

function Events({ events }: { events: DiagnosticEvent[] }) {
  if (events.length === 0)
    return (
      <Text variant='bodySmall' style={styles.hint}>
        No events recorded.
      </Text>
    )
  return (
    <View testID='diagnostic-events'>
      {[...events].reverse().map((event, index) => (
        <View key={`${event.at}-${index}`}>
          {index > 0 && <Divider />}
          <List.Item title={event.type} description={describe(event)} descriptionNumberOfLines={3} />
        </View>
      ))}
    </View>
  )
}

function describe(event: DiagnosticEvent): string {
  const time = new Date(event.at).toLocaleTimeString()
  const error = event.code != null ? `  ${event.code}${event.platformCode != null ? ` (${event.platformCode})` : ''}` : ''
  return `${time}  ${event.appState}${event.detail != null ? `  ${event.detail}` : ''}${error}`
}

const styles = StyleSheet.create({
  setting: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 8 },
  hint: { opacity: 0.7 },
})
