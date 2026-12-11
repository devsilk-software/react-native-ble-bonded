package com.margelo.nitro.blebonded.features.background.domain

/**
 * What the notification of Bonded's foreground service says. The app sets it in its manifest, since the service may
 * start before JavaScript runs; without it, the title is the app's name.
 */
data class ServiceNotification(val title: String, val text: String?, val channelName: String) {
  companion object {
    const val TITLE_KEY = "com.devsilk.bonded.notification.title"
    const val TEXT_KEY = "com.devsilk.bonded.notification.text"
    const val ICON_KEY = "com.devsilk.bonded.notification.icon"
    const val CHANNEL_KEY = "com.devsilk.bonded.notification.channel"

    /** `false` switches Bonded's service off, for an app that runs its own. */
    const val SERVICE_KEY = "com.devsilk.bonded.foregroundService"
    const val DEFAULT_CHANNEL_NAME = "Bluetooth connections"

    /** From the `<meta-data>` the app's manifest declares, by name. */
    fun fromManifest(metaData: Map<String, String?>, appName: String) =
      ServiceNotification(
        title = metaData[TITLE_KEY]?.takeIf { it.isNotBlank() } ?: appName,
        text = metaData[TEXT_KEY]?.takeIf { it.isNotBlank() },
        channelName = metaData[CHANNEL_KEY]?.takeIf { it.isNotBlank() } ?: DEFAULT_CHANNEL_NAME,
      )
  }
}
