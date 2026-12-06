package de.gesellix.docker.remote.api.core;

import okio.Sink;

public interface StreamCallback<T> {

  default void onStarting(Cancellable cancellable) {
  }

  default void attachInput(Sink sink) {
    try {
      Thread.sleep(500);
      sink.close();
    } catch (Exception ignored) {
    }
    throw new IllegalStateException("Falling back to default implementation that closes the sink after 500ms. This is probably not what you want. Please provide a custom implementation of this method to handle the input stream.");
  }

  void onNext(T element);

  /**
   * Called once, when the stream ended because of an error, e.g. an I/O error, an exception thrown by
   * one of the other callback methods, or a timeout ({@link StreamTimeoutException}).
   * Either this method or {@link #onFinished()} is called, not both.
   * <p>
   * The default implementation rethrows the exception (wrapped, if it's a checked one),
   * so that the streaming call fails.
   */
  default void onFailed(Exception e) {
    if (e instanceof RuntimeException) {
      throw (RuntimeException) e;
    }
    throw new RuntimeException(e);
  }

  /**
   * Called once, when the stream ended regularly, or after it has been stopped via the {@link Cancellable}
   * passed to {@link #onStarting(Cancellable)}.
   * Either this method or {@link #onFailed(Exception)} is called, not both.
   */
  default void onFinished() {
  }
}
