import Foundation
import Testing
@testable import BondedFeatures

/// One at a time: the notification reaches every `AppLifecycle` in the process.
@Suite("App lifecycle", .serialized)
struct AppLifecycleTests {
  @Test("counts an app launched in the background as in the background")
  func countsAnAppLaunchedInTheBackgroundAsInTheBackground() async {
    let lifecycle = AppLifecycle()

    await lifecycle.start(isInBackground: true)

    #expect(await lifecycle.isInBackground())
  }

  @Test("keeps what the system said last when the state at launch arrives late")
  func keepsWhatTheSystemSaidLastWhenTheStateAtLaunchArrivesLate() async {
    let lifecycle = AppLifecycle()
    _ = await lifecycle.isInBackground()
    NotificationCenter.default.post(name: Notification.Name("UIApplicationDidEnterBackgroundNotification"), object: nil)
    await eventually { await lifecycle.isInBackground() }

    await lifecycle.start(isInBackground: false)

    #expect(await lifecycle.isInBackground())
  }
}
