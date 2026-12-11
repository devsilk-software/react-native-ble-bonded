package com.margelo.nitro.blebonded.features.companion.application.useCases.checkAssociation

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** Whether the app has an association with the device in Android's Companion Device Manager. */
class CheckAssociation(private val source: CompanionSource) {
  operator fun invoke(id: DeviceId) = source.isAssociated(id)
}
