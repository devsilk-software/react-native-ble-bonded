package com.margelo.nitro.blebonded

import android.annotation.TargetApi
import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.os.Build
import com.margelo.nitro.blebonded.compositionRoot.CompositionRoot

/**
 * Android binds this when an associated device comes near, starting the app's process if it wasn't running, even
 * after the user swiped the app away. Starting Bonded is all it does: Bonded then continues the connections the app
 * didn't end (decision R4), and the reconnection already waiting for the device connects it.
 */
@TargetApi(Build.VERSION_CODES.S)
class BondedCompanionService : CompanionDeviceService() {
  // Being bound is the signal: Android 16 reports presence through onDevicePresenceEvent instead of the calls below.
  override fun onCreate() {
    super.onCreate()
    startBonded()
  }

  @Deprecated("Android 13 calls the AssociationInfo version instead")
  override fun onDeviceAppeared(address: String) = startBonded()

  override fun onDeviceAppeared(associationInfo: AssociationInfo) = startBonded()

  // Abstract on Android 12; the reconnection notices the device leaving by itself.
  @Deprecated("Android 13 calls the AssociationInfo version instead")
  override fun onDeviceDisappeared(address: String) = Unit

  private fun startBonded() {
    CompositionRoot.get(applicationContext, ReactPermissionPrompt, ReactBluetoothEnablePrompt, ReactCompanionPrompt)
  }
}
