package com.margelo.nitro.blebonded

import com.margelo.nitro.blebonded.shared.domain.BleError
import com.margelo.nitro.blebonded.shared.domain.DeviceId
import com.margelo.nitro.core.Promise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The operations JavaScript may cancel, by the number it gave each. Cancelling one cancels its coroutine, so its caller
 * stops waiting: the GATT queue then never sends it if it's still queued, or drops its answer if it's under way.
 */
class CancellableOperations {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val jobs = ConcurrentHashMap<Double, Job>()

  /**
   * Runs [block] for the app's call [name] on device [id] and settles the promise with its result, a `BleError` it
   * throws, or `cancelled` once [cancel] is called with [operation]. Registered before this returns, so a cancel that
   * follows the call always finds it.
   */
  fun <T> run(operation: Double?, name: String, id: String, block: suspend () -> T): Promise<T> {
    val promise = Promise<T>()
    val isSettled = AtomicBoolean(false)
    val cancelled = { Exception(BleError(BleError.Code.CANCELLED, "The app cancelled the $name", deviceId = DeviceId(id), operation = name).jsMessage) }
    val job =
      scope.launch(start = CoroutineStart.LAZY) {
        val outcome =
          try {
            Result.success(block())
          } catch (failure: CancellationException) {
            // Still active: something inside gave up, not the app.
            Result.failure(if (isActive) failure else cancelled())
          } catch (error: BleError) {
            Result.failure(Exception(error.jsMessage))
          } catch (error: Throwable) {
            Result.failure(error)
          }
        if (isSettled.compareAndSet(false, true)) outcome.fold(promise::resolve, promise::reject)
      }
    // A job cancelled before it ran never runs its block, so nothing else settles the promise.
    job.invokeOnCompletion { cause -> if (cause != null && isSettled.compareAndSet(false, true)) promise.reject(cancelled()) }
    if (operation != null) {
      jobs[operation] = job
      job.invokeOnCompletion { jobs.remove(operation, job) }
    }
    job.start()
    return promise
  }

  fun cancel(operation: Double) {
    jobs.remove(operation)?.cancel()
  }
}
