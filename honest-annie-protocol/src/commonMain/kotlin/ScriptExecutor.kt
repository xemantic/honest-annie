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

/**
 * Executes the intents of a cogitation, provided to the harness as `executor`, see [Cogitation].
 *
 * The intents are executed one after another in a session of their own, which is stateful, like a Kotlin notebook:
 * what an intent declares, e.g. a `val`, a function or a class, stays visible to the intents executed after it.
 * The session is released when the executor is closed, e.g. once its cogitation rests.
 *
 * What an intent does, e.g. executing a process, it does on the computer of the executor,
 * through the agency the executor provides it with, so that the executor can be a process of its own,
 * the cogitations it invokes, and what it perceives, retains and enunciates, being kept by the executor, see [ExecutedIntent],
 * while what it perceives of its cogitation, it perceives through the given metacognition.
 */
interface ScriptExecutor : AutoCloseable {
    /**
     * Executes the Kotlin [script] of an intent of nothing else, see the [execute] of an intent.
     */
    suspend fun execute(
        script: String,
        metacognition: Metacognition,
        usedSkills: Set<String> = emptySet(),
        skills: List<String> = usedSkills.toList(),
        constitution: Constitution? = null,
        repl: String? = null,
        alterer: ConstitutionAlterer? = null
    ): ExecutedIntent = execute(Phenomenon.Intent(script = script), metacognition, usedSkills, skills, constitution, repl, alterer)

    /**
     * Executes the [intent] expressed in the [Metacognition.cogitation] of the [metacognition]:
     * its edits applied first, all of them or none, see [Phenomenon.Intent.edits],
     * then its script, unless an edit failed, or the script is blank, in the [Phenomenon.Intent.language] of the intent.
     *
     * A Kotlin script is executed given the agency of the executor, provided as `agency`,
     * what the script invokes, see [ExecutedIntent.invoked], what it perceives, retains and enunciates, see [ExecutedIntent.output],
     * and the skills it uses, see [ExecutedIntent.skills], some of the [skills] its cogitation can use, being part of neither its result,
     * the [constitution] and the [repl] of its cogitation provided as `agency.constitution` and `agency.repl`, failing when `null`,
     * like `agency.alterConstitution`, the constitutions being altered by the [alterer],
     * and given what the [usedSkills] of its cogitation provide, e.g. the [metacognition] of the current step of the harness as `metacognition`,
     * declared to the session once a cogitation used them, and refused to the scripts of a cogitation which did not, e.g. sharing the session.
     * A Python script is executed by the Python of the intents, whether its cogitation uses the `python` skill or not,
     * the skill only providing that Python to the Kotlin scripts, as `python`,
     * and a bash script as a process, neither acting through the agency, so that its result is all of it.
     *
     * @return the [ExecutedIntent.result]: the report of the edits, if any, as a [Phenomenon.Text] telling where each one was applied,
     * followed by the result of the script:
     * of a Kotlin script, what the Python of the intents printed, see [Python], if anything, as a [Phenomenon.Text],
     * followed by the value of the script as a [Phenomenon.Text] of its `toString()` in plain text,
     * unless it is `Unit`, `null`, or a collection of nothing but `Unit`, e.g. of invocations,
     * or [Phenomenon.Data] of a `ByteArray`, e.g. an image the cognizer sees, or a phenomenon of the cogitation as is,
     * and by the versions resolved for the dependencies the script declared without a version, if any;
     * of a Python script, what it printed, followed by the `repr` of the value of its last statement, unless `None`, or not an expression;
     * of a bash script, what its process wrote to its standard output and error, followed by its exit code.
     * If the script failed, or timed out, the [Phenomenon.Impediment] describing it follows what Python printed instead of the value.
     * If an edit failed, its [Phenomenon.Impediment] is the only phenomenon, no file being changed, and the script not executed.
     * The [ExecutedIntent.output] is what the script perceived and retained, its value included, or enunciated, and the [ExecutedIntent.invoked] the cogitations it invoked,
     * the content of the texts and data it created being the [ExecutedIntent.contents].
     */
    suspend fun execute(
        intent: Phenomenon.Intent,
        metacognition: Metacognition,
        usedSkills: Set<String> = emptySet(),
        skills: List<String> = usedSkills.toList(),
        constitution: Constitution? = null,
        repl: String? = null,
        alterer: ConstitutionAlterer? = null
    ): ExecutedIntent {
        val edited: Pair<Phenomenon.Text, ByteArray>? = if (intent.edits.isEmpty()) null else try {
            textOf(applyEdits(intent.edits), "text/plain")
        } catch (e: Exception) {
            return ExecutedIntent(listOf(Phenomenon.Impediment("${e.message}\nNo file was changed, and the script was not executed.")))
        }
        val executed = if (intent.script.isBlank()) ExecutedIntent(emptyList()) else executeScript(intent, metacognition, usedSkills, skills, constitution, repl, alterer)
        return executed.copy(
            result = listOfNotNull(edited?.first) + executed.result,
            contents = listOfNotNull(edited).associate { (text, content) -> text.ref to content } + executed.contents
        )
    }

    /**
     * Executes the script of the [intent] in its [Phenomenon.Intent.language],
     * its edits already applied, see the [execute] of an intent, returning the result of the script and its output.
     */
    suspend fun executeScript(
        intent: Phenomenon.Intent,
        metacognition: Metacognition,
        usedSkills: Set<String>,
        skills: List<String>,
        constitution: Constitution?,
        repl: String?,
        alterer: ConstitutionAlterer?
    ): ExecutedIntent

    /** Releases the session of the intents, closing it again having no effect. */
    override fun close() {}
}

/**
 * Alters the constitutions for the intents, see [Agency.alterConstitution]: the host, which keeps every constitution, and gives each one its id,
 * so that an alteration is refused, or kept, where the constitutions are, never made by the executor of the intent.
 */
fun interface ConstitutionAlterer {
    /**
     * The constitution of the [text] meant for the [model], altering the one of the cogitation of the intent for the [reason], kept by the host,
     * which knows the constitution altered, so that an intent alters no other one.
     * @throws IllegalArgumentException when the host refuses the alteration, e.g. as it tells no reason, telling why.
     */
    suspend fun alter(text: String, reason: String, model: String): Constitution
}

/**
 * An intent executed by a [ScriptExecutor]: its [result], the response of the computer to the intent,
 * its [output], what its script perceived and retained through the agency, see [Agency.perceive] and [Agency.retain], followed by its value,
 * to be enunciated by the harness in the cogitation, or, when it [rests], what it enunciated and retained, see [Agency.enunciate], the output of the cogitation,
 * the cogitations it [invoked], in their order, see [Agency.invoke], to be unfolded by the host,
 * the [contents] of the texts and data it created, by their refs, to be kept by the host, see [Contents.keepAll],
 * the names of the [skills] it used, in their order, see [Agency.use], whose documents the harness responds with,
 * and whether it [rests] its cogitation: a Kotlin intent does, when it enunciated, see [Agency.enunciate], and neither failed, nor impeded.
 */
data class ExecutedIntent(
    val result: List<Phenomenon>,
    val output: List<Phenomenon> = emptyList(),
    val invoked: List<Invocation> = emptyList(),
    val contents: Map<String, ByteArray> = emptyMap(),
    val skills: List<String> = emptyList(),
    val rests: Boolean = false
)

/**
 * The invocation of a cogitation by an intent, see [Agency.invoke]: not a phenomenon of the invoking cogitation,
 * whose intent tells it, but what the host needs to unfold the invoked one,
 * the first enunciation of which is the [prompt], of this [id], which its outcome responds to, see [Enunciation.respondsTo].
 *
 * @property name given by the invoking intent, telling its outcome among the others, see [Enunciation.invocation].
 * @property constitution of the invoked cogitation, `null` when it is the one of its invoker,
 * one the host keeps, e.g. altered by [Agency.alterConstitution], or told by [Metacognition.constitutions].
 * @property computer the new computer started for the invoked cogitation, `null` when it runs on the computer of its invoker.
 * @property repl the name of the REPL the invoked cogitation runs in, `null` when it is the one of its invoker,
 * of its computer, `default` when a new one is started, unless another one is named.
 * @property independent whether the invoked cogitation perceives no invoker, see [Agency.invoke].
 * @property skills the names of the skills the invoked cogitation can use, `null` when they are the ones of its invoker.
 * @property use the names of the skills the invoked cogitation uses from the start, among the ones it can use.
 */
@Serializable
data class Invocation(
    val id: String,
    val name: String,
    val prompt: String,
    val constitution: Constitution? = null,
    val computer: Computer? = null,
    val repl: String? = null,
    val independent: Boolean = false,
    val skills: List<String>? = null,
    val use: List<String> = emptyList()
) {
    override fun toString(): String = "Invocation(id=$id, name=$name)"
}
