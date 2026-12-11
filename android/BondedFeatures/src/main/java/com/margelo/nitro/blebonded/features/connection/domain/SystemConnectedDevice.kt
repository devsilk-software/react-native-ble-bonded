package com.margelo.nitro.blebonded.features.connection.domain

import com.margelo.nitro.blebonded.shared.domain.DeviceId

/** A device connected to the phone by any app or by the system, Bonded included. */
data class SystemConnectedDevice(val id: DeviceId, val name: String?)
