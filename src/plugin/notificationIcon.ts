import { copyFileSync, existsSync, mkdirSync, rmSync } from 'node:fs'
import { extname, join, resolve } from 'node:path'

// Not bonded_notification_icon: that's Bonded's own drawable, and Android would show it on some screens instead.
export const ICON_RESOURCE = 'bonded_app_notification_icon'

// A notification icon is 24 dp: 96 pixels at xxxhdpi, which Android scales down for other screens.
const FOLDERS: Record<string, string> = { '.png': 'drawable-xxxhdpi', '.xml': 'drawable' }

export const isNotificationIcon = (path: string) => extname(path) in FOLDERS

export function copyNotificationIcon(icon: string, projectRoot: string, androidRoot: string) {
  const source = resolve(projectRoot, icon)
  if (!existsSync(source)) {
    throw new Error(`react-native-ble-bonded: foregroundService.icon "${icon}" doesn't exist in ${projectRoot}.`)
  }
  for (const [extension, folder] of Object.entries(FOLDERS)) {
    const directory = join(androidRoot, 'app/src/main/res', folder)
    const target = join(directory, `${ICON_RESOURCE}${extension}`)
    // An icon left from an earlier prebuild would win over, or clash with, the new one.
    rmSync(target, { force: true })
    if (extension === extname(icon)) {
      mkdirSync(directory, { recursive: true })
      copyFileSync(source, target)
    }
  }
}
