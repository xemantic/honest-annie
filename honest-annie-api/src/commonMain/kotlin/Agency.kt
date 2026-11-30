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
    val text: String,
    val model: String,
    val alters: String? = null,
    val reason: String? = null,
    val created: Instant = Clock.System.now()
) {
    fun altered(text: String, reason: String, model: String = this.model) = Constitution(text, model, alters = id, reason = reason)
}

/**
 * A code-based intent is using an agency instance to act.
 * Note: the last expression of the script, if not a function or Unit, will be converted to: `agency.enunciate(result.toString())`.
 * Note: an inference expressing only text, and no intent, rests the cogitation like [Agency.rest], the text being perceived by the parent.
 */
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
     * Invokes a child-cogitation under the [constitution], its first enunciation being the [prompt].
     * Returns immediately: once the current intent is executed, the children unfold, and the current cogitation awaits them,
     * perceiving their last enunciated phenomena once all of them rest, in the order they were invoked, each headed by its [name],
     * e.g. `prompts.forEachIndexed { i, prompt -> agency.invoke("part$i", prompt) }`.
     * A child the host could not unfold, e.g. its budget spent, is perceived as an impediment instead.
     * @param name telling its outcome, read by [readText] in a later parent intent: unique among the invocations of an intent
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
    /**
     * Enunciates text, so that you perceive it either fully, or as a reference to read it with [readText] (requires [name]).
     * Note: calling [rest] will forward perception to the parent.
     * @param perceived false to perceive only the reference
     * @param name telling it among the output
     */
    suspend fun enunciate(text: String, contentType: String = "text/markdown", perceived: Boolean = true, name: String? = null)
    /**
     * Enunciates data, so that you perceive it either fully, or as a reference to read it with [readBytes] (requires [name]).
     * Note: calling [rest] will forward perception to the parent.
     * @param perceived false to perceive only the reference
     * @param name telling it among the output
     */
    suspend fun enunciate(bytes: ByteArray, contentType: String, perceived: Boolean = true, name: String? = null)
    /** You will perceive the [reason] to act on it */
    suspend fun impede(reason: String)
    /**
     * Do not perceive enunciated phenomena anymore, unless the intent failed with exception or [impede] was called. Any phenomena enunciated by this intent will be perceived by the parent cogitation, or presented to the caller if this cogitation is a root.
     */
    suspend fun rest()
    /** Renders the Kotlin declaration of the fully qualified [name], as available to scripts */
    suspend fun resolveDeclaration(name: String, page: Int = 1, pageSize: Int = 10): String?
    suspend fun searchDeclarations(query: String, page: Int = 1, pageSize: Int = 10): String?
    /** Note: to perceive the execution output you have to enunciate */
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
     * The text of a named enunciated phenomenon
     * @param path a single name or `invocation_name/enunciation_name`, if you perceive these references as a parent
     */
    suspend fun readText(path: String, vararg lines: IntRange): String
    /**
     * The data of a named enunciated phenomenon
     * @param path a single name or `invocation_name/enunciation_name`, if you perceive these references as a parent
     */
    suspend fun readBytes(path: String): ByteArray
}

/** SHA-256 of all but [Constitution.created], in hex, referred to by the constitutions altering it, see [Constitution.alters] */
expect val Constitution.id: String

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
 * @param stdoutBytes the standard output as written, e.g. binary data to enunciate, truncated as [stdout] tells
 */
class Execution(val exitCode: Int?, val stdout: String, val stderr: String, val stdoutBytes: ByteArray) {
    val succeeded: Boolean get() = exitCode == 0
}
