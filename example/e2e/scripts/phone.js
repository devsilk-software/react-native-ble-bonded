// Switches the Android phone's Bluetooth through the script that runs the flows (run.mjs): ON is "true" or "false".
var response = http.post(PHONE + '/bluetooth?on=' + ON, { body: '' })
if (response.status !== 200) {
  throw new Error("Couldn't switch the phone's Bluetooth: " + response.status)
}
