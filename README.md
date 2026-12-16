<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/devsilk-software/react-native-ble-bonded/master/docs/public/logo-dark.svg">
  <img src="https://raw.githubusercontent.com/devsilk-software/react-native-ble-bonded/master/docs/public/logo.svg" alt="" width="88">
</picture>

# react-native-ble-bonded

Bluetooth Low Energy for React Native, built for connections that stay up.

Feedback and bug reports are welcome in [issues](https://github.com/devsilk-software/react-native-ble-bonded/issues).

Maintained by [Albert Liberski](https://github.com/aliberski) ([Devsilk](https://github.com/devsilk-software)), a former maintainer of
react-native-ble-plx.

## Built on

- **[Nitro Modules](https://nitro.margelo.com):** calls go straight from JavaScript to Swift and Kotlin through JSI,
  on the New Architecture. The Swift and Kotlin interfaces are generated from one TypeScript spec, so the JavaScript
  and native sides can't drift apart.
- **Swift Package Manager on iOS:** the library is a Swift package and builds with React Native's Swift Package
  Manager support, without CocoaPods.
- **Swift 6 and Kotlin coroutines:** the native code passes Swift 6's strict concurrency checks on iOS and uses
  coroutines on Android, with the same structure and the same behaviours on both.

## Documentation

**[devsilk-software.github.io/react-native-ble-bonded](https://devsilk-software.github.io/react-native-ble-bonded)**

- [Install](https://devsilk-software.github.io/react-native-ble-bonded/guide/install): requirements and setup on iOS and Android
- [Getting started](https://devsilk-software.github.io/react-native-ble-bonded/guide/getting-started): a first app, step by step
- [Using Bonded](https://devsilk-software.github.io/react-native-ble-bonded/guide/usage): a quick tour of the API, errors and diagnostics
- [In the background](https://devsilk-software.github.io/react-native-ble-bonded/guide/background): what survives the app being killed, and the setup it needs
- [What's in it](https://devsilk-software.github.io/react-native-ble-bonded/guide/status)
- [Migrating from react-native-ble-plx](https://devsilk-software.github.io/react-native-ble-bonded/guide/migrating-from-ble-plx): the API side by side
- [Migrating from react-native-ble-manager](https://devsilk-software.github.io/react-native-ble-bonded/guide/migrating-from-ble-manager): the API side by side
- [Glossary](https://devsilk-software.github.io/react-native-ble-bonded/glossary), for the Bluetooth terms

## Requirements

| | Minimum |
|---|---|
| React Native | 0.88, New Architecture (the old architecture isn't supported) |
| Nitro Modules | `react-native-nitro-modules` and `nitro-core` `1.0.0-alpha.nightly.138.g43e09c161101`, exactly |
| iOS | 16.0, built with Xcode 27 (Swift 6.4) or newer, through Swift Package Manager (not CocoaPods) |
| Android | 7.0 (API 24); compileSdk 36; JDK 17 |
| Node | 22.13, React Native 0.88's own minimum |
| Expo | SDK 58, in a development build; experimental on iOS: see [Expo](https://devsilk-software.github.io/react-native-ble-bonded/guide/expo) |

## Install

```sh
npm install react-native-ble-bonded react-native-nitro-modules@1.0.0-alpha.nightly.138.g43e09c161101 nitro-core@1.0.0-alpha.nightly.138.g43e09c161101
```

Then the [iOS and Android setup](https://devsilk-software.github.io/react-native-ble-bonded/guide/install#steps).

## Developing

See [CONTRIBUTING.md](https://github.com/devsilk-software/react-native-ble-bonded/blob/master/CONTRIBUTING.md).

## Licence

MIT © Devsilk
