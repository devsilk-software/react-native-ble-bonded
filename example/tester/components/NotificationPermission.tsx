import { useEffect, useState } from 'react'
import { AppState, PermissionsAndroid, Platform, StyleSheet } from 'react-native'
import { Button, Text } from 'react-native-paper'
import { ButtonRow } from './Row'
import { Section } from './Section'

// From Android 13 the foreground service's notification shows only with this permission; shown only while it's missing.
export function NotificationPermission() {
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

const styles = StyleSheet.create({
  hint: { opacity: 0.7 },
})
