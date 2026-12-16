# What's in it

- Bluetooth state and permissions, with hooks
- Scanning with filters, deduplicated and sorted for lists (`useScan`)
- Connecting, disconnecting, connection state (`useDevice`), with Android's connection workarounds built in
- Reconnecting by itself after a drop, with the subscriptions switched back on
- Remembered devices: reconnect with `ble.connect()`; on iOS, found again by name and services when iOS changes the
  device's ID
- Reading and writing, with and without response; long writes up to 512 bytes; chunked writes
- Notifications and indications that survive disconnects (`useNotifications`)
- Descriptors
- Maximum write length and signal strength (`useRssi`)
- Pairing with `createBond`, and Android's bond state under `device.android`
- Android's connection priority (`device.android.requestConnectionPriority()`)
- Devices connected by the system or other apps (`ble.getSystemConnectedDevices()`)
- Cancelling one operation with an `AbortSignal`
- Connections that stay up in the background and continue after the app restarts, with values kept until the app
  listens
- Android's foreground service and Companion Device Manager; a background task for your own code
- Typed errors and native diagnostics

Experimental:

- Expo, in a development build: on iOS it needs a manual step after each prebuild ([Expo](./expo.md))
