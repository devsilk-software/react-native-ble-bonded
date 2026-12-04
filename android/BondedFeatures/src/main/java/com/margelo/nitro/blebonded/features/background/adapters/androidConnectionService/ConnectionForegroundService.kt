package com.margelo.nitro.blebonded.features.background.adapters.androidConnectionService

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.margelo.nitro.blebonded.features.background.domain.ServiceNotification

/**
 * Bonded's foreground service of type `connectedDevice`. It holds no Bluetooth code: running is all it does, which
 * keeps the app's process, and with it the connections, alive in the background. Its notification opens the app.
 */
class ConnectionForegroundService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val notification = notification()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
    // A process the system ended has no connections to keep: Bonded restores them when the app starts again.
    return START_NOT_STICKY
  }

  private fun notification(): Notification {
    val application = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
    val metaData = application.metaData
    val content =
      ServiceNotification.fromManifest(
        listOf(ServiceNotification.TITLE_KEY, ServiceNotification.TEXT_KEY, ServiceNotification.CHANNEL_KEY)
          .associateWith { metaData?.get(it)?.toString() },
        appName = packageManager.getApplicationLabel(application).toString(),
      )
    val icon = metaData?.getInt(ServiceNotification.ICON_KEY)?.takeIf { it != 0 } ?: application.icon
    val builder =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(CHANNEL_ID, content.channelName, NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        Notification.Builder(this, CHANNEL_ID)
      } else {
        @Suppress("DEPRECATION")
        Notification.Builder(this)
      }
    val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
      PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    return builder
      .setContentTitle(content.title)
      .apply { content.text?.let { setContentText(it) } }
      .setSmallIcon(icon)
      .setOngoing(true)
      .setContentIntent(open)
      .build()
  }

  private companion object {
    const val NOTIFICATION_ID = 0xB0ED
    const val CHANNEL_ID = "com.devsilk.bonded.connections"
  }
}
