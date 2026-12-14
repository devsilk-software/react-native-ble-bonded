package com.margelo.nitro.blebonded.features.connection.domain

/** One step of getting a connected device ready, in order. */
sealed interface SetupStep {
  data object WaitForBonding : SetupStep

  data class Pause(val ms: Long) : SetupStep

  data class Priority(val priority: ConnectionPriority) : SetupStep

  data class RequestMtu(val size: Int) : SetupStep

  data object RefreshServiceCache : SetupStep

  data object DiscoverServices : SetupStep
}

/**
 * The steps from connected to ready, from the workarounds and whether the device is bonded or bonding. Ends on
 * [priority], the one the app chose for this connection, when there is one.
 */
fun setupSteps(
  options: AndroidConnectionOptions,
  isBonded: Boolean,
  isBonding: Boolean,
  priority: ConnectionPriority? = null,
): List<SetupStep> =
  buildList {
    if (options.highPriorityDuringSetup) add(SetupStep.Priority(ConnectionPriority.HIGH))
    if (options.mtu > DEFAULT_MTU) add(SetupStep.RequestMtu(options.mtu))
    if (options.waitForBonding && isBonding) add(SetupStep.WaitForBonding)
    if ((isBonded || isBonding) && options.discoveryDelayMs > 0) add(SetupStep.Pause(options.discoveryDelayMs))
    if (options.refreshServiceCache == ServiceCacheRefresh.ALWAYS) add(SetupStep.RefreshServiceCache)
    add(SetupStep.DiscoverServices)
    (priority ?: ConnectionPriority.BALANCED.takeIf { options.highPriorityDuringSetup })?.let { add(SetupStep.Priority(it)) }
  }

/** Bluetooth's MTU before any is requested. */
const val DEFAULT_MTU = 23

/**
 * GATT statuses that pass on their own: 133 (`GATT_ERROR`, Android's catch-all), 62 (connection failed to be
 * established), 147 (connection timeout), 257 (`GATT_FAILURE`), and 8 (supervision timeout while connecting).
 */
fun isTransientStatus(status: Int): Boolean = status in setOf(133, 62, 147, 257, 8)

/**
 * Whether a connection that failed or dropped shows the device and the phone no longer share a bond, so connecting
 * again can't work until they pair again. Only for a device that was bonded: Android has dropped the bond since, or
 * the link ended with 6 (PIN or key missing). [linkEndedWith] is the status a connected link ended with, null for a
 * failure of another kind: from service discovery, 6 means something else. Other statuses, such as a failed
 * integrity check, also come from radio trouble on a healthy bond, so they don't count.
 */
fun isBondRemoved(wasBonded: Boolean, isBonded: Boolean, linkEndedWith: Int? = null): Boolean =
  wasBonded && (!isBonded || linkEndedWith == PIN_OR_KEY_MISSING)

private const val PIN_OR_KEY_MISSING = 6

/** Why a connected device disconnected, from Android's GATT status. */
fun disconnectReason(status: Int, isBluetoothOff: Boolean): DisconnectReason =
  when {
    isBluetoothOff -> DisconnectReason.BLUETOOTH_OFF
    status == 8 -> DisconnectReason.OUT_OF_RANGE
    status == 19 -> DisconnectReason.DEVICE_DISCONNECTED
    else -> DisconnectReason.FAILED
  }
