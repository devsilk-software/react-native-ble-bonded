# Expo (experimental)

Bonded works in an Expo app through a [development build](https://docs.expo.dev/develop/development-builds/introduction/),
on Expo SDK 58 (React Native 0.88). Expo Go can't load it: it only runs the native modules built into it.

On Android, `npx expo prebuild` sets Bonded up like any other native module. On iOS it doesn't yet: Bonded is built
on Nitro v1, which builds only through Swift Package Manager, and `expo prebuild` sets the iOS project up for
CocoaPods. After each prebuild you switch the project to Swift Package Manager with Expo's preview support for it.
That step is why this page says experimental: a later Expo SDK may change it, and Bonded will ship a config plugin
once prebuild handles it alone.

## Configure the app

Install Bonded as in [Install](./install.md), then put the Bluetooth settings in `app.json`:

```json
{
  "expo": {
    "ios": {
      "infoPlist": {
        "NSBluetoothAlwaysUsageDescription": "Connects to your sensor.",
        "UIBackgroundModes": ["bluetooth-central"]
      }
    },
    "android": {
      "permissions": ["android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"]
    }
  }
}
```

Leave out `UIBackgroundModes` if the app uses Bluetooth only on screen. The two Android permissions cover Android 12
and later. Android 11 and older also need `BLUETOOTH`, `BLUETOOTH_ADMIN` and `ACCESS_FINE_LOCATION`, and
`app.json` can't limit them to those versions with `maxSdkVersion` or mark the scan `neverForLocation`, as the
manifest in [Install](./install.md) does; that needs a config plugin. For the background on Android, add the
permissions [In the background](./background.md) lists the same way.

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

This page covers local builds; EAS Build isn't covered yet.

## When the iOS build fails

- **"Unable to resolve module dependency: 'SwiftSyntax'" in `ExpoModulesMacrosCore`:** the build is for every
  simulator architecture at once, as with `-destination 'generic/platform=iOS Simulator'`. Build for one simulator
  or a phone instead, as `npx expo run:ios` and Xcode's Run do.
- **"expo-constants could not be resolved":** npm installed `expo-constants` inside `expo` instead of next to it.
  Run `npx expo install expo-constants`, then step 2's script with `update`.
