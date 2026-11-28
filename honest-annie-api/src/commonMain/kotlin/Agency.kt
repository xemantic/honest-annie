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

package com.xemantic.annie

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

interface Agency {
    /** available */
    val skills: List<String>
    val usedSkills: List<String>
    /** Requests [skills] to be used in subsequent intents */
    suspend fun use(vararg skills: String)
    /**
     * Invokes a child-cogitation under the [constitution], its first enunciation being the [prompt].
     * Returns immediately: once the current intent is executed, the cogitations it invoked unfold, and the current one awaits them,
     * perceiving their outcomes once all of them rest, in the order they were invoked.
     *
     * @param constitution when null, the same as the current constitution
     * @param computer the type of a new computer to start for it, one the host offers, otherwise it runs on the computer of the [repl].
     * @param repl the name of the REPL to run in, the one of that name of the cogitations of the tree, on the computer it is open on,
     * otherwise opened on the current computer, or on the new [computer], its first REPL, reached by the intents naming it, see [Phenomenon.Intent.repl].
     * When `null`, the current REPL, sharing its declarations, or a new one, unnamed, on a new [computer], or when [independent].
     * @param independent whether it perceives itself as a root, unable to reach the current cogitation as a parent, only its outcome returning:
     * with a new [computer] too, it shares nothing with it.
     * @param skills granted to the child
     * @param use skills it uses upfront
     */
    suspend fun invoke(
        prompt: String,
        constitution: String? = null,
        computer: String? = null,
        repl: String? = null,
        independent: Boolean = false,
        skills: List<String> = this.skills,
        use: List<String> = emptyList()
    )
    /**
     * Enunciates a [Phenomenon.Text] as the output of the current cogitation,
     * which is perceived by its invoker once the cogitation rests.
     * Enunciated by an intent, it is not part of the result of the intent, but precedes it in the cogitation:
     * what the intent needs to perceive in the response to it is the value of its last expression.
     */
    suspend fun enunciate(text: String, contentType: String = "text/markdown")
    /** Enunciates a [Phenomenon.Data] as the output of the current cogitation, like the text [enunciate]. */
    suspend fun enunciate(bytes: ByteArray, contentType: String)
    /** Enunciates a [Phenomenon.Impediment] as the output of the current cogitation, like the text [enunciate]. */
    suspend fun impede(reason: String)
    /** Renders the Kotlin declaration of the fully qualified [name], as available to scripts */
    suspend fun resolveDeclaration(name: String, page: Int = 1, pageSize: Int = 10): String?
    suspend fun searchDeclarations(query: String, page: Int = 1, pageSize: Int = 10): String?
    /**
     * Executes the [command] as a process,
     * writing the [input] to its standard input, in the [directory], with the [environment] added to the inherited one.
     * Suspends until the process exits, and its outputs are read.
     * The process is destroyed, together with its descendants, when the [timeout] elapses,
     * or when the intent executing it is cancelled.
     * Its outputs are kept whole, e.g. to be processed by the script, also when long:
     * you perceive only the beginning of a long text of the result of an intent.
     *
     * What the process outputs is perceived only when the script makes it so:
     * by evaluating to it, so that you perceive it in the result of the intent,
     * or by [enunciate]-ing it as the output of the current cogitation.
     */
    suspend fun execute(
        command: List<String>,
        input: String? = null,
        directory: String? = null,
        environment: Map<String, String> = emptyMap(),
        timeout: Duration = 1.minutes
    ): Execution
    /**
     * The [lines] of the file at the [path], each range of line numbers.
     * @return numbered as by `cat -n`, ranges overlapping or adjacent read as one, and apart ones separated by `…`, the whole file when no [lines] is given
     */
    suspend fun read(path: String, vararg lines: IntRange): String
}

/** Executes the [script] with `bash`, see [Agency.execute]. */
suspend fun Agency.bash(
    script: String,
    timeout: Duration = 1.minutes
): Execution = execute(listOf("bash", "-c", script), timeout = timeout)

/** @param exitCode null when it was destroyed as the timeout elapsed */
data class Execution(val exitCode: Int?, val stdout: String, val stderr: String) {
    val succeeded: Boolean get() = exitCode == 0
}
