package com.margelo.nitro.blebonded.mocks

import com.margelo.nitro.blebonded.features.companion.application.interfaces.CompanionSource
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

/** A [CompanionSource] with the associations the test gives it; [refusal] is what the dialog answers instead of allowing. */
class FakeCompanionSource(associated: Set<DeviceId> = emptySet()) : CompanionSource {
  val associations = CopyOnWriteArraySet(associated)
  val dialogs = CopyOnWriteArrayList<DeviceId>()

  @Volatile var refusal: BleError? = null

  override fun isAssociated(id: DeviceId) = id in associations

  override suspend fun associate(id: DeviceId) {
    dialogs.add(id)
    refusal?.let { throw it }
    associations.add(id)
  }

  override suspend fun disassociate(id: DeviceId) {
    associations.remove(id)
  }
}
