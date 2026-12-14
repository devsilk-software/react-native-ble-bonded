// A pause of MS milliseconds, for the few steps where nothing on screen says the wait is over. The test peripheral
// does the waiting, in pieces short enough for any HTTP timeout.
var left = parseInt(MS, 10)
while (left > 0) {
  http.post(PERIPHERAL + '/wait?ms=' + Math.min(left, 5000), { body: '' })
  left -= 5000
}
