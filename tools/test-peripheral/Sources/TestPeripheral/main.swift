import Foundation

func log(_ message: String) {
  let time = Date().formatted(date: .omitted, time: .standard)
  print("[\(time)] \(message)")
  fflush(stdout)
}

let arguments = CommandLine.arguments
let name = arguments.firstIndex(of: "--name").flatMap { arguments.indices.contains($0 + 1) ? arguments[$0 + 1] : nil } ?? "Bonded Test"
let peripheral = Peripheral(name: name, canSwitchBluetooth: arguments.contains("--allow-bluetooth-power"))
let controlPort = arguments.firstIndex(of: "--control-port").flatMap { arguments.indices.contains($0 + 1) ? UInt16(arguments[$0 + 1]) : nil }
let control = controlPort.map { ControlServer(port: $0, peripheral: peripheral) }

// Commands arrive on standard input; Core Bluetooth runs on the main run loop.
Thread.detachNewThread {
  while let line = readLine() {
    if line.trimmingCharacters(in: .whitespaces) == "quit" {
      log("Quitting")
      exit(0)
    }
  }
}
RunLoop.main.run()
