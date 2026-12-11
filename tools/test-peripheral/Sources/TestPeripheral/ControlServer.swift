import Foundation
import Network

/// The peripheral over HTTP, for tests that run on this Mac: they reset it, read what phones sent and change how it
/// behaves. It listens on 127.0.0.1 only, and only when the tool is started with --control-port.
///
///     GET  /state                   what the peripheral holds, as JSON
///     POST /reset                   forget what phones sent, advertise, answer reads and writes at once
///     POST /advertising?on=false    stop or start advertising
///     POST /write-delay?ms=300      answer each write with response after this long
///     POST /read-delay?ms=2000      answer each read after this long
///     POST /bluetooth?on=false      turn the Mac's Bluetooth off or on (needs --allow-bluetooth-power)
///     POST /wait?ms=2000            answer after this long (at most 30 s): a pause for a test without one
@MainActor
final class ControlServer {
  private let peripheral: Peripheral
  private var listener: NWListener?

  init(port: UInt16, peripheral: Peripheral) {
    self.peripheral = peripheral
    let parameters = NWParameters.tcp
    parameters.requiredLocalEndpoint = .hostPort(host: .ipv4(.loopback), port: NWEndpoint.Port(rawValue: port) ?? .any)
    parameters.allowLocalEndpointReuse = true
    do {
      let listener = try NWListener(using: parameters)
      listener.newConnectionHandler = { connection in
        MainActor.assumeIsolated { self.accept(connection) }
      }
      listener.stateUpdateHandler = { state in
        // Without the server a test would talk to whatever else answers on the port, so the tool stops instead.
        if case let .failed(error) = state {
          log("The control server stopped: \(error.localizedDescription)")
          exit(1)
        }
      }
      listener.start(queue: .main)
      self.listener = listener
      log("Tests control this peripheral at http://127.0.0.1:\(port)")
    } catch {
      log("Couldn't start the control server on port \(port): \(error.localizedDescription)")
      exit(1)
    }
  }

  private func accept(_ connection: NWConnection) {
    connection.start(queue: .main)
    receive(on: connection, received: Data())
  }

  /// Reads until the request's headers end; parameters are in the query, so a body is never needed.
  private func receive(on connection: NWConnection, received: Data) {
    connection.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { data, _, isComplete, error in
      MainActor.assumeIsolated {
        let received = received + (data ?? Data())
        if received.range(of: Data("\r\n\r\n".utf8)) != nil {
          self.answer(String(decoding: received, as: UTF8.self), on: connection)
        } else if isComplete || error != nil || received.count > 65_536 {
          connection.cancel()
        } else {
          self.receive(on: connection, received: received)
        }
      }
    }
  }

  private func answer(_ request: String, on connection: NWConnection) {
    let parts = request.prefix { !$0.isNewline }.split(separator: " ")
    guard parts.count >= 2, let url = URLComponents(string: String(parts[1])) else {
      return send(400, ["error": "not an HTTP request"], on: connection)
    }
    let query = Dictionary((url.queryItems ?? []).map { ($0.name, $0.value ?? "") }) { $1 }
    switch (String(parts[0]), url.path) {
    case ("GET", "/state"):
      send(200, peripheral.state, on: connection)
    case ("POST", "/reset"):
      peripheral.reset()
      send(200, peripheral.state, on: connection)
    case ("POST", "/advertising"):
      guard let isOn = query["on"].flatMap(Bool.init) else { return send(400, ["error": "on must be true or false"], on: connection) }
      peripheral.setAdvertising(isOn)
      send(200, peripheral.state, on: connection)
    case ("POST", "/bluetooth"):
      guard let isOn = query["on"].flatMap(Bool.init) else { return send(400, ["error": "on must be true or false"], on: connection) }
      guard peripheral.setBluetooth(isOn) else {
        return send(403, ["error": "start the tool with --allow-bluetooth-power to let tests switch the Mac's Bluetooth"], on: connection)
      }
      send(200, peripheral.state, on: connection)
    case ("POST", "/write-delay"):
      guard let ms = query["ms"].flatMap(Int.init), (0...10_000).contains(ms) else {
        return send(400, ["error": "ms must be 0 to 10000"], on: connection)
      }
      peripheral.setWriteDelay(.milliseconds(ms))
      send(200, peripheral.state, on: connection)
    case ("POST", "/read-delay"):
      guard let ms = query["ms"].flatMap(Int.init), (0...10_000).contains(ms) else {
        return send(400, ["error": "ms must be 0 to 10000"], on: connection)
      }
      peripheral.setReadDelay(.milliseconds(ms))
      send(200, peripheral.state, on: connection)
    case ("POST", "/wait"):
      guard let ms = query["ms"].flatMap(Int.init), (0...30_000).contains(ms) else {
        return send(400, ["error": "ms must be 0 to 30000"], on: connection)
      }
      Task {
        try? await Task.sleep(for: .milliseconds(ms))
        send(200, peripheral.state, on: connection)
      }
    default:
      send(404, ["error": "unknown: \(parts[0]) \(url.path)"], on: connection)
    }
  }

  private func send(_ status: Int, _ body: [String: Any], on connection: NWConnection) {
    let json = (try? JSONSerialization.data(withJSONObject: body, options: [.sortedKeys])) ?? Data("{}".utf8)
    let reason = status == 200 ? "OK" : "Error"
    let head = "HTTP/1.1 \(status) \(reason)\r\nContent-Type: application/json\r\nContent-Length: \(json.count)\r\nConnection: close\r\n\r\n"
    connection.send(content: Data(head.utf8) + json, completion: .contentProcessed { _ in connection.cancel() })
  }
}
