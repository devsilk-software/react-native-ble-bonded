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
    val job =
      scope.launch(start = CoroutineStart.LAZY) {
        try {
          promise.resolve(block())
        } catch (cancelled: CancellationException) {
          // Still active: something inside gave up, not the app.
          if (isActive) {
            promise.reject(cancelled)
          } else {
            promise.reject(Exception(BleError(BleError.Code.CANCELLED, "The app cancelled the $name", deviceId = DeviceId(id), operation = name).jsMessage))
          }
        } catch (error: BleError) {
          promise.reject(Exception(error.jsMessage))
        } catch (error: Throwable) {
          promise.reject(error)
        }
      }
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
