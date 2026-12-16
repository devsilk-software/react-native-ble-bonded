// Ends the app as the system does to free memory, through the script that runs the flows (run.mjs).
var response = http.post(PHONE + '/app/end', { body: '' })
if (response.status !== 200) {
  throw new Error("Couldn't end the app: " + response.status)
}
