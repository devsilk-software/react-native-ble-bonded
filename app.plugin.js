const { createRunOncePlugin } = require('expo/config-plugins')
const { withBonded } = require('./lib/plugin')
const { name, version } = require('./package.json')

module.exports = createRunOncePlugin(withBonded, name, version)
