# End-to-end tests

[Maestro](https://maestro.dev) flows that drive the tester app on a real phone against the
[Mac test peripheral](../../../tools/test-peripheral). Bluetooth needs real radios, so they run on a phone connected to
the Mac, never on a simulator or an emulator, and never in CI.

Each flow taps through the app as a person would and checks both ends: what the app shows, and what the peripheral
received.

## What it needs

- A Mac with Bluetooth on, and the terminal allowed to use it (System Settings › Privacy & Security › Bluetooth).
- The phone connected by cable, unlocked, with Bluetooth on, within a metre or two of the Mac.
- **Android:** USB debugging on, `adb` on the PATH, and Maestro:
  `curl -fsSL "https://get.maestro.mobile.dev" | bash`
- **iPhone:** Developer Mode on, Xcode, and [maestro-runner](https://devicelab.dev/open-source/maestro-runner), which
  runs the same flows on an iPhone (on iOS, Maestro itself drives only simulators):
  `curl -fsSL https://open.devicelab.dev/install/maestro-runner | bash`
  Set `E2E_TEAM_ID` to your Apple development team, and `E2E_IOS_APP_ID` if that team can't sign
  `com.devsilk.bonded.example`. Xcode must be signed in to that team's account. A personal team can't register the app
  ID of maestro-runner's own agent: also set `MAESTRO_DRIVER=wda` and `MAESTRO_WDA_BUNDLE_ID` to an app ID of yours.

## Running

From `example/`:

```sh
yarn e2e:android                                  # every flow
yarn e2e:ios flows/gatt                           # one folder
yarn e2e:ios flows/gatt/readsAndWrites.yaml --no-build
```

The script builds the tester in release mode and installs it, starts the test peripheral, runs the flows one after
another and stops the peripheral. Reports, screenshots of failures and the peripheral's log land in
`tester/e2e/results/`. On Android the script stops Maestro when it hangs: a minute after it has written its report, or
when its log hasn't changed for 5 minutes.

| Flag | Does |
|---|---|
| `--no-build` | uses the app that's already on the phone, which must be the tester: `yarn ios` or `yarn android` installs the example in its place |
| `--device <id>` | picks the phone when several are connected |
| `--slow` | includes the flows that wait for a timeout |
| `--drops` | includes the flows that switch the **Mac's** Bluetooth off and on to drop the connection. Everything else the Mac has on Bluetooth disconnects for a few seconds each time |

## The flows

| Folder | Checks |
|---|---|
| `flows/scan` | a scan finds the peripheral with and without the service filter, and only while it advertises |
| `flows/connection` | connecting and disconnecting, the remembered device and `ble.connect()` without a scan, waiting for a device that isn't there, cancelling, the timeout |
| `flows/gatt` | reads, writes with and without response, chunked writes arriving in order, cancelling one and a queued read, the refusals and their error codes, descriptors and the service list |
| `flows/notifications` | values arrive every second, stop on unsubscribe, and come back after connecting again |
| `flows/diagnostics` | the record of a connection and why it ended |
| `flows/extras` | connection priority on Android, devices the phone has connected, what iOS doesn't offer |
| `flows/background` | a minute in the background with the connection and its values kept, what a restart does to a connection the app ended or didn't end, and the system ending the app: the connection comes back, and on iOS the background relaunch receives values and hands its subscription to the screen without switching notifications off |
| `flows/reconnection` | with `--drops`: a drop reconnects by itself and the values resume, Disconnect stops it, so does `reconnectTimeout`, nothing reconnects without `autoReconnect`, a read or a connect with a timeout fails while reconnecting, diagnostics record it. On Android also the phone's own Bluetooth going off and on |

Pairing, a second device, walking out of range and anything else that needs hands or other hardware isn't here.

## Writing a flow

- One behaviour per file, named for it: `flows/gatt/writesInChunks.yaml`.
- Start with `helpers/start.yaml`: it resets the peripheral, launches the app, waits for Bluetooth and forgets what
  the app remembers, so every flow begins the same way. `helpers/connect.yaml` scans and connects.
- Find elements by test ID. The screens are long, so tap and check through `helpers/tap.yaml` and
  `helpers/expect.yaml`, which scroll to the element first. An outcome card's error code and text are
  `<id>-code` and `<id>-text`.
- Talk to the peripheral with `scripts/peripheral.js` (one request; its state lands in `output.peripheral`) and
  `scripts/peripheralUntil.js` (waits for a state). `scripts/wait.js` pauses when nothing on screen can be waited
  for. `scripts/phone.js` switches an Android phone's Bluetooth. `scripts/endApp.js` ends the app as the system does
  to free memory; send it to the background first (`pressKey: Home`).
- Tags decide where a flow runs: `android` or `ios` for one platform only, `slow`, `drops`.
- Keep to what both Maestro and maestro-runner understand: no `json()` (use `JSON.parse`), no shell commands.
- Anchor every `id` and `text`: `id: '^read$'`, `text: '^(?:connected)$'`. maestro-runner matches part of the text, so
  `read` also finds `write-read-only-descriptor` and `connected` also finds `disconnected`.
- Scroll with `centerElement: true`. maestro-runner counts an element under the fixed header as visible, and a tap
  there lands on the header.
