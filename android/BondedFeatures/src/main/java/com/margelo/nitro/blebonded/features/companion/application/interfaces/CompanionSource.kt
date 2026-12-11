package com.margelo.nitro.blebonded.features.companion.application.interfaces

import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** Android's Companion Device Manager: which devices the app manages, and the dialog that adds one. */
interface CompanionSource {
  fun isAssociated(id: DeviceId): Boolean

  /**
   * Shows Android's association dialog for the device and returns once the user allowed it, then watches for the
   * device to come near, which wakes the app. Throws `cancelled` when the user declines, `unsupported` where the phone
   * has no Companion Device Manager.
   */
  suspend fun associate(id: DeviceId)

  /** Asks Android to wake the app when the associated device comes near (Android 12 and later); harmless twice. */
  fun observePresence(id: DeviceId)

  /** Ends the association and stops watching for the device; does nothing when there's none. */
  suspend fun disassociate(id: DeviceId)
}
