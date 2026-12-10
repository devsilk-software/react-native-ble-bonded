package com.margelo.nitro.blebonded.features.background

import com.margelo.nitro.blebonded.features.background.domain.ServiceNotification
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class ServiceNotificationTest : BehaviorSpec({
  given("the foreground service's notification") {
    then("names the notification from the app's manifest, or after the app") {
      ServiceNotification.fromManifest(emptyMap(), appName = "Pulse") shouldBe
        ServiceNotification(title = "Pulse", text = null, channelName = "Bluetooth connections")
      ServiceNotification.fromManifest(
        mapOf(
          ServiceNotification.TITLE_KEY to "Pulse is connected",
          ServiceNotification.TEXT_KEY to "Recording your heart rate",
          ServiceNotification.CHANNEL_KEY to "Heart rate strap",
        ),
        appName = "Pulse",
      ) shouldBe ServiceNotification(title = "Pulse is connected", text = "Recording your heart rate", channelName = "Heart rate strap")
    }
  }
})
