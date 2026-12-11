package com.margelo.nitro.blebonded.features.gatt.domain

import com.margelo.nitro.blebonded.shared.domain.CharacteristicUuid
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.ServiceUuid

/** A subscription the app made and hasn't removed, kept across launches so it continues when the app starts again. */
data class SavedSubscription(val device: String, val service: String, val characteristic: String, val isIndication: Boolean) {
  constructor(device: DeviceId, address: CharacteristicAddress, isIndication: Boolean) :
    this(device.rawValue, address.service.rawValue, address.characteristic.rawValue, isIndication)

  /** The device and characteristic, or null when what was saved can't be read back. */
  val target: Pair<DeviceId, CharacteristicAddress>?
    get() {
      val serviceUuid = ServiceUuid.parse(service) ?: return null
      val characteristicUuid = CharacteristicUuid.parse(characteristic) ?: return null
      return DeviceId(device) to CharacteristicAddress(serviceUuid, characteristicUuid)
    }
}

/**
 * The values a subscription receives while nothing in the app listens, kept in order until it listens again, up to
 * [limit] bytes; past it the oldest go, and how many is counted.
 */
class ValueBuffer(val limit: Int = DEFAULT_LIMIT) {
  private val kept = ArrayDeque<ByteArray>()
  private var bytes = 0

  var dropped = 0
    private set

  val values: List<ByteArray> get() = kept.toList()

  fun append(value: ByteArray) {
    kept.addLast(value)
    bytes += value.size + COST_PER_VALUE
    while (bytes > limit && kept.isNotEmpty()) {
      bytes -= kept.removeFirst().size + COST_PER_VALUE
      dropped += 1
    }
  }

  companion object {
    const val DEFAULT_LIMIT = 1_048_576

    /** What keeping one value costs beyond its bytes, counted toward the limit so many tiny values can't take far more memory than it says. */
    const val COST_PER_VALUE = 32
  }
}
