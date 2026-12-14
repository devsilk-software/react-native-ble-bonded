package com.margelo.nitro.blebonded.features.gatt.application.interfaces

import com.margelo.nitro.blebonded.features.gatt.domain.SavedSubscription

/**
 * Where the subscriptions the app hasn't removed survive the app being killed. Implemented with the app's
 * preferences, and by a fake in tests.
 */
interface SubscriptionStore {
  suspend fun load(): List<SavedSubscription>

  suspend fun save(subscriptions: List<SavedSubscription>)
}
