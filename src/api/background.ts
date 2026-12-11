import { AppRegistry, Platform } from 'react-native'
import { Connection } from '../specs/Connection.nitro'

/** The code `ble.setBackgroundTask()` runs. */
export type BackgroundTask = () => Promise<void>

// HeadlessBackgroundTask.kt starts the task under this key.
const taskKey = 'BondedBackgroundTask'

let current: BackgroundTask | null = null
let isRegistered = false
let hasCheckedLaunch = false

export function setBackgroundTask(task: BackgroundTask | null): void {
  current = task
  if (Platform.OS === 'android') {
    // Registered once: React Native warns when a key is registered again. The task that runs is the latest one set.
    if (!isRegistered) {
      AppRegistry.registerHeadlessTask(taskKey, () => () => current?.() ?? Promise.resolve())
      isRegistered = true
    }
    Connection.setHasBackgroundTask(task != null)
    return
  }
  if (task == null || hasCheckedLaunch) return
  hasCheckedLaunch = true
  void Connection.isLaunchedInBackground()
    .then((isInBackground) => (isInBackground ? current?.() : undefined))
    .catch((error: unknown) => console.error('The background task failed:', error))
}
