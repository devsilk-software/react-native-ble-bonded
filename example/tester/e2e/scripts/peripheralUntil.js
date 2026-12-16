// Waits until the test peripheral's state has every field in EXPECT, for example '{"subscribers":0}', and fails
// after ten seconds. What a phone sends without waiting for an answer reaches the Mac a moment later. SUBSCRIBERS
// adds a subscriber count taken from an earlier step, which Maestro can't put inside EXPECT's braces.
var expected = JSON.parse(typeof EXPECT === 'undefined' ? '{}' : EXPECT)
if (typeof SUBSCRIBERS !== 'undefined') expected.subscribers = Number(SUBSCRIBERS)
var state = {}
var isMet = false
for (var attempt = 0; attempt < 20 && !isMet; attempt++) {
  if (attempt > 0) http.post(PERIPHERAL + '/wait?ms=500', { body: '' })
  state = JSON.parse(http.get(PERIPHERAL + '/state').body)
  isMet = Object.keys(expected).every(function (field) {
    return state[field] === expected[field]
  })
}
if (!isMet) {
  throw new Error('The test peripheral never had ' + EXPECT + '; it has ' + JSON.stringify(state))
}
output.peripheral = state
