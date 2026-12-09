// Sends one request to the Mac test peripheral's control server and keeps its state in output.peripheral.
// REQUEST is "GET /state", "POST /reset", "POST /advertising?on=false", …  (tools/test-peripheral/README.md)
var parts = REQUEST.split(' ')
var url = PERIPHERAL + parts[1]
var response = parts[0] === 'GET' ? http.get(url) : http.post(url, { body: '' })
if (response.status !== 200) {
  throw new Error('The test peripheral answered ' + response.status + ' to ' + REQUEST + ': ' + response.body)
}
output.peripheral = JSON.parse(response.body)
