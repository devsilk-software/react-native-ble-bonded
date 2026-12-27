import { AndroidConfig } from 'expo/config-plugins'
import { ICON_RESOURCE } from './notificationIcon'
import type { BondedPluginOptions } from './options'

type AndroidManifest = AndroidConfig.Manifest.AndroidManifest
interface Permission {
  'android:name': string
  'android:maxSdkVersion'?: string
  'android:usesPermissionFlags'?: string
}

const { addMetaDataItemToMainApplication, getMainApplicationOrThrow } = AndroidConfig.Manifest
const { ensurePermissionNameFormat } = AndroidConfig.Permissions

const LOCATION = 'android.permission.ACCESS_FINE_LOCATION'
const UP_TO_ANDROID_11 = { 'android:maxSdkVersion': '30' }

/** Writes the entries the install and background guides list. `appPermissions` are those the app asks for itself. */
export function addBondedToAndroidManifest(androidManifest: AndroidManifest, options: BondedPluginOptions, appPermissions: string[]) {
  const existing = (androidManifest.manifest['uses-permission'] ?? []).map((entry) => entry.$ as Permission)
  const appUsesLocation =
    appPermissions.map(ensurePermissionNameFormat).includes(LOCATION) ||
    existing.some((permission) => permission['android:name'] === LOCATION && !permission['android:maxSdkVersion'])
  const permissions = [...bluetoothPermissions(options, appUsesLocation), ...backgroundPermissions(options)]
  const names = permissions.map((permission) => permission['android:name'])
  androidManifest.manifest['uses-permission'] = [
    ...existing.filter((permission) => !names.includes(permission['android:name'])),
    ...permissions,
  ].map((permission) => ({ $: permission }))

  const application = getMainApplicationOrThrow(androidManifest)
  for (const [name, value, type] of serviceSettings(options)) {
    if (value !== undefined) addMetaDataItemToMainApplication(application, `com.devsilk.bonded.${name}`, value, type)
  }
}

function bluetoothPermissions({ neverForLocation = true }: BondedPluginOptions, appUsesLocation: boolean): Permission[] {
  return [
    { 'android:name': 'android.permission.BLUETOOTH_SCAN', ...(neverForLocation && { 'android:usesPermissionFlags': 'neverForLocation' }) },
    { 'android:name': 'android.permission.BLUETOOTH_CONNECT' },
    { 'android:name': 'android.permission.BLUETOOTH', ...UP_TO_ANDROID_11 },
    { 'android:name': 'android.permission.BLUETOOTH_ADMIN', ...UP_TO_ANDROID_11 },
    // A limit here would also take location away from an app that uses it for something else.
    { 'android:name': LOCATION, ...(neverForLocation && !appUsesLocation && UP_TO_ANDROID_11) },
    // From Android 12, an app can't ask for the precise location without the approximate one.
    ...(neverForLocation ? [] : [{ 'android:name': 'android.permission.ACCESS_COARSE_LOCATION' }]),
  ]
}

function backgroundPermissions({ background, foregroundService }: BondedPluginOptions): Permission[] {
  if (!background || foregroundService === false) return []
  return [
    { 'android:name': 'android.permission.FOREGROUND_SERVICE' },
    { 'android:name': 'android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE' },
    { 'android:name': 'android.permission.POST_NOTIFICATIONS' },
  ]
}

function serviceSettings({ foregroundService }: BondedPluginOptions): [name: string, value: string | undefined, type?: 'resource'][] {
  if (foregroundService === undefined) return []
  if (foregroundService === false) return [['foregroundService', 'false']]
  const { title, text, channel, icon } = foregroundService
  return [
    ['notification.title', title],
    ['notification.text', text],
    ['notification.channel', channel],
    ['notification.icon', icon && `@drawable/${ICON_RESOURCE}`, 'resource'],
  ]
}
