import { withAndroidManifest, withDangerousMod, withInfoPlist, type ConfigPlugin } from 'expo/config-plugins'
import { addBondedToAndroidManifest } from './androidManifest'
import { addBluetoothToInfoPlist } from './infoPlist'
import { copyNotificationIcon, isNotificationIcon } from './notificationIcon'
import type { BondedPluginOptions } from './options'

export type { BondedPluginOptions, ForegroundServiceOptions } from './options'

/** Sets up an Expo app's native projects for Bonded during `expo prebuild`. */
export const withBonded: ConfigPlugin<BondedPluginOptions | void> = (config, options) => {
  const settings = options ?? {}
  const icon = settings.foregroundService ? settings.foregroundService.icon : undefined
  checkOptions(settings, icon)

  config = withInfoPlist(config, (plist) => {
    addBluetoothToInfoPlist(plist.modResults, settings)
    return plist
  })
  config = withAndroidManifest(config, (manifest) => {
    addBondedToAndroidManifest(manifest.modResults, settings, manifest.android?.permissions ?? [])
    return manifest
  })
  if (icon === undefined) return config
  return withDangerousMod(config, [
    'android',
    (project) => {
      copyNotificationIcon(icon, project.modRequest.projectRoot, project.modRequest.platformProjectRoot)
      return project
    },
  ])
}

function checkOptions({ background, foregroundService }: BondedPluginOptions, icon: string | undefined) {
  if (foregroundService && !background) {
    throw new Error("react-native-ble-bonded: foregroundService's settings need background: true, since the service runs only then.")
  }
  if (icon !== undefined && !isNotificationIcon(icon)) {
    throw new Error(`react-native-ble-bonded: foregroundService.icon must be a .png or .xml file, not "${icon}".`)
  }
}
