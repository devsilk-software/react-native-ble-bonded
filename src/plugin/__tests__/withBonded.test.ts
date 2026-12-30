import type { AndroidConfig, ConfigPlugin } from 'expo/config-plugins'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { withBonded, type BondedPluginOptions } from '..'

type ExpoConfig = Parameters<ConfigPlugin>[0]
type AndroidManifest = AndroidConfig.Manifest.AndroidManifest
type Permission = Record<string, string>

const LOCATION = 'android.permission.ACCESS_FINE_LOCATION'

const app = (config: Partial<ExpoConfig> = {}): ExpoConfig => ({ name: 'app', slug: 'app', ...config })

const manifestWith = (permissions: Permission[] = []): AndroidManifest => ({
  manifest: {
    '$': { 'xmlns:android': 'http://schemas.android.com/apk/res/android' },
    'queries': [],
    'uses-permission': permissions.map((permission) => ({ $: permission as { 'android:name': string } })),
    'application': [{ $: { 'android:name': '.MainApplication' } }],
  },
})

// Runs one of the plugin's mods the way `expo prebuild` does, on the given file contents.
async function runMod(config: ExpoConfig, platform: 'ios' | 'android', mod: string, modResults: unknown, projectRoot = '/app') {
  const { mods, ...rest } = config as ExpoConfig & {
    mods: Record<string, Record<string, (config: unknown) => Promise<{ modResults: unknown }>>>
  }
  const modRequest = { projectRoot, platformProjectRoot: join(projectRoot, platform), platform, modName: mod, introspect: false }
  const result = await mods[platform]![mod]!({ ...rest, modRequest, modResults })
  return result.modResults
}

async function infoPlist(options?: BondedPluginOptions, existing: Record<string, unknown> = {}) {
  return (await runMod(withBonded(app(), options), 'ios', 'infoPlist', existing)) as Record<string, unknown>
}

async function androidManifest(options?: BondedPluginOptions, existing = manifestWith(), config = app()) {
  const { manifest } = (await runMod(withBonded(config, options), 'android', 'manifest', existing)) as AndroidManifest
  return {
    permissions: (manifest['uses-permission'] ?? []).map((entry) => entry.$ as Permission),
    metaData: (manifest.application?.[0]?.['meta-data'] ?? []).map((entry) => entry.$),
  }
}

const named = (permissions: Permission[], name: string) => permissions.filter((permission) => permission['android:name'] === name)

describe('Info.plist', () => {
  it('says why the app uses Bluetooth', async () => {
    expect(await infoPlist({ bluetoothUsage: 'Connects to your sensor.' })).toEqual({
      NSBluetoothAlwaysUsageDescription: 'Connects to your sensor.',
    })
  })

  it('keeps the reason app.json already gives', async () => {
    const existing = { NSBluetoothAlwaysUsageDescription: 'Connects to your sensor.' }
    expect(await infoPlist(undefined, existing)).toEqual(existing)
  })

  it('gives a general reason when the app gives none', async () => {
    expect((await infoPlist()).NSBluetoothAlwaysUsageDescription).toBe('Allow $(PRODUCT_NAME) to connect to Bluetooth devices')
  })

  it('adds the background mode once, beside the ones the app has', async () => {
    const once = await infoPlist({ background: true }, { UIBackgroundModes: ['audio'] })
    expect(once.UIBackgroundModes).toEqual(['audio', 'bluetooth-central'])
    expect((await infoPlist({ background: true }, once)).UIBackgroundModes).toEqual(['audio', 'bluetooth-central'])
  })
})

describe('AndroidManifest.xml', () => {
  it('adds the permissions the install guide lists', async () => {
    const { permissions, metaData } = await androidManifest()
    expect(permissions).toEqual([
      { 'android:name': 'android.permission.BLUETOOTH_SCAN', 'android:usesPermissionFlags': 'neverForLocation' },
      { 'android:name': 'android.permission.BLUETOOTH_CONNECT' },
      { 'android:name': 'android.permission.BLUETOOTH', 'android:maxSdkVersion': '30' },
      { 'android:name': 'android.permission.BLUETOOTH_ADMIN', 'android:maxSdkVersion': '30' },
      { 'android:name': LOCATION, 'android:maxSdkVersion': '30' },
    ])
    expect(metaData).toEqual([])
  })

  it('replaces entries without the flags, and changes nothing when it runs again', async () => {
    const existing = manifestWith([
      { 'android:name': 'android.permission.INTERNET' },
      { 'android:name': 'android.permission.BLUETOOTH_SCAN' },
      { 'android:name': 'android.permission.BLUETOOTH' },
    ])
    const { permissions } = await androidManifest(undefined, existing)
    expect(permissions).toHaveLength(6)
    expect(named(permissions, 'android.permission.BLUETOOTH_SCAN')[0]).toHaveProperty('android:usesPermissionFlags', 'neverForLocation')
    expect((await androidManifest(undefined, manifestWith(permissions))).permissions).toEqual(permissions)
  })

  it.each(['android.permission.ACCESS_FINE_LOCATION', 'ACCESS_FINE_LOCATION'])(
    'leaves location unlimited when the app asks for %s itself',
    async (name) => {
      const { permissions } = await androidManifest(undefined, manifestWith(), app({ android: { permissions: [name] } }))
      expect(named(permissions, LOCATION)).toEqual([{ 'android:name': LOCATION }])
    }
  )

  it('leaves location unlimited when the manifest already has it so', async () => {
    const { permissions } = await androidManifest(undefined, manifestWith([{ 'android:name': LOCATION }]))
    expect(named(permissions, LOCATION)).toEqual([{ 'android:name': LOCATION }])
  })

  it('keeps a higher limit another plugin gave location', async () => {
    const limited = { 'android:name': LOCATION, 'android:maxSdkVersion': '32' }
    const { permissions } = await androidManifest(undefined, manifestWith([limited]))
    expect(named(permissions, LOCATION)).toEqual([limited])
  })

  it('leaves out the permissions the app blocks', async () => {
    const blocked = [LOCATION, 'android.permission.POST_NOTIFICATIONS'].map((name) => ({ 'android:name': name, 'tools:node': 'remove' }))
    const { permissions } = await androidManifest({ background: true }, manifestWith(blocked))
    expect(named(permissions, LOCATION)).toEqual([blocked[0]])
    expect(named(permissions, 'android.permission.POST_NOTIFICATIONS')).toEqual([blocked[1]])
  })

  it('lets scans tell the location with neverForLocation: false', async () => {
    const { permissions } = await androidManifest({ neverForLocation: false })
    expect(named(permissions, 'android.permission.BLUETOOTH_SCAN')).toEqual([{ 'android:name': 'android.permission.BLUETOOTH_SCAN' }])
    expect(named(permissions, LOCATION)).toEqual([{ 'android:name': LOCATION }])
    expect(named(permissions, 'android.permission.ACCESS_COARSE_LOCATION')).toHaveLength(1)
  })

  it('adds the foreground service permissions for the background', async () => {
    const names = (await androidManifest({ background: true })).permissions.map((permission) => permission['android:name'])
    expect(names).toEqual(
      expect.arrayContaining([
        'android.permission.FOREGROUND_SERVICE',
        'android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE',
        'android.permission.POST_NOTIFICATIONS',
      ])
    )
  })

  it("sets the notification's title, text, channel and icon", async () => {
    const foregroundService = { title: 'Pulse', text: 'Keeping your sensor connected', channel: 'Sensor', icon: './assets/sensor.png' }
    expect((await androidManifest({ background: true, foregroundService })).metaData).toEqual([
      { 'android:name': 'com.devsilk.bonded.notification.title', 'android:value': 'Pulse' },
      { 'android:name': 'com.devsilk.bonded.notification.text', 'android:value': 'Keeping your sensor connected' },
      { 'android:name': 'com.devsilk.bonded.notification.channel', 'android:value': 'Sensor' },
      { 'android:name': 'com.devsilk.bonded.notification.icon', 'android:resource': '@drawable/bonded_app_notification_icon' },
    ])
  })

  it("turns Bonded's service off for an app with its own", async () => {
    const { permissions, metaData } = await androidManifest({ background: true, foregroundService: false })
    expect(metaData).toEqual([{ 'android:name': 'com.devsilk.bonded.foregroundService', 'android:value': 'false' }])
    expect(named(permissions, 'android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE')).toEqual([])
  })
})

describe('the notification icon', () => {
  let projectRoot: string
  const drawable = (path: string) => join(projectRoot, 'android/app/src/main/res', path)
  const addIcon = (icon: string) =>
    runMod(withBonded(app(), { background: true, foregroundService: { icon } }), 'android', 'dangerous', undefined, projectRoot)

  beforeEach(() => {
    projectRoot = mkdtempSync(join(tmpdir(), 'bonded-plugin-'))
    mkdirSync(join(projectRoot, 'assets'))
    writeFileSync(join(projectRoot, 'assets/sensor.png'), 'png')
    writeFileSync(join(projectRoot, 'assets/sensor.xml'), '<vector/>')
  })
  afterEach(() => rmSync(projectRoot, { recursive: true }))

  it('is copied into the Android project', async () => {
    await addIcon('./assets/sensor.png')
    expect(readFileSync(drawable('drawable-xxxhdpi/bonded_app_notification_icon.png'), 'utf8')).toBe('png')
  })

  it('replaces the one from an earlier run', async () => {
    await addIcon('./assets/sensor.png')
    await addIcon('./assets/sensor.xml')
    expect(existsSync(drawable('drawable/bonded_app_notification_icon.xml'))).toBe(true)
    expect(existsSync(drawable('drawable-xxxhdpi/bonded_app_notification_icon.png'))).toBe(false)
  })

  it('names the file it could not find', async () => {
    await expect(addIcon('./assets/missing.png')).rejects.toThrow('./assets/missing.png')
  })
})

describe('wrong options', () => {
  it('rejects an icon that is neither a PNG nor a vector drawable', () => {
    expect(() => withBonded(app(), { background: true, foregroundService: { icon: './assets/sensor.svg' } })).toThrow('.png or .xml')
  })

  it('rejects notification settings without the background', () => {
    expect(() => withBonded(app(), { foregroundService: { title: 'Pulse' } })).toThrow('background: true')
  })
})
