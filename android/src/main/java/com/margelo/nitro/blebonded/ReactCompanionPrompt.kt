package com.margelo.nitro.blebonded

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.ReactContext
import com.margelo.nitro.NitroModules
import com.margelo.nitro.blebonded.infrastructure.companion.CompanionPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Android's companion device dialog, shown through React Native's activity. Lives in the Nitro module because only
 * this module may use React Native (docs/architecture.md); the features only see [CompanionPrompt].
 */
object ReactCompanionPrompt : CompanionPrompt {
  private const val REQUEST_CODE = 0xB0EF

  // A reload while the dialog is open sends its answer to the new React context, never to this listener; without a
  // limit the lock would stay held and every later dialog wait forever.
  private const val ANSWER_TIMEOUT_MS = 5 * 60_000L

  /** One dialog at a time owns the request code, so an answer can never resolve another dialog's request. */
  private val lock = Mutex()

  override suspend fun show(dialog: IntentSender): CompanionPrompt.Answer =
    lock.withLock {
      val context = NitroModules.applicationContext as? ReactContext ?: return CompanionPrompt.Answer.NO_ACTIVITY
      val activity = context.currentActivity ?: return CompanionPrompt.Answer.NO_ACTIVITY
      withTimeoutOrNull(ANSWER_TIMEOUT_MS) { showAndWait(context, activity, dialog) } ?: CompanionPrompt.Answer.NO_ANSWER
    }

  private suspend fun showAndWait(context: ReactContext, activity: Activity, dialog: IntentSender): CompanionPrompt.Answer =
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { continuation ->
        val listener =
          object : BaseActivityEventListener() {
            override fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?) {
              if (requestCode != REQUEST_CODE) return
              context.removeActivityEventListener(this)
              val answer = if (resultCode == Activity.RESULT_OK) CompanionPrompt.Answer.ALLOWED else CompanionPrompt.Answer.DECLINED
              if (continuation.isActive) continuation.resume(answer)
            }
          }
        context.addActivityEventListener(listener)
        continuation.invokeOnCancellation { context.removeActivityEventListener(listener) }
        try {
          activity.startIntentSenderForResult(dialog, REQUEST_CODE, null, 0, 0, 0)
        } catch (error: IntentSender.SendIntentException) {
          context.removeActivityEventListener(listener)
          continuation.resume(CompanionPrompt.Answer.NO_ACTIVITY)
        }
      }
    }
}
