package de.gesellix.docker.remote.api.core

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Types
import de.gesellix.docker.response.JsonChunksReader
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Closeable
import okio.Socket
import okio.appendingSink
import okio.buffer
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Type
import java.nio.file.Files

fun Request?.isTcpUpgrade(): Boolean {
  if (this == null) {
    return false
  }
  return this.header("Connection")?.contains("Upgrade", ignoreCase = true) ?: false &&
      this.header("Upgrade")?.contains("tcp", ignoreCase = true) ?: false
}

fun Response?.isTcpUpgrade(): Boolean {
  if (this == null) {
    return false
  }
  return this.header("Connection")?.contains("Upgrade", ignoreCase = true) ?: false &&
      this.header("Upgrade")?.contains("tcp", ignoreCase = true) ?: false
}

/**
 * Runs a blocking read via runInterruptible on Dispatchers.IO, so that cancelling the collecting coroutine
 * (e.g. a withTimeout() or an explicit Cancellable.cancel()) interrupts the thread blocked in the read.
 *
 * Socket implementations report such an interrupt as an IOException (e.g. InterruptedIOException for
 * named pipes, ClosedByInterruptException for channels) instead of the InterruptedException
 * runInterruptible translates to a cancellation. When the coroutine has been cancelled, that IOException
 * is only a consequence of the cancellation, so we report the cancellation instead of a failed read.
 */
@PublishedApi
internal suspend fun <T> readInterruptible(read: () -> T): T =
  withContext(Dispatchers.IO) {
    try {
      runInterruptible { read() }
    } catch (e: IOException) {
      ensureActive()
      throw e
    }
  }

/**
 * Emits the elements read via [hasNext] and [readNext], until [hasNext] returns false.
 *
 * Interrupting a thread doesn't end every blocking read: e.g. a read on a junixsocket AFUNIXSocket
 * (Unix domain socket, the default connection to a local engine) stays blocked until the next data arrives.
 * So when the collector is cancelled while a read is blocked (a timeout, or Cancellable.cancel()),
 * [cancelRead] is called to close the underlying connection, which reliably ends the read.
 */
@PublishedApi
internal suspend fun <T> FlowCollector<T>.emitReads(cancelRead: () -> Unit, hasNext: () -> Boolean, readNext: () -> T) {
  coroutineScope {
    val completed = AtomicBoolean(false)
    val cancelReadOnCancellation = launch(start = CoroutineStart.UNDISPATCHED) {
      try {
        awaitCancellation()
      } finally {
        if (!completed.get()) {
          cancelRead()
        }
      }
    }
    try {
      while (readInterruptible { hasNext() }) {
        emit(readInterruptible { readNext() })
      }
      completed.set(true)
    } finally {
      cancelReadOnCancellation.cancel()
    }
  }
}

fun ResponseBody?.consumeFile(): File? {
  if (this == null) {
    return null
  }
  val f = Files.createTempFile("tmp.de.gesellix.docker.client", null).toFile()
  f.deleteOnExit()
  val sink = f.appendingSink().buffer()
  sink.writeAll(source())
  sink.close()
  closeQuietly()
  return f
}

fun ResponseBody?.consumeInputStream(): InputStream? {
  if (this == null) {
    return null
  }
  return source().inputStream()
}

/**
 * @param cancelRead called when the collector of the returned flow is cancelled while reading,
 * to end a blocking read, e.g. via [okhttp3.Call.cancel]. Without it, the body is closed.
 */
inline fun <reified T : Any?> ResponseBody?.consumeStream(mediaType: String?, noinline cancelRead: (() -> Unit)? = null): Flow<T> {
  if (this == null) {
    return emptyFlow()
  }
  when (mediaType) {
    "application/json",
    "application/jsonl" -> {
      val reader = JsonChunksReader<T>(source(), Serializer.moshi)
      val events = flow {
        // The blocking calls run via runInterruptible on Dispatchers.IO so that cancelling this flow's
        // collector (e.g. a withTimeout() or an explicit Cancellable.cancel()) actually interrupts the
        // thread blocked in the underlying read, rather than only taking effect at the next suspension
        // point -- which never arrives if the read itself never returns. JsonChunksReader.hasNext()
        // already checks Thread.currentThread().isInterrupted() for exactly this reason.
        emitReads(cancelRead ?: { this@consumeStream.closeQuietly() }, { reader.hasNext() }, { reader.readNext(T::class.java) })
        this@consumeStream.closeQuietly()
      }
      return events
    }

    else -> {
      throw UnsupportedOperationException("Can't handle media type $mediaType")
    }
  }
}

fun Socket?.consumeFrames(mediaType: String?): Flow<Frame> {
  val socket = this
  if (this == null) {
    return emptyFlow()
  }
  when (mediaType) {
    ApiClient.DockerMultiplexedStreamMediaType,
    ApiClient.DockerRawStreamMediaType -> {
      val reader = FrameReader(source, mediaType)
      val events = flow {
        // See the comment in consumeStream(): runInterruptible+Dispatchers.IO makes cancellation
        // (withTimeout(), Cancellable.cancel()) actually interrupt the thread blocked in the underlying
        // socket read, which FrameReader.hasNext() already anticipates via its interrupted-flag check.
        emitReads({ socket.cancel() }, { reader.hasNext() }, { reader.readNext(Frame::class.java) })
        source.closeQuietly()
//        this@consumeFrames.cancel()
      }
      return events
    }

    else -> {
      throw UnsupportedOperationException("Can't handle media type $mediaType")
    }
  }
}

/**
 * @param cancelRead called when the collector of the returned flow is cancelled while reading,
 * to end a blocking read, e.g. via [okhttp3.Call.cancel]. Without it, the body is closed.
 */
@JvmOverloads
fun ResponseBody?.consumeFrames(mediaType: String?, cancelRead: (() -> Unit)? = null): Flow<Frame> {
  if (this == null) {
    return emptyFlow()
  }
  when (mediaType) {
    ApiClient.DockerMultiplexedStreamMediaType,
    ApiClient.DockerRawStreamMediaType -> {
      val reader = FrameReader(source(), mediaType)
      val events = flow {
        // See the comment in consumeStream()/Socket.consumeFrames() above.
        emitReads(cancelRead ?: { this@consumeFrames.closeQuietly() }, { reader.hasNext() }, { reader.readNext(Frame::class.java) })
        this@consumeFrames.closeQuietly()
      }
      return events
    }

    else -> {
      throw UnsupportedOperationException("Can't handle media type $mediaType")
    }
  }
}

inline fun <reified T : Any?> ResponseBody.consumeJson(): T? {
  val content = string()
  return Serializer.moshi.adapter(T::class.java).fromJson(content)
}

inline fun <reified T : Any?> ResponseBody.consumeJson(type: Type): T? {
  val content = string()
  val adapterType: Type = Types.newParameterizedType(T::class.java, type)
  val adapter: JsonAdapter<T?> = Serializer.moshi.adapter(adapterType)
  return adapter.fromJson(content)
}

//fun <T> Flow<T>.takeUntilSignal(signal: Flow<Unit>): Flow<T> = flow {
//  try {
//    coroutineScope {
//      launch {
//        signal.take(1).collect()
//        println("signalled")
//        this@coroutineScope.cancel()
//      }
//
//      collect {
//        emit(it)
//      }
//    }
//
//  } catch (e: CancellationException) {
//    //ignore
//  }
//}

fun Closeable.closeQuietly() {
  try {
    close()
  } catch (rethrown: RuntimeException) {
    throw rethrown
  } catch (_: Exception) {
  }
}
