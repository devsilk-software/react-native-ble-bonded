#!/usr/bin/env node
// Runs the end-to-end flows on a phone connected to this Mac, against the Mac test peripheral (README.md).
//
//   node tester/e2e/run.mjs android                      every flow for Android
//   node tester/e2e/run.mjs ios flows/gatt               the flows in one folder
//   node tester/e2e/run.mjs ios flows/gatt/readsAndWrites.yaml --no-build
//
// --no-build       use the app that's already installed
// --device <id>    the phone to use, when more than one is connected
// --slow           include the flows that wait for a timeout
// --drops          include the flows that switch the Mac's Bluetooth off and on to drop the connection

import { spawn, spawnSync } from 'node:child_process'
import { createServer } from 'node:http'
import { existsSync, mkdirSync, openSync, readFileSync, readdirSync, rmSync, statSync } from 'node:fs'
import { dirname, join, relative, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const e2e = dirname(fileURLToPath(import.meta.url))
const example = resolve(e2e, '..', '..')
const peripheralTool = resolve(example, '..', 'tools', 'test-peripheral')
const peripheralPort = 8737
const phonePort = 8738

const args = process.argv.slice(2)
const platform = args.find((arg) => arg === 'ios' || arg === 'android')
const isOn = (flag) => args.includes(flag)
const valueOf = (flag) => (args.includes(flag) ? args[args.indexOf(flag) + 1] : undefined)
const chosen = args.filter((arg, index) => !arg.startsWith('--') && arg !== platform && args[index - 1] !== '--device')

if (platform == null) fail('Say which phone: node tester/e2e/run.mjs ios, or node tester/e2e/run.mjs android')

const results = join(e2e, 'results', platform)
rmSync(results, { recursive: true, force: true })
mkdirSync(results, { recursive: true })

let peripheral
let phone
let flowRun
let isPhoneBluetoothOff = false
// Ctrl-C ends the flows and falls through to the tidying up below, which puts the Mac's Bluetooth back.
for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => {
    process.exitCode = 130
    flowRun?.kill(signal)
  })
}
let device
try {
  device = valueOf('--device') ?? connectedPhone()
  const app = isOn('--no-build') ? undefined : build()
  if (app != null && platform === 'android') run('adb', ['-s', device, 'install', '-r', app])
  peripheral = await startPeripheral()
  phone = controlPhone(device)
  if (process.exitCode == null) {
    const status = await runFlows(device, app)
    process.exitCode ??= status
  }
} catch (error) {
  console.error(`\n${error.message}`)
  process.exitCode ??= 1
} finally {
  phone?.close()
  // A flow that failed half way may have left Bluetooth off, on the phone or on the Mac.
  if (isPhoneBluetoothOff) switchPhoneBluetooth(device, true)
  if (peripheral != null) {
    if (isOn('--drops')) await fetch(`http://127.0.0.1:${peripheralPort}/bluetooth?on=true`, { method: 'POST' }).catch(() => {})
    peripheral.kill()
  }
}

function fail(message) {
  console.error(message)
  process.exit(1)
}

function run(command, commandArgs, options = {}) {
  console.log(`\n$ ${command} ${commandArgs.join(' ')}`)
  const { status, error } = spawnSync(command, commandArgs, { stdio: 'inherit', ...options })
  if (error?.code === 'ENOENT') throw new Error(`${command} isn't installed, or isn't on the PATH (README.md, "What it needs").`)
  if (status !== 0) throw new Error(`${command} failed.`)
}

function read(command, commandArgs) {
  const { stdout, error } = spawnSync(command, commandArgs, { encoding: 'utf8' })
  if (error?.code === 'ENOENT') throw new Error(`${command} isn't installed, or isn't on the PATH (README.md, "What it needs").`)
  return stdout ?? ''
}

// Bluetooth needs a real phone: simulators and emulators have none.
function connectedPhone() {
  const phones = platform === 'android' ? androidPhones() : iPhones()
  if (phones.length === 0) throw new Error(`No ${platform === 'android' ? 'Android phone' : 'iPhone'} is connected to this Mac.`)
  if (phones.length > 1) throw new Error(`Several phones are connected: choose one with --device (${phones.join(', ')}).`)
  return phones[0]
}

function androidPhones() {
  return read('adb', ['devices'])
    .split('\n')
    .slice(1)
    .map((line) => line.split('\t'))
    .filter(([serial, state]) => state === 'device' && !serial.startsWith('emulator-'))
    .map(([serial]) => serial)
}

function iPhones() {
  const list = join(results, 'devices.json')
  read('xcrun', ['devicectl', 'list', 'devices', '--json-output', list])
  const devices = existsSync(list) ? (JSON.parse(readFileSync(list, 'utf8')).result?.devices ?? []) : []
  return devices.filter(isCabledIPhone).map((device) => device.hardwareProperties.udid)
}

// The list also holds watches, and phones this Mac only knows over Wi-Fi.
function isCabledIPhone(device) {
  const { reality, deviceType } = device.hardwareProperties ?? {}
  return reality === 'physical' && ['iPhone', 'iPad'].includes(deviceType) && device.connectionProperties?.transportType === 'wired'
}

// A release build: its JavaScript is inside the app, so the phone needs no Metro.
function build() {
  if (platform === 'android') {
    run('./gradlew', ['assembleRelease', '-PreactNativeArchitectures=arm64-v8a', '-PjsEntry=index.tester', '--console=plain', '-q'], {
      cwd: join(example, 'android'),
    })
    return join(example, 'android', 'app', 'build', 'outputs', 'apk', 'release', 'app-release.apk')
  }
  const derivedData = join(example, 'ios', 'build', 'e2e')
  run(
    'xcodebuild',
    [
      ...['-project', 'BondedExample.xcodeproj', '-scheme', 'BondedExample', '-configuration', 'Release'],
      ...['-destination', 'generic/platform=iOS', '-derivedDataPath', derivedData, '-allowProvisioningUpdates', '-quiet'],
      'JS_ENTRY=index.tester',
      `DEVELOPMENT_TEAM=${teamId()}`,
      `PRODUCT_BUNDLE_IDENTIFIER=${appId()}`,
      'build',
    ],
    { cwd: join(example, 'ios') }
  )
  return join(derivedData, 'Build', 'Products', 'Release-iphoneos', 'BondedExample.app')
}

function isPassingReport(junit) {
  return junit.includes('<testsuite') && !/(failures|errors)="[1-9]/.test(junit)
}

function teamId() {
  const team = process.env.E2E_TEAM_ID ?? process.env.DEVELOPMENT_TEAM
  if (team == null) throw new Error('Set E2E_TEAM_ID to your Apple development team: an iPhone only runs an app signed by one.')
  return team
}

function appId() {
  return (platform === 'ios' ? process.env.E2E_IOS_APP_ID : undefined) ?? 'com.devsilk.bonded.example'
}

function peripheralState() {
  return fetch(`http://127.0.0.1:${peripheralPort}/state`).then(
    (response) => response.json(),
    () => undefined
  )
}

async function startPeripheral() {
  if ((await peripheralState()) != null) {
    throw new Error(`Another test peripheral already answers on port ${peripheralPort}. Stop it (pkill TestPeripheral) and run again.`)
  }
  run('swift', ['build', '-c', 'release'], { cwd: peripheralTool })
  const flags = ['--control-port', String(peripheralPort), ...(isOn('--drops') ? ['--allow-bluetooth-power'] : [])]
  const log = openSync(join(results, 'peripheral.log'), 'w')
  // In its own process group: Ctrl-C must not end it before it has put the Mac's Bluetooth back.
  const tool = spawn(join(peripheralTool, '.build', 'release', 'TestPeripheral'), flags, { stdio: ['ignore', log, log], detached: true })
  for (let attempt = 0; attempt < 40 && tool.exitCode == null; attempt++) {
    await new Promise((resolve) => setTimeout(resolve, 500))
    if ((await peripheralState())?.isAdvertising) return tool
  }
  tool.kill()
  throw new Error(
    "The Mac test peripheral isn't advertising. Turn the Mac's Bluetooth on, and let this terminal use Bluetooth " +
      `(System Settings › Privacy & Security › Bluetooth). Its log is ${relative(process.cwd(), join(results, 'peripheral.log'))}.`
  )
}

// Flows can't run commands on the Mac, so they ask this server to act on the phone. POST /bluetooth?on=false switches
// an Android phone's Bluetooth through adb; an iPhone has nothing like it. POST /app/end ends the app as the system
// does to free memory, on either phone.
function controlPhone(device) {
  return createServer((request, response) => {
    const url = new URL(request.url, 'http://127.0.0.1')
    const on = url.searchParams.get('on')
    const answer = (isDone) => response.writeHead(isDone ? 200 : 500, { 'Content-Type': 'application/json' }).end('{}')
    if (request.method === 'POST' && url.pathname === '/bluetooth' && platform === 'android' && (on === 'true' || on === 'false')) {
      answer(switchPhoneBluetooth(device, on === 'true'))
    } else if (request.method === 'POST' && url.pathname === '/app/end') {
      answer(endApp(device))
    } else {
      response.writeHead(404).end('{}')
    }
  }).listen(phonePort, '127.0.0.1')
}

// Flows send the app to the background first, as the system ends only apps there. On Android `am kill` spares a
// process running a foreground service, which Bonded's is, so `am crash` ends it instead. On iOS the system sends
// SIGKILL, and Core Bluetooth's state restoration then relaunches the app.
function endApp(device) {
  if (platform === 'android') return spawnSync('adb', ['-s', device, 'shell', 'am', 'crash', appId()]).status === 0
  const list = join(results, 'processes.json')
  read('xcrun', ['devicectl', 'device', 'info', 'processes', '--device', device, '--json-output', list])
  const processes = JSON.parse(readFileSync(list, 'utf8')).result?.runningProcesses ?? []
  const app = processes.find((process) => process.executable?.endsWith('/BondedExample.app/BondedExample'))
  if (app == null) return false
  const kill = ['devicectl', 'device', 'process', 'terminate', '--device', device, '--pid', String(app.processIdentifier), '--kill']
  return spawnSync('xcrun', kill).status === 0
}

function switchPhoneBluetooth(device, isOn) {
  const action = isOn ? 'enable' : 'disable'
  // Which of the two commands a phone has depends on its Android version.
  const isSwitched = [
    ['svc', 'bluetooth'],
    ['cmd', 'bluetooth_manager'],
  ].some((command) => spawnSync('adb', ['-s', device, 'shell', ...command, action]).status === 0)
  if (isSwitched) isPhoneBluetoothOff = !isOn
  return isSwitched
}

function flowFiles(path) {
  if (statSync(path).isFile()) return [path]
  return readdirSync(path)
    .sort()
    .flatMap((entry) => flowFiles(join(path, entry)))
    .filter((file) => file.endsWith('.yaml'))
}

// Maestro drives an Android phone; an iPhone needs maestro-runner, which signs its own driver for the phone.
function runFlows(device, app) {
  const paths = (chosen.length > 0 ? chosen : ['flows']).map((path) => resolve(existsSync(path) ? path : join(e2e, path)))
  const flows = paths.flatMap(flowFiles).map((file) => relative(e2e, file))
  const excluded = [platform === 'android' ? 'ios' : 'android', ...(isOn('--slow') ? [] : ['slow']), ...(isOn('--drops') ? [] : ['drops'])]
  const env = { APP_ID: appId(), PERIPHERAL: `http://127.0.0.1:${peripheralPort}`, PHONE: `http://127.0.0.1:${phonePort}` }
  const envArgs = Object.entries(env).flatMap(([name, value]) => ['-e', `${name}=${value}`])
  const [command, commandArgs] =
    platform === 'android'
      ? [
          'maestro',
          [
            ...['--device', device, 'test', ...envArgs, `--exclude-tags=${excluded.join(',')}`],
            ...['--format', 'JUNIT', '--output', join(results, 'junit.xml'), '--debug-output', results, '--flatten-debug-output'],
            ...flows,
          ],
        ]
      : [
          'maestro-runner',
          [
            ...['--platform', 'ios', '--device', device, '--team-id', teamId(), '--output', results, '--flatten'],
            ...(app != null ? ['--app-file', app] : []),
            ...envArgs,
            ...excluded.flatMap((tag) => ['--exclude-tags', tag]),
            ...['test', ...flows],
          ],
        ]
  console.log(`\n$ ${command} ${commandArgs.join(' ')}`)
  // Never spawnSync: the flows call the servers in this script while they run.
  flowRun = spawn(command, commandArgs, { stdio: 'inherit', cwd: e2e })
  // Maestro sometimes keeps running after it has written its report and printed the results: stop it a minute later.
  // A run whose log stays still for 5 minutes is stuck, since no flow waits that long: stop it and fail. Android only:
  // maestro-runner hasn't hung so far.
  const report = join(results, 'junit.xml')
  const log = join(results, 'maestro.log')
  let isStopped = false
  let stopLater
  let killLater
  const stop = () => {
    if (isStopped) return
    isStopped = true
    flowRun.kill()
    // A Maestro that ignores the request to stop is ended outright.
    killLater = setTimeout(() => flowRun.kill('SIGKILL'), 10_000)
  }
  const reportCheck = setInterval(() => {
    if (platform !== 'android' || isStopped) return
    if (existsSync(log) && Date.now() - statSync(log).mtimeMs > 5 * 60_000) stop()
    if (stopLater == null && existsSync(report)) stopLater = setTimeout(stop, 60_000)
  }, 5_000)
  return new Promise((resolve, reject) => {
    flowRun.on('error', (error) =>
      reject(error.code === 'ENOENT' ? new Error(`${command} isn't installed, or isn't on the PATH (README.md, "What it needs").`) : error)
    )
    flowRun.on('exit', (status) => {
      clearInterval(reportCheck)
      clearTimeout(stopLater)
      clearTimeout(killLater)
      console.log(`\nResults: ${relative(process.cwd(), results)}`)
      if (!isStopped) resolve(status ?? 1)
      else if (existsSync(report)) resolve(isPassingReport(readFileSync(report, 'utf8')) ? 0 : 1)
      else reject(new Error("Maestro's log hasn't changed for 5 minutes, so the run was stopped. See maestro.log."))
    })
  })
}
