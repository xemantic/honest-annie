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

import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * A constitution cogitations unfold under
 * @property model it is meant for
 * @property alters the [id] of the constitution it alters, null for an original one
 * @property reason of the alteration, null for an original one
 */
@Serializable
data class Constitution(
    val id: String,
    val text: String,
    val model: String,
    val alters: String? = null,
    val reason: String? = null,
    val created: Instant = Clock.System.now()
)

/** A code-based intent is using an agency instance to act. */
interface Agency {
    /** current */
    val constitution: Constitution
    /** available */
    val skills: List<String>
    val usedSkills: List<String>
    /** of the current cogitation */
    val repl: String
    /** Requests [skills] to be used in subsequent intents */
    suspend fun use(vararg skills: String)
    /**
     * Alters the [constitution] for the [reason]
     * @throws IllegalArgumentException when the host refuses the alteration
     */
    suspend fun alterConstitution(
        text: String,
        reason: String,
        model: String = constitution.model
    ): Constitution
    /**
     * Invokes a child-cogitation under the [constitution], its first enunciation being the [prompt].
     * Returns immediately: once the current intent is executed, the children unfold, and the current cogitation awaits them,
     * perceiving their last enunciated phenomena once all of them rest, in the order they were invoked, each headed by its [name],
     * e.g. `prompts.forEachIndexed { i, prompt -> agency.invoke("part$i", prompt) }`.
     * A child the host could not unfold, e.g. its budget spent, is perceived as an impediment instead.
     * @param name telling its outcome, what it retained being read by [readText] in a later intent of yours: unique among the invocations of an intent
     * @param computer the type of a new computer to start for it, when null it runs on the current computer
     * @param repl the name of the REPL of its computer to run in, so that child cogitations can start a fresh REPL. Otherwise, the REPL is shared with the parent, and it starts with "default" on a new [computer]
     * @param independent whether it perceives itself as a root, note: the last enunciated phenomena will be still perceived by the parent
     * @param skills granted to the child
     * @param use skills it uses upfront, perceiving their documents before the [prompt]
     */
    suspend fun invoke(
        name: String,
        prompt: String,
        constitution: Constitution = this.constitution,
        computer: String? = null,
        repl: String = this.repl,
        independent: Boolean = false,
        skills: List<String> = this.skills,
        use: List<String> = emptyList()
    )
    /** You perceive the text once this intent is executed, your cogitation going on */
    suspend fun perceive(text: String, contentType: String = "text/markdown")
    /** You perceive the data, e.g. an image, like the text of the other [perceive] */
    suspend fun perceive(bytes: ByteArray, contentType: String)
    /**
     * Retains the text as a phenomenon perceived by no one, your cogitation going on: you perceive only a reference to it, and so does your invoker once you rest, its content read with [readText].
     * @param name telling it, unique among what an intent retains, a later intent retaining by it again replacing it
     */
    suspend fun retain(name: String, text: String, contentType: String = "text/markdown")
    /** Retains data, read with [readBytes], like the text of the other [retain] */
    suspend fun retain(name: String, bytes: ByteArray, contentType: String)
    /**
     * Enunciates the text to your invoker, as your answer, resting your cogitation once this intent is executed.
     * What the intent perceives, or evaluates to, is perceived by no one.
     * @throws IllegalStateException in an intent which invokes, or uses a skill
     */
    suspend fun enunciate(text: String, contentType: String = "text/markdown")
    /** Enunciates data, e.g. an image, like the text of the other [enunciate] */
    suspend fun enunciate(bytes: ByteArray, contentType: String)
    /** You will perceive the [reason] to act on it */
    suspend fun impede(reason: String)
    /** Renders the Kotlin declaration of the fully qualified [name], as available to scripts */
    suspend fun resolveDeclaration(name: String, page: Int = 1, pageSize: Int = 10): String?
    suspend fun searchDeclarations(query: String, page: Int = 1, pageSize: Int = 10): String?
    /** Note: the execution output is not perceived unless you [perceive] it */
    suspend fun execute(
        command: List<String>,
        stdin: ByteArray? = null,
        directory: String? = null,
        environment: Map<String, String> = emptyMap(),
        timeout: Duration = 1.minutes
    ): Execution
    /**
     * The [lines] of the file at the [path], each range of line numbers.
     * @return numbered as by `cat -n`, ranges overlapping or adjacent read as one, and apart ones separated by `…`, the whole file when no [lines] is given
     */
    suspend fun read(path: String, vararg lines: IntRange): String
    /**
     * The text of a retained phenomenon
     * @param path its name, or `invocation_name/name` of one referred in the outcome of a cogitation you invoked, what your invoker retained being read the same way, unless you retained by the name
     */
    suspend fun readText(path: String, vararg lines: IntRange): String
    /**
     * The data of a retained phenomenon
     * @param path its name, or `invocation_name/name` of one referred in the outcome of a cogitation you invoked, what your invoker retained being read the same way, unless you retained by the name
     */
    suspend fun readBytes(path: String): ByteArray
}

/** Executes the [script] with `bash` */
suspend fun Agency.bash(
    script: String,
    timeout: Duration = 1.minutes
): Execution = execute(listOf("bash", "-c", script), timeout = timeout)

/** Executes the [command] with the [stdin] as UTF-8 text */
suspend fun Agency.execute(
    command: List<String>,
    stdin: String,
    directory: String? = null,
    environment: Map<String, String> = emptyMap(),
    timeout: Duration = 1.minutes
): Execution = execute(command, stdin.encodeToByteArray(), directory, environment, timeout)

/**
 * @param exitCode null when it was destroyed as the timeout elapsed
 * @param stdout decoded as UTF-8, telling if it was truncated
 * @param stdoutBytes the standard output as written, e.g. binary data to retain, truncated as [stdout] tells
 */
class Execution(val exitCode: Int?, val stdout: String, val stderr: String, val stdoutBytes: ByteArray) {
    val succeeded: Boolean get() = exitCode == 0
}
