package com.margelo.nitro.blebonded.features.background.adapters.androidConnectionService

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.margelo.nitro.blebonded.features.background.application.interfaces.ConnectionService
import com.margelo.nitro.blebonded.features.background.domain.ServiceNotification

/** Answers [ConnectionService] with [ConnectionForegroundService], declared in Bonded's manifest. */
class AndroidConnectionService(context: Context) : ConnectionService {
  private val context = context.applicationContext

  override fun isDeclared(): Boolean {
    val requested = requestedPermissions()
    val isSwitchedOff =
      runCatching {
        context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
          ?.getBoolean(ServiceNotification.SERVICE_KEY, true) == false
      }.getOrDefault(false)
    return CONNECTED_DEVICE_PERMISSION in requested && FOREGROUND_SERVICE_PERMISSION in requested && !isSwitchedOff
  }

  override fun start(): Boolean {
    // Android stops an app whose foreground service can't call startForeground, so the service starts only when it can.
    if (!hasBluetoothPermission()) {
      Log.w(TAG, "Not keeping the app running in the background: Bluetooth permission isn't granted")
      return false
    }
    ConnectionForegroundService.isWanted = true
    val intent = Intent(context, ConnectionForegroundService::class.java)
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
      true
    } catch (refused: IllegalStateException) {
      // ForegroundServiceStartNotAllowedException: the app is in the background. It's tried again when it returns.
      Log.w(TAG, "Android didn't let Bonded start its foreground service: ${refused.message}")
      ConnectionForegroundService.isWanted = false
      false
    } catch (refused: SecurityException) {
      Log.w(TAG, "Android didn't let Bonded start its foreground service: ${refused.message}")
      ConnectionForegroundService.isWanted = false
      false
    }
  }

  // Never stopService: a service stopped before it called startForeground crashes the app.
  override fun stop() = ConnectionForegroundService.stopWhenStarted()

  override fun isRunning() = ConnectionForegroundService.isInForeground

  private fun requestedPermissions(): Set<String> =
    runCatching {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet()
    }.getOrNull() ?: emptySet()

  private fun hasBluetoothPermission() =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
      context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

  private companion object {
    const val TAG = "Bonded"
    const val CONNECTED_DEVICE_PERMISSION = "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE"
    const val FOREGROUND_SERVICE_PERMISSION = "android.permission.FOREGROUND_SERVICE"
  }
}
