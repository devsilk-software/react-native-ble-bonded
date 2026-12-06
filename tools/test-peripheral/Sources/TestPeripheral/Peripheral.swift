import CoreBluetooth
import Foundation

// A test peripheral for Bonded's example app (README.md). Run with `swift run` from tools/test-peripheral.
//
// It advertises the name "Bonded Test" (or --name) and one service with four characteristics:
// - read:   a counter that grows on every read, as text
// - write:  accepts writes with and without response and prints them; checks that the counting pattern the example
//           app's chunked write sends (0, 1, 2, …) arrives in order
// - secure: needs an encrypted connection; reads "bonded" once paired. It shows Bonded's pairing error, not pairing:
//           this tool can't test bonding (README.md, "Not for bonding")
// - notify: sends a counter every second while a phone is subscribed; its user description (2901) reads "Counter"
//
// Type `quit` and Enter to stop. macOS may keep the radio link up after quitting, so the phone doesn't always see
// a disconnection (README.md). With --control-port, tests drive it over HTTP (ControlServer.swift).

@MainActor
enum TestService {
  static let service = CBUUID(string: "B0ED0001-0000-4000-8000-00000000B0ED")
  static let read = CBUUID(string: "B0ED0002-0000-4000-8000-00000000B0ED")
  static let write = CBUUID(string: "B0ED0003-0000-4000-8000-00000000B0ED")
  static let notify = CBUUID(string: "B0ED0004-0000-4000-8000-00000000B0ED")
  static let secure = CBUUID(string: "B0ED0006-0000-4000-8000-00000000B0ED")
}

/// Core Bluetooth calls the delegate on the main queue, so the conformance and all state are on the main actor.
@MainActor
final class Peripheral: NSObject, @MainActor CBPeripheralManagerDelegate {
  private let name: String
  private let canSwitchBluetooth: Bool
  private var manager: CBPeripheralManager?
  private var readCount = 0
  // Seconds since the tool started: one counter that never resets, so a resumed subscription jumps ahead.
  private let started = Date()
  private var notifyCount: Int { Int(Date().timeIntervalSince(started)) }
  private var subscribers: [CBCentral] = []
  private var ticker: Timer?
  private var writes: [[UInt8]] = []
  private var isPatternInOrder = true
  private var writeDelay: Duration = .zero
  private var readDelay: Duration = .zero
  private let notifyCharacteristic = CBMutableCharacteristic(
    type: TestService.notify, properties: [.notify, .read], value: nil, permissions: [.readable]
  )

  init(name: String, canSwitchBluetooth: Bool) {
    self.name = name
    self.canSwitchBluetooth = canSwitchBluetooth
    super.init()
    manager = CBPeripheralManager(delegate: self, queue: nil)
  }

  func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
    stateChanged(peripheral.state)
  }

  func peripheralManager(_ peripheral: CBPeripheralManager, didAdd service: CBService, error: (any Error)?) {
    serviceAdded(failure: error.map { "Couldn't add the service: \($0.localizedDescription)" })
  }

  func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: (any Error)?) {
    log(error.map { "Couldn't advertise: \($0.localizedDescription)" } ?? "Advertising as \"\(name)\". Type quit and Enter to stop.")
  }

  func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveRead request: CBATTRequest) {
    answerRead(request)
  }

  func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
    answerWrites(requests)
  }

  func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral, didSubscribeTo characteristic: CBCharacteristic) {
    subscribed(central)
  }

  func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral, didUnsubscribeFrom characteristic: CBCharacteristic) {
    unsubscribed(central)
  }

  private func stateChanged(_ state: CBManagerState) {
    guard state == .poweredOn else {
      log("Bluetooth isn't ready (state \(state.rawValue)); check that it's on and that this terminal may use it.")
      // Turning Bluetooth off ends every link, and with it every subscription.
      subscribers = []
      ticker?.invalidate()
      ticker = nil
      return
    }
    // macOS keeps the services while Bluetooth is only off, so adding them again would list the service twice.
    manager?.removeAllServices()
    let service = CBMutableService(type: TestService.service, primary: true)
    // Its user description, for reading a descriptor. macOS keeps it read-only, so writing it shows the device's refusal.
    notifyCharacteristic.descriptors = [CBMutableDescriptor(type: CBUUID(string: CBUUIDCharacteristicUserDescriptionString), value: "Counter")]
    service.characteristics = [
      CBMutableCharacteristic(type: TestService.read, properties: [.read], value: nil, permissions: [.readable]),
      CBMutableCharacteristic(type: TestService.write, properties: [.write, .writeWithoutResponse], value: nil, permissions: [.writeable]),
      notifyCharacteristic,
      // Needs an encrypted connection, so reading it starts pairing: the trigger for device.createBond().
      CBMutableCharacteristic(type: TestService.secure, properties: [.read], value: Data("bonded".utf8), permissions: [.readEncryptionRequired]),
    ]
    manager?.add(service)
  }

  private func serviceAdded(failure: String?) {
    if let failure { return log(failure) }
    manager?.startAdvertising([
      CBAdvertisementDataLocalNameKey: name,
      CBAdvertisementDataServiceUUIDsKey: [TestService.service],
    ])
  }

  private func answerRead(_ request: CBATTRequest) {
    let value: Data
    switch request.characteristic.uuid {
    case TestService.read:
      readCount += 1
      value = Data("read \(readCount)".utf8)
    case TestService.notify:
      value = Data("tick \(notifyCount)".utf8)
    default:
      manager?.respond(to: request, withResult: .attributeNotFound)
      return
    }
    guard request.offset <= value.count else {
      manager?.respond(to: request, withResult: .invalidOffset)
      return
    }
    request.value = value.subdata(in: request.offset..<value.count)
    log("Read \(request.characteristic.uuid): \(String(decoding: value, as: UTF8.self))")
    guard readDelay > .zero else {
      manager?.respond(to: request, withResult: .success)
      return
    }
    let delay = readDelay
    Task {
      try? await Task.sleep(for: delay)
      manager?.respond(to: request, withResult: .success)
    }
  }

  private func answerWrites(_ requests: [CBATTRequest]) {
    for request in requests {
      let value = [UInt8](request.value ?? Data())
      let shown = value.count <= 32 ? value.map { String(format: "%02x", $0) }.joined(separator: " ") : "\(value.count) bytes"
      let pattern = countPattern(value).map { "; \($0)" } ?? ""
      log("Write \(request.characteristic.uuid): \(shown)\(pattern)")
    }
    writes.append(contentsOf: requests.map { [UInt8]($0.value ?? Data()) })
    guard let first = requests.first else { return }
    guard writeDelay > .zero else {
      manager?.respond(to: first, withResult: .success)
      return
    }
    let delay = writeDelay
    Task {
      try? await Task.sleep(for: delay)
      manager?.respond(to: first, withResult: .success)
    }
  }

  /// Bytes of the counting pattern (0, 1, 2, … 255, 0, …) taken in order so far.
  private var patternBytes = 0

  /// Follows the counting pattern across writes: a write that counts on from the last one adds to it, one that starts
  /// at 0 starts again. Returns what to print, or `nil` for a write that isn't part of the pattern.
  private func countPattern(_ value: [UInt8]) -> String? {
    guard value.count >= 2, zip(value, value.dropFirst()).allSatisfy({ $1 == $0 &+ 1 }) else { return nil }
    let expected = UInt8(truncatingIfNeeded: patternBytes)
    if value[0] != expected {
      guard value[0] == 0 else {
        isPatternInOrder = false
        defer { patternBytes = 0 }
        return "OUT OF ORDER: expected \(expected) after \(patternBytes) bytes, got \(value[0])"
      }
      patternBytes = 0
    }
    patternBytes += value.count
    return "\(patternBytes) bytes of the counting pattern in order"
  }

  private func subscribed(_ central: CBCentral) {
    if !subscribers.contains(where: { $0.identifier == central.identifier }) { subscribers.append(central) }
    log("Phone subscribed to notifications (\(subscribers.count) subscribed)")
    guard ticker == nil else { return }
    ticker = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in
      MainActor.assumeIsolated { self.tick() }
    }
  }

  private func unsubscribed(_ central: CBCentral) {
    subscribers.removeAll { $0.identifier == central.identifier }
    log("Phone unsubscribed (\(subscribers.count) subscribed)")
    if subscribers.isEmpty {
      ticker?.invalidate()
      ticker = nil
    }
  }

  private func tick() {
    _ = manager?.updateValue(Data("tick \(notifyCount)".utf8), for: notifyCharacteristic, onSubscribedCentrals: nil)
  }

  // What tests read and change over HTTP (ControlServer.swift).

  var state: [String: Any] {
    [
      "name": name,
      "isBluetoothOn": manager?.state == .poweredOn,
      "isAdvertising": manager?.isAdvertising ?? false,
      "subscribers": subscribers.count,
      "counter": notifyCount,
      "reads": readCount,
      "writes": writes.map { ["bytes": $0.count, "text": String(bytes: $0, encoding: .utf8) ?? ""] },
      "lastWrite": writes.last.flatMap { String(bytes: $0, encoding: .utf8) } ?? "",
      "patternBytes": patternBytes,
      "isPatternInOrder": isPatternInOrder,
      "writeDelayMs": Int(writeDelay / .milliseconds(1)),
      "readDelayMs": Int(readDelay / .milliseconds(1)),
      "canSwitchBluetooth": canSwitchBluetooth,
    ]
  }

  /// Forgets what phones sent and advertises again, so each test starts from the same peripheral, also after a test
  /// that failed with Bluetooth off. The notify counter keeps going: a subscription that outlives the test must still
  /// never see it go back.
  func reset() {
    readCount = 0
    writes = []
    patternBytes = 0
    isPatternInOrder = true
    writeDelay = .zero
    readDelay = .zero
    if canSwitchBluetooth, manager?.state == .poweredOff { setMacBluetooth(true) }
    setAdvertising(true)
  }

  /// Not advertising, a phone that isn't connected can't find the peripheral: a device that's off or out of range.
  func setAdvertising(_ isOn: Bool) {
    guard let manager, manager.state == .poweredOn, manager.isAdvertising != isOn else { return }
    if isOn {
      serviceAdded(failure: nil)
    } else {
      manager.stopAdvertising()
      log("Stopped advertising")
    }
  }

  /// Turns the Mac's Bluetooth off or on: the one way this tool can end a link, as a device going out of range does.
  /// It ends every Bluetooth connection the Mac has, keyboards and headphones included, so it works only when the
  /// tool was started with --allow-bluetooth-power. Returns whether it did.
  func setBluetooth(_ isOn: Bool) -> Bool {
    guard canSwitchBluetooth else { return false }
    setMacBluetooth(isOn)
    log("Turned the Mac's Bluetooth \(isOn ? "on" : "off")")
    return true
  }

  /// How long a write with response waits for its answer, so a test can act while a long write is under way.
  func setWriteDelay(_ delay: Duration) {
    writeDelay = delay
    log("Writes are answered after \(delay)")
  }

  /// How long a read waits for its answer, so a test can queue operations behind one that's under way.
  func setReadDelay(_ delay: Duration) {
    readDelay = delay
    log("Reads are answered after \(delay)")
  }
}
