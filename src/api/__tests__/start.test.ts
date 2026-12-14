const mockSteps: string[] = []
jest.mock('react-native-nitro-modules', () => {
  mockSteps.push('install Nitro')
  return {}
})
jest.mock('../../specs/Connection.nitro', () => ({
  Connection: {
    setHasBackgroundTask: (hasTask: boolean) => mockSteps.push(`background task ${hasTask}`),
    start: () => mockSteps.push('restore connections'),
  },
}))
jest.mock('../ble', () => {
  mockSteps.push('load the API')
  return {}
})
jest.mock('../connections', () => ({}))
jest.mock('../diagnostics', () => ({}))

beforeEach(() => {
  mockSteps.length = 0
})

async function load(path: string): Promise<void> {
  await jest.isolateModulesAsync(async () => {
    await import(path)
  })
}

const starting = ['install Nitro', 'background task false', 'restore connections']

describe('Starting Bonded', () => {
  it('installs Nitro, clears the background task and restores connections, in that order', async () => {
    await load('../start')
    expect(mockSteps).toEqual(starting)
  })

  it('happens before anything else when the app imports the main entry point', async () => {
    await load('../../index')
    expect(mockSteps.slice(0, 3)).toEqual(starting)
  })

  it('happens before anything else when the app imports only the hooks', async () => {
    await load('../../hooks/index')
    expect(mockSteps.slice(0, 3)).toEqual(starting)
  })
})
