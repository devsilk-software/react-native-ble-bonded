import type { InfoPlist } from 'expo/config-plugins'
import type { BondedPluginOptions } from './options'

const DEFAULT_USAGE = 'Allow $(PRODUCT_NAME) to connect to Bluetooth devices'

export function addBluetoothToInfoPlist(plist: InfoPlist, { bluetoothUsage, background }: BondedPluginOptions) {
  plist.NSBluetoothAlwaysUsageDescription = bluetoothUsage ?? plist.NSBluetoothAlwaysUsageDescription ?? DEFAULT_USAGE
  if (background) {
    plist.UIBackgroundModes = [...new Set([...(plist.UIBackgroundModes ?? []), 'bluetooth-central'])]
  }
}
