package de.gesellix.docker.remote.api.core;

import java.time.Duration;

/**
 * Passed to {@link StreamCallback#onFailed(Exception)} when a stream didn't end before its timeout.
 * <p>
 * The stream has been closed. For operations like build, pull or push this means that the operation
 * has been aborted on the engine side, too. When following logs, events or stats, a timeout might be
 * the intended way to stop: implement {@link StreamCallback#onFailed(Exception)} and ignore this exception,
 * or stop earlier via the {@link Cancellable} passed to {@link StreamCallback#onStarting(Cancellable)}.
 */
public class StreamTimeoutException extends RuntimeException {

  private final Duration timeout;

  public StreamTimeoutException(Duration timeout, Throwable cause) {
    super("Stream didn't end before the timeout of " + timeout, cause);
    this.timeout = timeout;
  }

  public Duration getTimeout() {
    return timeout;
  }
}
