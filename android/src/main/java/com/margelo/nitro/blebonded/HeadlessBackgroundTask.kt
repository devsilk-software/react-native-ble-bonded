package com.margelo.nitro.blebonded

import android.content.Context
import com.facebook.react.ReactApplication
import com.facebook.react.ReactInstanceEventListener
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReactContext
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.jstasks.HeadlessJsTaskConfig
import com.facebook.react.jstasks.HeadlessJsTaskContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs the app's background task, `ble.setBackgroundTask()`, through React Native's Headless JS when Android starts
 * the app without a screen (decision R5). Lives in the Nitro module because only this module may use React Native
 * (docs/architecture.md).
 *
 * It starts React itself, as HeadlessJsTaskService does, rather than through a service: Android doesn't let an app in
 * the background start a plain service.
 */
internal object HeadlessBackgroundTask {
  // The key ble.setBackgroundTask() registers the task under, in src/api/background.ts.
  private const val TASK_KEY = "BondedBackgroundTask"
  private const val PREFERENCES = "com.devsilk.bonded.backgroundTask"
  private const val HAS_TASK = "hasTask"

  private val hasStarted = AtomicBoolean(false)

  fun setHasTask(context: Context, hasTask: Boolean) {
    context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(HAS_TASK, hasTask).apply()
  }

  /** Starts JavaScript and runs the task, once per process; does nothing when the app has no task or React is running. */
  fun start(context: Context) {
    if (!context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(HAS_TASK, false)) return
    val host = (context.applicationContext as? ReactApplication)?.reactHost ?: return
    if (host.currentReactContext != null || !hasStarted.compareAndSet(false, true)) return
    host.addReactInstanceEventListener(
      object : ReactInstanceEventListener {
        override fun onReactContextInitialized(context: ReactContext) {
          host.removeReactInstanceEventListener(this)
          // Allowed in the foreground too: the user may open the app while JavaScript is starting.
          val task = HeadlessJsTaskConfig(TASK_KEY, Arguments.createMap(), 0, true)
          UiThreadUtil.runOnUiThread { HeadlessJsTaskContext.getInstance(context).startTask(task) }
        }
      },
    )
    host.start()
  }
}
