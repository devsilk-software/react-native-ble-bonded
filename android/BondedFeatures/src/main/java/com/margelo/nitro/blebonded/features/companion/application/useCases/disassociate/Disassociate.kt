package com.margelo.nitro.blebonded.features.companion.application.useCases.disassociate

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** Ends the device's association with the app; does nothing when there's none. */
class Disassociate(private val source: CompanionSource) {
  suspend operator fun invoke(id: DeviceId) {
    if (!source.isAssociated(id)) return
    source.disassociate(id)
  }
}
