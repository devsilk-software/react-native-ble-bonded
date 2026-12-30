# Expo

Bonded works in an Expo app on Expo SDK 59 and later, built with its own native code, locally or on
EAS Build. Expo Go can't load it: it only runs the native modules built into it.

Bonded is built on Nitro v1, which builds on iOS only through Swift Package Manager, so the app's iOS project uses
Swift Package Manager instead of CocoaPods. Expo sets that up itself.

## Configure the app

Install Bonded as in [Install](./install.md), then add its config plugin to `app.json`:

```json
{
  "expo": {
    "ios": {
      "useCocoaPods": false
    },
    "plugins": [
      ["react-native-ble-bonded", { "bluetoothUsage": "Connects to your sensor." }]
    ]
  }
}
```

`useCocoaPods: false` has `npx expo prebuild` set the iOS project up with Swift Package Manager; apps created with
`create-expo-app` on SDK 59 already have it.

The plugin writes the `Info.plist` and `AndroidManifest.xml` entries from [Install](./install.md), so the native
projects need no changes by hand. Its options, all optional:

| Option | Default | What it does |
|---|---|---|
| `bluetoothUsage` | a general sentence | Why your app uses Bluetooth, shown when iOS asks the user. Write your own: Apple reviews it. |
| `background` | `false` | Keeps connections up [in the background](./background.md): the `bluetooth-central` mode on iOS, the foreground service's permissions on Android. |
| `foregroundService` | Bonded's service, with the app's name as title | The Android service's notification: `title`, `text`, `channel` and `icon`. `false` turns Bonded's service off, for an app that runs its own. |
| `neverForLocation` | `true` | Tells Android your app doesn't derive location from scans, so Android 12 and later scan without location permission. |

With the background and its notification:

```json
["react-native-ble-bonded", {
  "bluetoothUsage": "Connects to your sensor.",
  "background": true,
  "foregroundService": {
    "text": "Keeping your sensor connected",
    "icon": "./assets/notification-icon.png"
  }
}]
```

The icon is a white-on-transparent PNG of 96 × 96 pixels, or an Android vector drawable (`.xml`).

If your app derives location from scans, set `neverForLocation: false` and ask for location permission yourself on
Android 12 and later: without it, scans return nothing there.

If your app uses precise location for something else, list `ACCESS_FINE_LOCATION` in `app.json`'s
`android.permissions`, unless a config plugin such as `expo-location`'s already adds it. Otherwise the plugin limits it
to Android 11 and older, which is all Bonded needs, also for a library that asks for it in its own manifest.

After changing the options, or if your `ios` folder was set up for CocoaPods, run `npx expo prebuild --clean`. It
creates the `ios` and `android` folders anew, so changes made in them by hand are lost.

## Build and run

```sh
npx expo run:ios
npx expo run:android
```

In Xcode, open `ios/<your app>.xcodeproj`: with Swift Package Manager there is no workspace.

## EAS Build

EAS Build needs nothing more. It runs `expo prebuild`, which sets up Swift Package Manager, and skips `pod install`.
