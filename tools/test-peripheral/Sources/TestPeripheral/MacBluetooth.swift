import IOBluetooth

// macOS has no public call to switch Bluetooth off and on; System Settings uses this one from IOBluetooth.
@_silgen_name("IOBluetoothPreferenceSetControllerPowerState")
private func IOBluetoothPreferenceSetControllerPowerState(_ state: Int32)

func setMacBluetooth(_ isOn: Bool) {
  IOBluetoothPreferenceSetControllerPowerState(isOn ? 1 : 0)
}
