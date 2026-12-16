package com.margelo.nitro.blebonded.features.gatt.application.useCases.detach

import com.margelo.nitro.blebonded.features.gatt.application.services.SubscriptionRegistry

/** Stops listening to a subscription and keeps it: notifications stay on, and its values wait until the app subscribes again. */
class Detach(private val registry: SubscriptionRegistry) {
  suspend operator fun invoke(subscription: Int) = registry.detach(subscription)
}
