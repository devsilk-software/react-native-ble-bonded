export interface BondedPluginOptions {
  /** Why the app uses Bluetooth, shown when iOS asks the user (`NSBluetoothAlwaysUsageDescription`). */
  bluetoothUsage?: string
  /** Keeps connections up in the background: iOS's background mode, Android's foreground service. Default `false`. */
  background?: boolean
  /** Says the app doesn't derive location from scans, so Android 12+ scans without location permission. Default `true`. */
  neverForLocation?: boolean
  /** The notification of Android's foreground service, or `false` for an app that runs its own service. */
  foregroundService?: ForegroundServiceOptions | false
}

export interface ForegroundServiceOptions {
  /** The app's name by default. */
  title?: string
  text?: string
  /** The notification channel's name in the system settings. */
  channel?: string
  /** A white-on-transparent PNG, 96 × 96, or a vector drawable, relative to the project. */
  icon?: string
}
