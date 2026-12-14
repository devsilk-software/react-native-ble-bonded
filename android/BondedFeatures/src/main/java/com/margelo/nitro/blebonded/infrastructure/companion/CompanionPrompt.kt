package com.margelo.nitro.blebonded.infrastructure.companion

import android.content.IntentSender

/**
 * Android's dialog that asks the user to let the app manage a companion device. Showing it needs the app's current
 * activity, which only the Nitro module can reach (through React Native), so the module implements this and passes it
 * to the composition root.
 */
interface CompanionPrompt {
  /** Shows the dialog [dialog] opens and returns how the user answered. */
  suspend fun show(dialog: IntentSender): Answer

  /** [NO_ANSWER]: the answer never arrived, for example because JavaScript reloaded while the dialog was open. */
  enum class Answer { ALLOWED, DECLINED, NO_ACTIVITY, NO_ANSWER }
}
