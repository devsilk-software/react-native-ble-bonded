package com.margelo.nitro.blebonded.features.connection.domain

import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** A connection the app made and hasn't ended, kept across launches so it continues when the app starts again. */
data class ActiveConnection(
  val id: DeviceId,
  /** Milliseconds after a drop until reconnecting stops; null to keep trying. */
  val reconnectTimeoutMs: Long?,
)
