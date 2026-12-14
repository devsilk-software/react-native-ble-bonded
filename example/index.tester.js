import { AppRegistry } from 'react-native'
import { ble } from 'react-native-ble-bonded'
import { name as appName } from './app.json'
import App from './tester/App'
import { logCounterInBackground } from './tester/backgroundTask'

AppRegistry.registerComponent(appName, () => App)
// Set at every start, so the switch on the Diagnostics screen turns it off only until the app starts again.
ble.setBackgroundTask(logCounterInBackground)
