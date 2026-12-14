package com.margelo.nitro.blebonded.features.connection.domain

/** How often Android lets the phone and the device exchange packets. Faster uses more power; balanced is Android's default. */
enum class ConnectionPriority {
  HIGH,
  BALANCED,
  LOW_POWER,
}
