# Expo

Bonded works in an Expo app on Expo SDK 59 and later, in a
[development build](https://docs.expo.dev/develop/development-builds/introduction/). Expo Go can't load it: it only
runs the native modules built into it.

Bonded is built on Nitro v1, which builds on iOS only through Swift Package Manager, so the app's iOS project uses
Swift Package Manager instead of CocoaPods. Expo sets that up itself.

## Configure the app

Install Bonded as in [Install](./install.md), then put the iOS settings in `app.json`, and the Android permissions
through a config plugin in your app:

```json
{
  "expo": {
    "ios": {
      "useCocoaPods": false,
      "infoPlist": {
        "NSBluetoothAlwaysUsageDescription": "Connects to your sensor.",
        "UIBackgroundModes": ["bluetooth-central"]
      }
    },
    "plugins": ["./plugins/bluetooth"]
  }
}
```

`useCocoaPods: false` has `npx expo prebuild` set the iOS project up with Swift Package Manager; apps created with
`create-expo-app` on SDK 59 already have it. If your app's `ios` folder was set up for CocoaPods, run
`npx expo prebuild --clean` once after adding it. Leave out `UIBackgroundModes` if the app uses Bluetooth only on
screen.

Android's permissions need a plugin, not `app.json`'s `android.permissions`: without the `neverForLocation` flag on
`BLUETOOTH_SCAN`, Android 12 and later return no scan results to an app that has no location permission, and
`app.json` can't set that flag, nor limit the older permissions to Android 11 and older. This plugin writes the
manifest entries from [Install](./install.md):

```js
// plugins/bluetooth.js
const { withAndroidManifest } = require('expo/config-plugins')

const permissions = [
  { 'android:name': 'android.permission.BLUETOOTH_SCAN', 'android:usesPermissionFlags': 'neverForLocation' },
  { 'android:name': 'android.permission.BLUETOOTH_CONNECT' },
  { 'android:name': 'android.permission.BLUETOOTH', 'android:maxSdkVersion': '30' },
  { 'android:name': 'android.permission.BLUETOOTH_ADMIN', 'android:maxSdkVersion': '30' },
  { 'android:name': 'android.permission.ACCESS_FINE_LOCATION', 'android:maxSdkVersion': '30' },
]

module.exports = (config) =>
  withAndroidManifest(config, (config) => {
    const manifest = config.modResults.manifest
    const names = permissions.map((permission) => permission['android:name'])
    manifest['uses-permission'] = [
      ...(manifest['uses-permission'] ?? []).filter((entry) => !names.includes(entry.$['android:name'])),
      ...permissions.map((permission) => ({ $: permission })),
    ]
    return config
  })
```

If your app derives location from scans, drop the flag and ask for location permission. For the background on
Android, list the permissions [In the background](./background.md) names in `app.json`'s `android.permissions`;
they need no flags.

## Build and run

```sh
npx expo run:ios
npx expo run:android
```

In Xcode, open `ios/<your app>.xcodeproj`: with Swift Package Manager there is no workspace.

## EAS Build

EAS Build needs nothing more. It runs `expo prebuild`, which sets up Swift Package Manager, and skips `pod install`.
