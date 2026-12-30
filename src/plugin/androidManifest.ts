import { AndroidConfig } from 'expo/config-plugins'
import { ICON_RESOURCE } from './notificationIcon'
import type { BondedPluginOptions } from './options'

type AndroidManifest = AndroidConfig.Manifest.AndroidManifest
interface Permission {
  'android:name': string
  'android:maxSdkVersion'?: string
  'android:usesPermissionFlags'?: string
  'tools:node'?: string
}

const { addMetaDataItemToMainApplication, getMainApplicationOrThrow } = AndroidConfig.Manifest
const { ensurePermissionNameFormat } = AndroidConfig.Permissions

const LOCATION = 'android.permission.ACCESS_FINE_LOCATION'
const UP_TO_ANDROID_11 = { 'android:maxSdkVersion': '30' }

/** Writes the entries the install and background guides list. `appPermissions` are those the app asks for itself. */
export function addBondedToAndroidManifest(androidManifest: AndroidManifest, options: BondedPluginOptions, appPermissions: string[]) {
  const entries = (androidManifest.manifest['uses-permission'] ?? []).map((entry) => entry.$ as Permission)
  // What app.json's blockedPermissions takes out of the app stays out.
  const blocked = entries.filter((permission) => permission['tools:node'] === 'remove').map((permission) => permission['android:name'])
  const permissions = [
    ...bluetoothPermissions(options, locationLimit(options, entries, appPermissions)),
    ...backgroundPermissions(options),
  ].filter((permission) => !blocked.includes(permission['android:name']))
  const names = permissions.map((permission) => permission['android:name'])
  androidManifest.manifest['uses-permission'] = [
    ...entries.filter((permission) => !names.includes(permission['android:name'])),
    ...permissions,
  ].map((permission) => ({ $: permission }))

  const application = getMainApplicationOrThrow(androidManifest)
  for (const [name, value, type] of serviceSettings(options)) {
    if (value !== undefined) addMetaDataItemToMainApplication(application, `com.devsilk.bonded.${name}`, value, type)
  }
}

// Bonded needs location up to Android 11. The entry is shared with the app and its other plugins, so it never gets a
// lower limit than they gave it.
function locationLimit({ neverForLocation = true }: BondedPluginOptions, entries: Permission[], appPermissions: string[]) {
  if (!neverForLocation || appPermissions.map(ensurePermissionNameFormat).includes(LOCATION)) return {}
  const limits = entries
    .filter((entry) => entry['android:name'] === LOCATION)
    .map((entry) => Number(entry['android:maxSdkVersion'] ?? Infinity))
  const limit = Math.max(30, ...limits)
  return limit === Infinity ? {} : { 'android:maxSdkVersion': String(limit) }
}

function bluetoothPermissions({ neverForLocation = true }: BondedPluginOptions, location: Partial<Permission>): Permission[] {
  return [
    { 'android:name': 'android.permission.BLUETOOTH_SCAN', ...(neverForLocation && { 'android:usesPermissionFlags': 'neverForLocation' }) },
    { 'android:name': 'android.permission.BLUETOOTH_CONNECT' },
    { 'android:name': 'android.permission.BLUETOOTH', ...UP_TO_ANDROID_11 },
    { 'android:name': 'android.permission.BLUETOOTH_ADMIN', ...UP_TO_ANDROID_11 },
    { 'android:name': LOCATION, ...location },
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
