# Contributing

```sh
yarn install
yarn specs              # regenerate Nitro's code after changing src/specs
yarn typecheck && yarn lint && yarn test
yarn test:ios           # Swift tests, on the Mac
yarn test:android       # Kotlin tests, on the JVM
yarn check:behaviours   # every behaviour tested on both platforms
```

The example app in `example/` is the device-test app, a bare React Native app, with a Mac test peripheral in
[`tools/test-peripheral`](https://github.com/devsilk-software/react-native-ble-bonded/tree/master/tools/test-peripheral):

```sh
yarn build              # compile src into lib, which the example app's Metro loads
cd example
yarn spm --yes          # once after cloning: sets up Swift Package Manager for iOS
yarn ios                # or: yarn android
```

Read the [architecture](./architecture.md) before adding a feature. The decisions behind the
design are in the [decisions](./decisions.md).
