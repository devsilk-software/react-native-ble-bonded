package com.margelo.nitro.blebonded.features.companion.application.services

import com.margelo.nitro.blebonded.features.companion.application.useCases.disassociate.Disassociate
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Ends the association of a device the app forgets, which the `connection` feature announces on the event bus. */
class DisassociateForgotten(private val disassociate: Disassociate, private val bus: EventBus, private val scope: CoroutineScope) {
  fun start() {
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
      bus.events().collect { event ->
        val id = event.deviceId
        if (event.kind != DomainEvent.Kind.FORGOTTEN || id == null) return@collect
        try {
          disassociate(id)
        } catch (failure: BleError) {
          // Forgetting has happened either way; the association goes with the app's next call or uninstall.
        }
      }
    }
  }
}
