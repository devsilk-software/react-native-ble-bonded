package com.margelo.nitro.blebonded.features.companion.application.useCases.associate

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** Associates the device with the app through Android's dialog; returns at once when it already is. */
class Associate(private val source: CompanionSource) {
  suspend operator fun invoke(id: DeviceId) {
    if (source.isAssociated(id)) return
    source.associate(id)
  }
}
