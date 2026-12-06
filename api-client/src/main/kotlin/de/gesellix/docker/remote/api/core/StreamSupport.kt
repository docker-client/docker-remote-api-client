package de.gesellix.docker.remote.api.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.Duration

/**
 * Passes every element of this stream to the callback, blocking the calling thread until the stream ended.
 *
 * The callback learns exactly once how the stream ended:
 * - [StreamCallback.onFinished] when the stream ended regularly, or after the caller stopped it via the
 *   [Cancellable] passed to [StreamCallback.onStarting],
 * - [StreamCallback.onFailed] with a [StreamTimeoutException] when it didn't end before the timeout,
 * - [StreamCallback.onFailed] with the exception, when reading the stream or one of the callback methods failed.
 *
 * With the default [StreamCallback.onFailed], failures are rethrown to the caller.
 *
 * @param attachInput called after [StreamCallback.onStarting], before the first element is read.
 */
internal fun <T> Flow<T>.collectInto(
  callback: StreamCallback<in T>,
  timeoutMillis: Long,
  attachInput: (() -> Unit)? = null
) {
  var failure: Exception? = null
  runBlocking {
    launch {
      try {
        withTimeout(timeoutMillis) {
          callback.onStarting(Cancellable { this@launch.cancel() })
          attachInput?.invoke()
          collect { callback.onNext(it) }
        }
      } catch (e: TimeoutCancellationException) {
        failure = StreamTimeoutException(Duration.ofMillis(timeoutMillis), e)
      } catch (e: CancellationException) {
        // stopped by the caller
        throw e
      } catch (e: Exception) {
        failure = e
      }
    }
  }
  val e = failure
  if (e != null) {
    callback.onFailed(e)
  } else {
    callback.onFinished()
  }
}
