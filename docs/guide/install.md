# Install

## Requirements

| | Minimum |
|---|---|
| React Native | 0.88, New Architecture (the old architecture isn't supported) |
| Nitro Modules | `react-native-nitro-modules` and `nitro-core` `1.0.0-nightly.145.g8bde43445887`, exactly |
| iOS | 16.0, built with Xcode 27 (Swift 6.4) or newer, through Swift Package Manager (not CocoaPods) |
| Android | 7.0 (API 24); compileSdk 36; JDK 17 |
| Node | 22.13, React Native 0.88's own minimum |
| Expo | SDK 59 and later; not in Expo Go: see [Expo](./expo.md) |

## Steps

In an Expo app, install the packages, then follow [Expo](./expo.md) instead of the iOS and Android steps.

```sh
npm install react-native-ble-bonded react-native-nitro-modules@1.0.0-nightly.145.g8bde43445887 nitro-core@1.0.0-nightly.145.g8bde43445887
```

**iOS:** Nitro v1 builds only through Swift Package Manager, and needs iOS 16:

1. Switch the app to Swift Package Manager once: `npx react-native spm add --deintegrate`. A new React Native app is
   set up for CocoaPods; this removes that setup, and needs CocoaPods (`pod`) installed to do it.
2. Set the app target's minimum deployment to iOS 16.0 (Xcode › the app target › General › Minimum Deployments). A
   new React Native 0.88 app starts at 15.1, and the build then fails with "requires minimum platform version 16.0".
3. Run `npx react-native spm` again, so the linked packages pick up iOS 16.
4. Add `NSBluetoothAlwaysUsageDescription` to `Info.plist`, saying why your app uses Bluetooth.

**Android:** add the permissions to `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.BLUETOOTH_SCAN" android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />
```

Bonded asks for the runtime permissions itself when you scan or connect, or earlier with `ble.requestPermissions()`.

Next: [getting started](./getting-started.md), a first app step by step.
