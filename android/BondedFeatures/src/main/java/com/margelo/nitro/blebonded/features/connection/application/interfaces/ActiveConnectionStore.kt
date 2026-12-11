package com.margelo.nitro.blebonded.features.connection.application.interfaces

import com.margelo.nitro.blebonded.features.connection.domain.ActiveConnection

/**
 * Where the connections the app hasn't ended survive the app being killed. Implemented with the app's preferences, and
 * by a fake in tests.
 */
interface ActiveConnectionStore {
  suspend fun load(): List<ActiveConnection>

  suspend fun save(connections: List<ActiveConnection>)
}
