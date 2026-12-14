package com.margelo.nitro.blebonded

import android.content.Context
import com.facebook.react.ReactApplication
import com.facebook.react.ReactInstanceEventListener
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReactContext
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.common.LifecycleState
import com.facebook.react.interfaces.TaskInterface
import com.facebook.react.jstasks.HeadlessJsTaskConfig
import com.facebook.react.jstasks.HeadlessJsTaskContext
import java.lang.ref.WeakReference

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

  // The React start in progress, if any; once it's done, a later wake without React starts it again.
  private var starting: TaskInterface<Void>? = null
  private var listener: ReactInstanceEventListener? = null

  // The task Bonded started last, with its context, since task IDs count from 1 again in each context; weak, so a
  // destroyed context isn't kept. Used on the main thread only.
  private var taskContext: WeakReference<ReactContext>? = null
  private var taskId = 0

  fun setHasTask(context: Context, hasTask: Boolean) {
    context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(HAS_TASK, hasTask).apply()
  }

  /**
   * Runs the task when no screen is open and it isn't running yet, starting JavaScript first when it isn't running:
   * after a swipe the process is usually still there, kept by the foreground service, with React but no screen.
   * Does nothing when the app has no task.
   */
  @Synchronized
  fun start(context: Context) {
    if (!context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(HAS_TASK, false)) return
    val host = (context.applicationContext as? ReactApplication)?.reactHost ?: return
    // React creates its context before its JavaScript runs: a task started in between never runs, yet React Native
    // counts it as active, which then stops the task from starting at all. Android binds the companion service and
    // reports the device in the same moment, so a second start lands exactly there.
    val running = host.currentReactContext
    if (running != null && running.hasActiveReactInstance()) {
      UiThreadUtil.runOnUiThread { runIfNoScreen(running) }
      return
    }
    if (starting?.isCompleted() == false) return
    listener?.let(host::removeReactInstanceEventListener)
    val onStarted =
      object : ReactInstanceEventListener {
        override fun onReactContextInitialized(context: ReactContext) {
          host.removeReactInstanceEventListener(this)
          UiThreadUtil.runOnUiThread { runIfNoScreen(context) }
        }
      }
    listener = onStarted
    host.addReactInstanceEventListener(onStarted)
    starting = host.start()
  }

  private fun runIfNoScreen(context: ReactContext) {
    if (!context.hasActiveReactInstance()) return
    val tasks = HeadlessJsTaskContext.getInstance(context)
    // Only Bonded's own task counts: other libraries' Headless JS tasks, such as a push handler, may be running.
    val isRunning = taskContext?.get() === context && tasks.isTaskRunning(taskId)
    if (context.lifecycleState == LifecycleState.RESUMED || isRunning) return
    taskId = tasks.startTask(HeadlessJsTaskConfig(TASK_KEY, Arguments.createMap(), 0, false))
    taskContext = WeakReference(context)
  }
}
