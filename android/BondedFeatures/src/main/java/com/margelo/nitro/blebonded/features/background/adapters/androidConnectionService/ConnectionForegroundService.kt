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
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.margelo.nitro.blebonded.features.background.domain.ServiceNotification

/**
 * Bonded's foreground service of type `connectedDevice`. It holds no Bluetooth code: running is all it does, which
 * keeps the app's process, and with it the connections, alive in the background. Its notification opens the app.
 */
class ConnectionForegroundService : Service() {
  private var lastStartId = 0

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    lastStartId = startId
    try {
      val notification = notification()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }
    } catch (refused: RuntimeException) {
      // Android 14 checks the service type's conditions here, after the app could check them itself.
      Log.w("Bonded", "Android didn't let Bonded keep the app running in the background: ${refused.message}")
      stopSelf(startId)
      return START_NOT_STICKY
    }
    running = this
    // Stopping was asked for while the service was starting.
    if (!isWanted) finish()
    // A process the system ended has no connections to keep: Bonded restores them when the app starts again.
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    if (running === this) running = null
    super.onDestroy()
  }

  /** Leaves the foreground and stops, unless a newer start is on its way. */
  private fun finish() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
    stopSelf(lastStartId)
  }

  private fun notification(): Notification {
    val application = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
    val metaData = application.metaData
    val content =
      ServiceNotification.fromManifest(
        listOf(ServiceNotification.TITLE_KEY, ServiceNotification.TEXT_KEY, ServiceNotification.CHANNEL_KEY)
          .associateWith { metaData?.text(it) },
        appName = packageManager.getApplicationLabel(application).toString(),
      )
    val icon =
      metaData?.getInt(ServiceNotification.ICON_KEY)?.takeIf { it != 0 }
        ?: resources.getIdentifier("bonded_notification_icon", "drawable", packageName).takeIf { it != 0 }
        ?: application.icon
    val builder =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(CHANNEL_ID, content.channelName, NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        Notification.Builder(this, CHANNEL_ID)
      } else {
        @Suppress("DEPRECATION")
        Notification.Builder(this)
      }
    // A request code of Bonded's own, so the app's PendingIntents for its launcher activity stay as they are.
    val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
      PendingIntent.getActivity(this, NOTIFICATION_ID, it, PendingIntent.FLAG_IMMUTABLE)
    }
    return builder
      .setContentTitle(content.title)
      .apply { content.text?.let { setContentText(it) } }
      .setSmallIcon(icon)
      .setOngoing(true)
      .setContentIntent(open)
      .build()
  }

  /** A `<meta-data>` text, given as `android:value` or as a string resource with `android:resource`. */
  private fun Bundle.text(key: String): String? =
    when (val value = get(key)) {
      null -> null
      is Int -> runCatching { getString(value) }.getOrNull()
      else -> value.toString()
    }

  companion object {
    private const val NOTIFICATION_ID = 0xB0ED
    private const val CHANNEL_ID = "com.devsilk.bonded.connections"

    /** Whether Bonded still wants the service; a start that arrives after a stop was asked for ends at once. */
    @Volatile internal var isWanted = false

    @Volatile private var running: ConnectionForegroundService? = null

    internal val isInForeground: Boolean get() = running != null

    /** Stops the service once it's in the foreground; if it's still starting, it stops itself when it gets there. */
    internal fun stopWhenStarted() {
      isWanted = false
      Handler(Looper.getMainLooper()).post {
        if (!isWanted) running?.finish()
      }
    }
  }
}
