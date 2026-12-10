package com.margelo.nitro.blebonded.features.companion.application.useCases.associate

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Associates the device with the app through Android's dialog, one dialog at a time. When it already is, it only asks
 * Android again to wake the app when the device comes near, which may have failed the first time.
 */
class Associate(private val source: CompanionSource) {
  private val lock = Mutex()

  suspend operator fun invoke(id: DeviceId) =
    lock.withLock {
      if (source.isAssociated(id)) source.observePresence(id) else source.associate(id)
    }
}
