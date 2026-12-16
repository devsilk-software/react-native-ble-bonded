# Expo (experimental)

Bonded works in an Expo app through a [development build](https://docs.expo.dev/develop/development-builds/introduction/),
on Expo SDK 58 (React Native 0.88). Expo Go can't load it: it only runs the native modules built into it.

On Android, `npx expo prebuild` sets Bonded up like any other native module. On iOS it doesn't yet: Bonded is built
on Nitro v1, which builds only through Swift Package Manager, and `expo prebuild` sets the iOS project up for
CocoaPods. After each prebuild you switch the project to Swift Package Manager with Expo's preview support for it.
That step is why this page says experimental: a later Expo SDK may change it, and Bonded will ship a config plugin
once prebuild handles it alone.

## Configure the app

Install Bonded as in [Install](./install.md), then put the iOS settings in `app.json`, and the Android permissions
through a config plugin in your app:

```json
{
  "expo": {
    "ios": {
      "infoPlist": {
        "NSBluetoothAlwaysUsageDescription": "Connects to your sensor.",
        "UIBackgroundModes": ["bluetooth-central"]
      }
    },
    "plugins": ["./plugins/bluetooth"]
  }
}
```

Leave out `UIBackgroundModes` if the app uses Bluetooth only on screen.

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

## Android

```sh
npx expo prebuild -p android
npx expo run:android
```

## iOS

1. Generate the iOS project without installing pods:

   ```sh
   npx expo prebuild -p ios --no-install
   ```

2. Switch it to Swift Package Manager. React Native's script does the switch; the variable tells it to take the
   native modules from Expo's autolinking:

   ```sh
   export RCT_SPM_AUTOLINKING_CONFIG_COMMAND='["npx","expo-modules-autolinking","react-native-config","--json","--platform","ios"]'
   node node_modules/react-native/scripts/setup-apple-spm.js add --deintegrate --yes
   ```

3. Build and run it. `--no-install` keeps the CLI from installing pods into the switched project:

   ```sh
   npx expo run:ios --no-install
   ```

   In Xcode, open `ios/<your app>.xcodeproj`, the project, not the workspace.

Run step 2 again after every `npx expo prebuild --clean`, which sets the project up for CocoaPods again. After adding
or removing a native package, run the script with `update` instead of `add --deintegrate`, with the same variable.

## EAS Build

EAS builds Android as any Expo app. On iOS, EAS can't generate the project itself: when the `ios` folder isn't
committed, it runs `expo prebuild` and then `pod install`, and CocoaPods can't install Bonded. Commit the switched
iOS project instead; EAS then skips both and builds it as it is:

1. Run the iOS steps above, then delete `ios/Podfile` and `ios/<your app>.xcworkspace`, which the switch leaves
   behind and nothing uses.
2. Remove `/ios` from `.gitignore` and commit the `ios` folder. Its own `.gitignore` leaves out `ios/build`, where
   the generated packages live.
3. Let EAS generate those packages after it installs your dependencies, with a script in `package.json`:

   ```json
   "eas-build-post-install": "if [ \"$EAS_BUILD_PLATFORM\" = \"ios\" ]; then RCT_SPM_AUTOLINKING_CONFIG_COMMAND='[\"npx\",\"expo-modules-autolinking\",\"react-native-config\",\"--json\",\"--platform\",\"ios\"]' node node_modules/react-native/scripts/setup-apple-spm.js update --yes; fi"
   ```

With the `ios` folder committed, `app.json` no longer reaches the iOS project on its own: after changing its iOS
settings, run the iOS steps again and commit the result.

## When the iOS build fails

- **"Unable to resolve module dependency: 'SwiftSyntax'" in `ExpoModulesMacrosCore`:** the build is for every
  simulator architecture at once, as with `-destination 'generic/platform=iOS Simulator'`, or the build forces the
  simulator SDK on every target with `-sdk iphonesimulator`. Build for one simulator or a phone without `-sdk`, as
  `npx expo run:ios` and Xcode's Run do.
- **"expo-constants could not be resolved":** npm installed `expo-constants` inside `expo` instead of next to it.
  Run `npx expo install expo-constants`, then step 2's script with `update`.
