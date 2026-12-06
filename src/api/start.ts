// Nitro must be installed before any spec loads, so this import comes first.
import 'react-native-nitro-modules'
import { Connection } from '../specs/Connection.nitro'

// Cleared at every load: setBackgroundTask() in index.js sets it again, and an app that stopped calling it no longer has
// Android start JavaScript for it (decision R5).
Connection.setHasBackgroundTask(false)

// Restoring starts as soon as the app loads Bonded, before any screen asks, so a background relaunch continues the
// connections too (decision R4).
Connection.start()
