/*
 * honest-annie - A recursive harness for cognizers acting through Kotlin scripts
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.annie.executor

import com.xemantic.annie.Execution
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.time.Duration

/**
 * Executes the [command] as a process, see [com.xemantic.annie.Agency.execute],
 * blocking the current thread until it exits, and its outputs are read, or the [timeout] elapses,
 * or the thread is interrupted, e.g. as the intent executing it is cancelled, which throws [InterruptedException].
 * In every case the process is destroyed, together with its descendants, once this function returns.
 *
 * The streams of the process are read and written by threads of their own, not awaited once the process is destroyed:
 * a descendant which escaped destruction, e.g. one orphaned by its exited parent, can hold them open indefinitely.
 */
fun executeProcess(
    command: List<String>,
    stdin: ByteArray? = null,
    directory: String? = null,
    environment: Map<String, String> = emptyMap(),
    timeout: Duration = Duration.INFINITE,
    maxOutputSize: Int = Int.MAX_VALUE
): Execution {
    val deadline = if (timeout.isInfinite()) null else System.nanoTime() + timeout.inWholeNanoseconds
    val process = ProcessBuilder(command)
        .apply {
            directory?.let { directory(File(it)) }
            environment().putAll(environment)
        }
        .start()
    try {
        val stdout = Capture(process.inputStream, maxOutputSize)
        val stderr = Capture(process.errorStream, maxOutputSize)
        thread(isDaemon = true, name = "process stdin") {
            try {
                process.outputStream.use { stream -> stdin?.let { stream.write(it) } }
            } catch (_: IOException) {
                // the process exited, or closed its stdin, without reading all of it
            }
        }
        val exited = waitUntil(deadline) { process.waitFor(it, NANOSECONDS) }
                && waitUntil(deadline) { stdout.read.await(it, NANOSECONDS) }
                && waitUntil(deadline) { stderr.read.await(it, NANOSECONDS) }
        return Execution(
            exitCode = if (exited) process.exitValue() else null,
            stdout = stdout.text,
            stderr = stderr.text,
            stdoutBytes = stdout.bytes
        )
    } finally {
        // the descendants first, as they cannot be reached once the process is destroyed
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
    }
}

/** Waits, for the nanoseconds left until the [deadline], or indefinitely without one, whether the [wait] succeeded. */
private inline fun waitUntil(deadline: Long?, wait: (nanos: Long) -> Boolean): Boolean =
    wait(if (deadline == null) Long.MAX_VALUE else (deadline - System.nanoTime()).coerceAtLeast(0))

/** The bytes read from the [stream] by a thread of its own, truncated to [maxSize]. */
private class Capture(stream: InputStream, private val maxSize: Int) {

    private val captured = ByteArrayOutputStream()

    private var truncated = 0L

    /** Counted down once the [stream] is read to its end. */
    val read = CountDownLatch(1)

    val bytes: ByteArray get() = synchronized(this) { captured.toByteArray() }

    /** The [bytes] decoded as UTF-8, telling how many more were truncated. */
    val text: String get() = synchronized(this) {
        val text = captured.toString(Charsets.UTF_8)
        if (truncated == 0L) text else "$text\n[$truncated more bytes truncated]"
    }

    init {
        thread(isDaemon = true, name = "process output") {
            try {
                stream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        synchronized(this) {
                            val kept = count.coerceAtMost(maxSize - captured.size())
                            captured.write(buffer, 0, kept)
                            truncated += count - kept
                        }
                    }
                }
            } catch (_: IOException) {
                // the stream is closed as the process is destroyed
            } finally {
                read.countDown()
            }
        }
    }

}
