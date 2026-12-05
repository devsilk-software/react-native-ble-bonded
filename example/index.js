/**
 * @format
 */

import { AppRegistry } from 'react-native'
import { ble } from 'react-native-ble-bonded'
import App from './App'
import { name as appName } from './app.json'
import { logCounterInBackground } from './src/backgroundTask'

AppRegistry.registerComponent(appName, () => App)
// Set at every start, so the switch on the Diagnostics screen turns it off only until the app starts again.
ble.setBackgroundTask(logCounterInBackground)
