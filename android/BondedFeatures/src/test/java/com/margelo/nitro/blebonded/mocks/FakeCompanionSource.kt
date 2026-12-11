package com.margelo.nitro.blebonded.mocks

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import kotlinx.coroutines.delay
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

/**
 * A [CompanionSource] with the associations the test gives it; [refusal] is what the dialog answers instead of allowing,
 * after [answerDelayMs].
 */
class FakeCompanionSource(associated: Set<DeviceId> = emptySet()) : CompanionSource {
  val associations = CopyOnWriteArraySet(associated)
  val dialogs = CopyOnWriteArrayList<DeviceId>()
  val presenceRequests = CopyOnWriteArrayList<DeviceId>()

  @Volatile var refusal: BleError? = null

  @Volatile var answerDelayMs = 0L

  override fun isAssociated(id: DeviceId) = id in associations

  override suspend fun associate(id: DeviceId) {
    dialogs.add(id)
    delay(answerDelayMs)
    refusal?.let { throw it }
    associations.add(id)
    observePresence(id)
  }

  override fun observePresence(id: DeviceId) {
    presenceRequests.add(id)
  }

  override suspend fun disassociate(id: DeviceId) {
    associations.remove(id)
  }
}
