package com.margelo.nitro.blebonded.features.connection.application.interfaces

import com.margelo.nitro.blebonded.features.connection.domain.AndroidConnectionOptions

/**
 * Where the Android workarounds set for every connection survive the app being killed, so the connections continued
 * at the next start use them before the app sets them again. Implemented with the app's preferences, and by a fake in
 * tests.
 */
interface AndroidDefaultsStore {
  /** The workarounds last set; null when the app never set any. */
  suspend fun load(): AndroidConnectionOptions?

  suspend fun save(defaults: AndroidConnectionOptions)
}
