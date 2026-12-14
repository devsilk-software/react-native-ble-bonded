package com.margelo.nitro.blebonded.features.companion.adapters.androidCompanionSource

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanFilter
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.infrastructure.companion.CompanionPrompt
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Answers [CompanionSource] with Android's [CompanionDeviceManager] and the dialog the Nitro module shows. */
class AndroidCompanionSource(context: Context, private val prompt: CompanionPrompt) : CompanionSource {
  private val context = context.applicationContext

  private val manager: CompanionDeviceManager?
    get() =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
        context.getSystemService(CompanionDeviceManager::class.java)
      } else {
        null
      }

  override fun isAssociated(id: DeviceId): Boolean {
    val manager = manager ?: return false
    return associatedAddresses(manager).any { it.equals(id.rawValue, ignoreCase = true) }
  }

  override suspend fun associate(id: DeviceId) {
    val manager = manager ?: throw unsupported(id)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) throw unsupported(id)
    if (!BluetoothAdapter.checkBluetoothAddress(id.address)) {
      throw BleError(BleError.Code.DEVICE_NOT_FOUND, "\"${id.rawValue}\" isn't a Bluetooth address.", deviceId = id, operation = "associate")
    }
    val filter = BluetoothLeDeviceFilter.Builder().setScanFilter(ScanFilter.Builder().setDeviceAddress(id.address).build()).build()
    val request = AssociationRequest.Builder().addDeviceFilter(filter).setSingleDevice(true).build()
    val dialog = CompletableDeferred<IntentSender>()
    val callback =
      object : CompanionDeviceManager.Callback() {
        @Deprecated("Android 13 calls onAssociationPending instead")
        override fun onDeviceFound(intentSender: IntentSender) {
          dialog.complete(intentSender)
        }

        override fun onAssociationPending(intentSender: IntentSender) {
          dialog.complete(intentSender)
        }

        override fun onFailure(error: CharSequence?) {
          val failure = BleError(BleError.Code.DEVICE_NOT_FOUND, "Android couldn't find the device to associate: $error", deviceId = id, operation = "associate")
          dialog.completeExceptionally(failure)
        }
      }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      manager.associate(request, context.mainExecutor, callback)
    } else {
      @Suppress("DEPRECATION")
      manager.associate(request, callback, Handler(Looper.getMainLooper()))
    }
    val sender =
      try {
        withTimeout(FIND_TIMEOUT_MS) { dialog.await() }
      } catch (expired: TimeoutCancellationException) {
        throw BleError(BleError.Code.TIMEOUT, "Android didn't find the device within ${FIND_TIMEOUT_MS / 1000} seconds; it must be nearby and advertising.", deviceId = id, operation = "associate")
      }
    when (prompt.show(sender)) {
      CompanionPrompt.Answer.ALLOWED -> Unit
      CompanionPrompt.Answer.DECLINED -> throw BleError(BleError.Code.CANCELLED, "The user didn't allow the app to manage the device.", deviceId = id, operation = "associate")
      CompanionPrompt.Answer.NO_ACTIVITY -> throw BleError(BleError.Code.UNKNOWN, "There's no activity to show Android's dialog in; call associate() while the app is on screen.", deviceId = id, operation = "associate")
      CompanionPrompt.Answer.NO_ANSWER -> throw BleError(BleError.Code.TIMEOUT, "Android's dialog didn't answer.", deviceId = id, operation = "associate")
    }
    // Android may record the association a moment after the dialog closes.
    withTimeoutOrNull(CREATE_TIMEOUT_MS) {
      while (!isAssociated(id)) delay(100)
    }
    if (!isAssociated(id)) throw BleError(BleError.Code.UNKNOWN, "Android didn't record the association.", deviceId = id, operation = "associate")
    observePresence(id)
  }

  override suspend fun disassociate(id: DeviceId) {
    val manager = manager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // Throws the checked DeviceNotAssociatedException too, when the user already removed the association.
      try {
        @Suppress("DEPRECATION")
        manager.stopObservingDevicePresence(id.address)
      } catch (failure: Exception) {
        Log.w(TAG, "Couldn't stop watching for ${id.rawValue}: ${failure.message}")
      }
    }
    try {
      removeAssociation(manager, id)
    } catch (failure: Exception) {
      throw BleError(BleError.Code.UNKNOWN, "Android couldn't end the association: ${failure.message}", deviceId = id, operation = "disassociate")
    }
  }

  private fun removeAssociation(manager: CompanionDeviceManager, id: DeviceId) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      manager.myAssociations.filter { it.deviceMacAddress?.toString().equals(id.rawValue, ignoreCase = true) }.forEach { manager.disassociate(it.id) }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      @Suppress("DEPRECATION")
      manager.disassociate(id.address)
    }
  }

  /** Android then starts the app when the device comes near, if it isn't running. */
  override fun observePresence(id: DeviceId) {
    val manager = manager ?: return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    // Throws the checked DeviceNotAssociatedException too, when the user removed the association meanwhile.
    try {
      @Suppress("DEPRECATION")
      manager.startObservingDevicePresence(id.address)
    } catch (failure: Exception) {
      Log.w(TAG, "Not watching for ${id.rawValue} to come near: ${failure.message}")
    }
  }

  private fun associatedAddresses(manager: CompanionDeviceManager): List<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      manager.myAssociations.mapNotNull { it.deviceMacAddress?.toString() }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      @Suppress("DEPRECATION")
      manager.associations
    } else {
      emptyList()
    }

  // Android takes addresses in upper case only.
  private val DeviceId.address get() = rawValue.uppercase(Locale.ROOT)

  private fun unsupported(id: DeviceId) =
    BleError(BleError.Code.UNSUPPORTED, "This phone has no Companion Device Manager (Android 8 and later, where the maker includes it).", deviceId = id, operation = "associate")

  private companion object {
    const val TAG = "Bonded"
    const val FIND_TIMEOUT_MS = 60_000L
    const val CREATE_TIMEOUT_MS = 5_000L
  }
}
