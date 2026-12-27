# In the background

A connection your app didn't end stays up in the background and comes back after the app restarts. Bonded saves the
connections and subscriptions you haven't ended, and when the app starts again it reconnects them before your code
asks, with the options they connected with; there's nothing to call. `disconnect()`, `forget()`, a
`reconnectTimeout` that ran out and a removed bond end a connection for good; a connection made with
`autoReconnect: false` isn't brought back after a drop or a restart. Values that arrive while no JavaScript listens
wait natively and reach your `onValue` first, in order, once you subscribe again. Each subscription keeps up to 1 MB,
counting 32 bytes per value on top of its length; past that the oldest values go, and `onError` reports how many.

You turn the background on in the native project; JavaScript has no switch for it. In an Expo app, the config plugin's
[`background` and `foregroundService` options](./expo.md#configure-the-app) write the entries below.

**iOS:** add the `bluetooth-central` background mode to `Info.plist`:

```xml
<key>UIBackgroundModes</key>
<array>
  <string>bluetooth-central</string>
</array>
```

Bonded then uses Core Bluetooth's state restoration: when iOS ends the app to free memory, it keeps the connections,
and relaunches the app in the background when one of them has something to deliver. iOS doesn't relaunch an app the
user swiped away, until the user opens it again.

**Android:** declare the foreground service's permissions in `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

Bonded then runs a foreground service of type `connectedDevice` while a device is connected or reconnecting, which
keeps the app's process, and its connections, running. Android requires a notification while it runs; set its text
with `<meta-data>` inside `<application>`:

```xml
<meta-data android:name="com.devsilk.bonded.notification.text" android:value="Keeping your sensor connected" />
```

`com.devsilk.bonded.notification.title` (the app's name by default) and `.channel` (the channel's name in the system
settings, "Bluetooth connections" by default) work the same way. The icon is a drawable, so it takes
`android:resource`: `<meta-data android:name="com.devsilk.bonded.notification.icon" android:resource="@drawable/ic_sensor" />`
(Bonded's Bluetooth icon by default). An app with its own foreground service turns Bonded's off with
`<meta-data android:name="com.devsilk.bonded.foregroundService" android:value="false" />`. Android starts a
foreground service only while the app is visible and allowed to connect (`BLUETOOTH_CONNECT`), so it starts when a
device connects, and its notification shows from then on. A connection restored while the app isn't visible gets the
service the next time the app is opened, or at once for an associated device (below).

From Android 13, the notification shows only once the user allowed the app's notifications. Ask before the first
connection, for example with `PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS)` from
`react-native`. Without it the service runs all the same and keeps the connections; Android just doesn't show its
notification.

**After a swipe on Android:** the service usually keeps the app running, but some makers stop apps anyway. For a
device to wake the app after that, associate it once with Android's Companion Device Manager:

```ts
await ble.device(id).android.associate() // shows Android's dialog; the device must be nearby and advertising
```

An associated device wakes the app when it comes near (Android 12 and later), and Bonded reconnects it if the app
hadn't ended the connection. `disassociate()` and `forget()` end the association. A force stop in the system settings
stops everything until the user opens the app; the association stays, but wakes nothing until then.

**Running your code in the background:** on Android, without a screen open, your components don't run. Set a
background task in `index.js` for code that should:

```ts
AppRegistry.registerComponent(appName, () => App)
ble.setBackgroundTask(async () => {
  // Subscribe once the device is connected again; the values received meanwhile arrive first.
  // Detach the subscription when the app opens, so a screen can subscribe: one subscription per characteristic.
  // detach(), unlike remove(), keeps notifications on, and the screen's subscribe gets the values in between.
  // Detach only when something subscribes again soon; to stop for good, use remove().
})
```

On Android it runs when an associated device comes near while no screen is open, starting JavaScript without a
screen (Headless JS) when needed. On iOS it runs when iOS launches the app in the background; such a launch mounts
your components too, so keep each characteristic's subscription in one place. Without a task, values wait until the
app subscribes.

## Makers that stop apps on Android

Some Android makers stop apps in the background despite the foreground service. Ask your users to exempt your app:

- **Samsung:** Settings › Battery › Background usage limits: not in "Sleeping apps" or "Deep sleeping apps"; add
  it to "Never sleeping apps".
- **Xiaomi, Redmi, POCO:** the app's settings › Autostart on, and Battery saver › No restrictions.
- **Huawei, Honor:** Settings › Battery › App launch › the app: Manage manually, with all three switches on.
- **OnePlus, Oppo, Realme, Vivo:** the app's battery settings: allow background activity, and don't optimise.

[dontkillmyapp.com](https://dontkillmyapp.com) keeps the steps for each maker and Android version.

## App review

- **Apple** reviews the `bluetooth-central` background mode. Say in the review notes which Bluetooth accessory the app
  stays connected to, and what the user gets from it in the background.
- **Google Play** asks for the `connectedDevice` foreground service in the Play Console (App content › Foreground
  service permissions): what the service does for the user, and a short video of it in use.
