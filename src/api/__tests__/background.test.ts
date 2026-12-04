import type { BackgroundTask } from '../background'

const mockPlatform = { OS: 'android' }
const mockRegisterHeadlessTask = jest.fn()
const mockNative = { setHasBackgroundTask: jest.fn(), isLaunchedInBackground: jest.fn() }
jest.mock('react-native', () => ({ AppRegistry: { registerHeadlessTask: mockRegisterHeadlessTask }, Platform: mockPlatform }))
jest.mock('../../specs/Connection.nitro', () => ({ Connection: mockNative }))

// The module keeps the task and what it registered; each test starts with it fresh, as an app launch does.
async function freshSetBackgroundTask(): Promise<(task: BackgroundTask | null) => void> {
  let setBackgroundTask: (task: BackgroundTask | null) => void = () => {}
  await jest.isolateModulesAsync(async () => {
    setBackgroundTask = (await import('../background')).setBackgroundTask
  })
  return setBackgroundTask
}

const settle = () => new Promise<void>((resolve) => setImmediate(resolve))

beforeEach(() => jest.clearAllMocks())

describe('Background task', () => {
  it('on Android, registers the latest task once for Headless JS and tells Bonded whether there is one', async () => {
    mockPlatform.OS = 'android'
    const setBackgroundTask = await freshSetBackgroundTask()
    const first = jest.fn().mockResolvedValue(undefined)
    const second = jest.fn().mockResolvedValue(undefined)

    setBackgroundTask(first)
    setBackgroundTask(second)
    await mockRegisterHeadlessTask.mock.calls[0][1]()()
    setBackgroundTask(null)

    expect(mockRegisterHeadlessTask).toHaveBeenCalledTimes(1)
    expect(mockRegisterHeadlessTask).toHaveBeenCalledWith('BondedBackgroundTask', expect.any(Function))
    expect(first).not.toHaveBeenCalled()
    expect(second).toHaveBeenCalledTimes(1)
    expect(mockNative.setHasBackgroundTask.mock.calls).toEqual([[true], [true], [false]])
  })

  it('on iOS, runs the task once when iOS launched the app in the background', async () => {
    mockPlatform.OS = 'ios'
    mockNative.isLaunchedInBackground.mockResolvedValue(true)
    const setBackgroundTask = await freshSetBackgroundTask()
    const task = jest.fn().mockResolvedValue(undefined)

    setBackgroundTask(task)
    setBackgroundTask(task)
    await settle()

    expect(task).toHaveBeenCalledTimes(1)
    expect(mockRegisterHeadlessTask).not.toHaveBeenCalled()
  })

  it("on iOS, doesn't run the task when the user opened the app", async () => {
    mockPlatform.OS = 'ios'
    mockNative.isLaunchedInBackground.mockResolvedValue(false)
    const setBackgroundTask = await freshSetBackgroundTask()
    const task = jest.fn().mockResolvedValue(undefined)

    setBackgroundTask(task)
    await settle()

    expect(task).not.toHaveBeenCalled()
  })
})
