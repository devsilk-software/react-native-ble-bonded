package com.margelo.nitro.blebonded.features.connection.domain

import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** A connection the app made and hasn't ended, kept across launches so it continues when the app starts again. */
data class ActiveConnection(
  val id: DeviceId,
  /** Milliseconds after a drop until reconnecting stops; null to keep trying. */
  val reconnectTimeoutMs: Long?,
  /** The connection's own workarounds, so it reconnects after a restart as it did after a drop. */
  val android: AndroidConnectionOverrides = AndroidConnectionOverrides(),
  /** The priority the app chose, applied again when the connection continues. */
  val priority: ConnectionPriority? = null,
)
