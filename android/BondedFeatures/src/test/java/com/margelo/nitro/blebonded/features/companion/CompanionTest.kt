package com.margelo.nitro.blebonded.features.companion

import com.margelo.nitro.blebonded.features.companion.application.services.DisassociateForgotten
import com.margelo.nitro.blebonded.features.companion.application.useCases.associate.Associate
import com.margelo.nitro.blebonded.features.companion.application.useCases.disassociate.Disassociate
import com.margelo.nitro.blebonded.mocks.FakeCompanionSource
import com.margelo.nitro.blebonded.mocks.eventually
import com.margelo.nitro.blebonded.shared.application.EventBus
import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.blebonded.shared.domain.DomainEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

private val device = DeviceId("AA:BB:CC:DD:EE:FF")

class CompanionTest : BehaviorSpec({
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  afterSpec { scope.cancel() }

  given("Android's Companion Device Manager") {
    then("associates a device through Android's dialog, and at once when it already is") {
      val source = FakeCompanionSource()
      val associate = Associate(source)

      associate(device)
      associate(device)

      source.dialogs shouldBe listOf(device)
      source.isAssociated(device) shouldBe true
    }

    then("reports that the user didn't allow the association") {
      val source = FakeCompanionSource().apply { refusal = BleError(BleError.Code.CANCELLED, "Declined", deviceId = device, operation = "associate") }

      shouldThrow<BleError> { Associate(source)(device) }.code shouldBe BleError.Code.CANCELLED
      source.isAssociated(device) shouldBe false
    }

    then("ends a device's association, and does nothing when there's none") {
      val source = FakeCompanionSource(setOf(device))
      val disassociate = Disassociate(source)

      disassociate(device)
      disassociate(device)

      source.isAssociated(device) shouldBe false
    }

    then("ends the association of a device the app forgets") {
      val source = FakeCompanionSource(setOf(device))
      val bus = EventBus()
      DisassociateForgotten(Disassociate(source), bus, scope).start()

      bus.publish(DomainEvent(DomainEvent.Kind.FORGOTTEN, device))
      eventually { !source.isAssociated(device) }

      source.isAssociated(device) shouldBe false
    }
  }
})
