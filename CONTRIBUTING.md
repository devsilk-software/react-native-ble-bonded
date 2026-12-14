# Contributing

```sh
yarn install
yarn specs              # regenerate Nitro's code after changing src/specs
yarn typecheck && yarn lint && yarn test
yarn test:ios           # Swift tests, on the Mac
yarn test:android       # Kotlin tests, on the JVM
yarn check:behaviours   # every behaviour tested on both platforms
```

`example/` is a bare React Native app with two JavaScript apps on one native project: the example in `src/`, which
shows how to use Bonded, and the tester in `tester/`, which tries every feature against the Mac test peripheral in
[`tools/test-peripheral`](https://github.com/devsilk-software/react-native-ble-bonded/tree/master/tools/test-peripheral)
and runs the end-to-end tests:

```sh
yarn build              # compile src into lib, which the app's Metro loads
cd example
yarn spm --yes          # once after cloning: sets up Swift Package Manager for iOS
yarn ios                # the example; or: yarn android
yarn ios:tester         # the tester; or: yarn android:tester
```

Read the [architecture](docs/architecture.md) before adding a feature. The decisions behind the
design are in the [decisions](docs/decisions.md).
