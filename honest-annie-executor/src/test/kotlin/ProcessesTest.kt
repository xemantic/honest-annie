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

import com.xemantic.kotlin.test.assert
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class ProcessesTest {

    @Test
    fun `should return exit code, output and error of process`() = runTest(timeout = 5.minutes) {
        // when
        val execution = executeProcess(listOf("bash", "-c", "echo out; echo err >&2; exit 3"))

        // then
        assert(execution.exitCode == 3)
        assert(execution.stdout == "out\n")
        assert(execution.stderr == "err\n")
        assert(!execution.succeeded)
    }

    @Test
    fun `should execute process with stdin, in directory, with environment`() = runTest(timeout = 5.minutes) {
        // given
        val directory = createTempDirectory("annie-process")

        // when
        val execution = executeProcess(
            command = listOf("bash", "-c", "cat; pwd -P; echo \$GREETING"),
            stdin = "from stdin\n".encodeToByteArray(),
            directory = directory.toString(),
            environment = mapOf("GREETING" to "hello")
        )

        // then
        assert(execution.succeeded)
        assert(execution.stdout == "from stdin\n${directory.toRealPath()}\nhello\n")
    }

    @Test
    fun `should not wait on stdin the process does not read`() = runTest(timeout = 5.minutes) {
        // when
        val execution = executeProcess(
            command = listOf("true"),
            stdin = ByteArray(10_000_000)
        )

        // then
        assert(execution.succeeded)
    }

    @Test
    fun `should truncate output of process`() = runTest(timeout = 5.minutes) {
        // when
        val execution = executeProcess(
            command = listOf("bash", "-c", "head -c 100000 /dev/zero | tr '\\0' a"),
            maxOutputSize = 10
        )

        // then
        assert(execution.succeeded)
        assert(execution.stdout == "aaaaaaaaaa\n[99990 more bytes truncated]")
        assert(execution.stdoutBytes.decodeToString() == "aaaaaaaaaa")
    }

    @Test
    fun `should keep binary output of process intact`() = runTest(timeout = 5.minutes) {
        // when
        val execution = executeProcess(listOf("bash", "-c", "printf '\\x89PNG\\xff\\xfe\\x00'"))

        // then
        assert(execution.succeeded)
        assert(execution.stdoutBytes.contentEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0xff.toByte(), 0xfe.toByte(), 0)))
    }

    @Test
    fun `should pass binary stdin to process intact`() = runTest(timeout = 5.minutes) {
        // given
        val bytes = ByteArray(256) { it.toByte() }

        // when
        val execution = executeProcess(listOf("cat"), stdin = bytes)

        // then
        assert(execution.succeeded)
        assert(execution.stdoutBytes.contentEquals(bytes))
    }

    @Test
    fun `should destroy process when timeout elapses`() = runTest(timeout = 5.minutes) {
        // when
        val execution = executeProcess(listOf("sleep", "600"), timeout = 100.milliseconds)

        // then
        assert(execution.exitCode == null)
        assert(!execution.succeeded)
    }

    @Test
    fun `should destroy process with its descendants when interrupted`() = runTest(timeout = 5.minutes) {
        // given
        val pidFile = createTempDirectory("annie-process").resolve("pid")
        var interrupted = false
        val executing = thread {
            try {
                executeProcess(listOf("bash", "-c", "sleep 600 & echo \$! > $pidFile.tmp && mv $pidFile.tmp $pidFile; wait"))
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        withContext(Dispatchers.Default) {
            while (!pidFile.exists()) delay(10.milliseconds)
        }
        val pid = pidFile.readText().trim().toLong()

        // when
        executing.interrupt()
        executing.join()

        // then
        assert(interrupted)
        // hangs until the test times out, unless the descendant is destroyed
        ProcessHandle.of(pid).orElse(null)?.onExit()?.await()
        assert(ProcessHandle.of(pid).map { it.isAlive }.orElse(false) == false)
    }

}
