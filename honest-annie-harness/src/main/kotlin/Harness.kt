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

package com.xemantic.annie.harness

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Contents
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Inference
import com.xemantic.annie.Metacognition
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.ScriptExecutor
import com.xemantic.annie.id
import com.xemantic.annie.keepAll
import com.xemantic.annie.skill
import com.xemantic.annie.text
// The harness: unfolds the cogitation by a single inference of the cognizer, executing the intent it expresses.
// The host calls it again for the next inference, unless the cogitation rests, or awaits the cogitations it invoked.
//
// The edits of files an intent carries, see `Edit`, are applied before its script, all of them or none,
// the response telling where, or which edit failed, the script then not being executed.
// Each intent is executed as a Kotlin script in the session of the intents of the cogitation, stateful like a Kotlin notebook,
// so that its declarations stay visible to the next intents. Its body suspends, calling suspend functions directly,
// and the value of its last expression is its result. `agency` is provided: the Agency within the
// cogitation, invoking new cogitations, enunciating its output, using skills, acting on the computer and resolving the Kotlin API.
// What a skill provides, e.g. `http`, is provided too, once the cogitation used the skill, see `Cogitation.usedSkills`,
// a skill it can use, see `Cogitation.skills`, the result of the intent using it ending with the document of the skill, see `Phenomenon.Skill`.
// An intent of the `language` python is executed by the Python of the REPL, which the `python` skill provides to the Kotlin scripts, and one of bash as a process,
// neither of them through `agency`, their result being what they printed, and the value of the last line of Python,
// or the exit code of bash. The `timeout` of an intent cancels its script.
//
// An inference expressing text, and no intent, answers with it: the text is the output of the cogitation, which rests.
// A cogitation rests once its last enunciation rests it, see `Enunciation.rests`: the actant tells nothing of it,
// as self also enunciates the prompt of an invoked cogitation, and the outcomes of the ones it invoked.
// What an intent enunciates through `agency` is enunciated by self after the intent, perceived by the cognizer, as the cogitation is unfolded further,
// unless the intent rests, see `Agency.rest`: then it is the output of the cogitation, perceived by its invoker instead, and never what an earlier intent enunciated.
// A text or data enunciated not perceived, see `Phenomenon.Text.perceived`, is perceived only as its markup, its content read by the path of its name, see `Agency.readText`.
// The value of the script, unless `Unit`, `null` or a function, is enunciated the same way, as the last of what the intent enunciates, see `Agency`.
// The result of the intent is enunciated by the computer, responding to the intent:
// where its edits were applied, what Python printed, or the impediment describing its failure, if it failed.
// An intent which impedes, see `Agency.impede`, never rests, the cognizer perceiving the reason among what it enunciated.
// The content of the texts and data of the cogitation is kept apart, by its ref, see `Contents`:
// the content of what an intent created arrives along its result, to be kept with the rest.
// The cogitations it invoked are unfolded by the host, each one from its prompt, the current one awaiting their outcomes,
// enunciated in it after the response to the intent, once all of them rest, in the order they were invoked,
// each headed by the name of its invocation, the cognizer inferring again, so that it decides what follows from them.
// The cogitation rests, until another interaction progresses it, when the intent is not responded:
// when it rests, see `Agency.rest`, having enunciated output, its value included, invoking nothing, using no skill, and neither failing nor impeding,
// while an intent resting with nothing enunciated is responded with a text telling so.
// An intent resting which invokes rests its cogitation once all of them rest, none of them impeded, without inferring again,
// their outcomes following its output, each named by the path of its invocation, see the host.
// An intent with an empty result, enunciating and invoking nothing, is responded with a text telling that nothing of it is perceived,
// e.g. what it printed, instead of resting the cogitation with no output.
// Each response ends with what the cogitation spent so far, its inferences and their tokens,
// and, once a fifth or less is left of what its host limits, what its whole tree may still spend, see `Allowance`,
// so that the cognizer weighs further steps against what it already knows, and secures its result in time.
// A refused inference is followed by inferring once more, as a refusal might be a false positive of a filter of the provider,
// e.g. by a fallback model of the cognizer, see `ClaudeInference`: the refused inference stays in the cogitation,
// so that what it spent is counted, and the cognizer knows it was refused, while what it expressed is discarded.
// An inference cut short by the limit of its output, or expressing neither an intent, nor a text to answer with,
// is responded by the computer with an impediment, its intent never executed, as it might be cut short, so that the cognizer expresses it again.
// The third one in a row rests the cogitation with the impediment enunciated by self instead, perceived by its invoker,
// and so does at once what the cognizer cannot correct: an inference exceeding the context window, or refused once more.
// A tool call which could not be executed, e.g. of another tool, or without a script, is responded by the computer
// with the impediment the cognizer perceived in it, so that the cognizer can express its intent again,
// rather than the text along the call ending the cogitation as its answer.
import com.xemantic.annie.harness.cognizer.Cognizer
import kotlin.time.Clock

/**
 * Unfolds the cogitation of the [metacognition] by a single step, see [Cogitation]:
 * an inference of the [cognizer], and the intent it expresses, executed by the [executor],
 * the content of the texts and data being kept by the [contents], the documents of the [skills] loaded by it,
 * telling what the whole tree may still spend, by the [allowance] its host gives, once little is left.
 * This source is the document of the harness skill, see `generateConstitution`, so that the cognizer can know how it is unfolded.
 */
internal suspend fun unfold(
    cognizer: Cognizer,
    executor: ScriptExecutor,
    metacognition: Metacognition,
    contents: Contents,
    skills: List<Skill>,
    allowance: () -> Allowance
): Cogitation {
    val cogitation = metacognition.cogitation()
    val computer = Actant(type = Actant.Type.COMPUTER, name = "user's computer")
    val nothingPerceived = contents.text(
        "The intent evaluated to nothing, and enunciated nothing, so that nothing of it is perceived, " +
                "e.g. what it printed: evaluate to what you need to know, or enunciate your answer.",
        "text/plain"
    )
    val nothingEnunciated = contents.text(
        "The intent rests, but nothing is enunciated, so that the cogitation does not rest: enunciate your answer, then call `agency.rest()`.",
        "text/plain"
    )
    fun spent(cogitation: Cogitation): Phenomenon.Text {
        val inferences = cogitation.enunciations.mapNotNull { it.inference }
        val allowance = allowance()
        val tokensLeft = allowance.tokensLeft
        val timeLeft = allowance.timeLeft
        val left = listOfNotNull(
            tokensLeft?.let { "$it of ${allowance.tokens} token(s)" },
            timeLeft?.let { "${it.inWholeMinutes} of ${allowance.time?.inWholeMinutes} min" }
        )
        val little = (tokensLeft != null && tokensLeft * 5 <= allowance.tokens!!)
                || (timeLeft != null && timeLeft * 5 <= allowance.time!!)
        return contents.text(
            "Spent by this cogitation so far: ${inferences.size} inference(s), ${inferences.sumOf { it.total }} token(s)." +
                    // told only once little is left: a model told a large allowance at every step spends more of it
                    (if (!little) "" else " Left to the whole tree of cogitations: ${left.joinToString(", ")}." +
                            " A fifth or less of what you may spend is left: " +
                            "secure the result the task asks for before anything else, e.g. by saving or committing it."),
            "text/plain"
        )
    }
    val firstInferred: Cogitation = infer(cognizer, cogitation)
    val inferred: Cogitation = if (firstInferred.refused) infer(cognizer, firstInferred.discardingRefused()) else firstInferred
    val phenomena: List<Phenomenon> = inferred.enunciations.last().phenomena
    val inference: Inference? = inferred.enunciations.last().inference
    val intent = phenomena.filterIsInstance<Phenomenon.Intent>().lastOrNull()
    val stop = inference?.stop
    // the inferences which the cognizer was told to express again, in a row, each responded by the computer, see below
    val recovered = cogitation.enunciations.reversed().filter { it.actant.type == Actant.Type.COMPUTER }.takeWhile { response ->
        (response.phenomena.firstOrNull() as? Phenomenon.Impediment)?.reason?.endsWith(EXPRESS_AGAIN) == true
    }.size
    // what the cognizer can correct itself is responded by the computer, so that it infers again, the intent cut short never executed,
    // unless it did so twice in a row already: then the cogitation rests with the impediment, like for what it cannot correct
    fun impeded(reason: String, recoverable: Boolean = false) = if (recoverable && recovered < 2) inferred + Enunciation(
        actant = computer,
        respondsTo = intent?.id,
        phenomena = listOf(Phenomenon.Impediment("$reason$EXPRESS_AGAIN"), spent(inferred))
    // what it expressed of its answer rests the cogitation too, followed by the impediment
    ) else inferred.discardingRefused().resting() + Enunciation(
        actant = Actant.SELF,
        phenomena = listOf(Phenomenon.Impediment(reason)),
        rests = true
    )
    return if (stop != null && stop.kind != Inference.Stop.Kind.COMPLETED) {
        impeded(
            "Inference not completed, stopped by ${stop.reason}${stop.category?.let { " ($it)" } ?: ""}",
            // cut by the limit of its output, while a context window exceeded only grows, and a refusal was already inferred again
            recoverable = stop.kind == Inference.Stop.Kind.TRUNCATED && stop.reason != "model_context_window_exceeded"
        )
    } else if (intent == null) {
        val callImpeded = phenomena.filterIsInstance<Phenomenon.Impediment>()
        if (callImpeded.isNotEmpty()) {
            // a tool call which could not be executed is responded by the computer, so that the cognizer expresses it again
            inferred + Enunciation(
                actant = computer,
                phenomena = callImpeded + spent(inferred)
            )
        } else if (phenomena.any { it is Text }) {
            // the text of an inference expressing no intent is the answer, resting the cogitation
            inferred.resting()
        } else {
            impeded("Neither an intent nor an answer expressed", recoverable = true)
        }
    } else {
        val initiated = Clock.System.now()
        (val executedResult = result, val output, val invoked, val created = contents, val requested = skills, val restAsked = rests) = executor.execute(
            intent,
            object : Metacognition by metacognition { override suspend fun cogitation() = inferred },
            cogitation.usedSkills.toSet(),
            cogitation.skills,
            cogitation.constitution,
            cogitation.repl
        )
        val executed = Clock.System.now()
        contents.keepAll(created)
        // the skills the intent used, responded with their documents, see Agency.use,
        // each preceded by the ones it uses, not used yet, see Skill.uses
        val used = mutableListOf<String>()
        val documents = requested.distinct().flatMap { name ->
            val skill = skills.find { it.name == name }
            when {
                name !in cogitation.skills || skill == null -> listOf(Phenomenon.Impediment(
                    "No skill $name can be used by this cogitation, only: ${cogitation.skills.joinToString().ifEmpty { "none" }}"
                ))
                name in cogitation.usedSkills -> listOf(contents.text("The skill $name is already used.", "text/plain"))
                else -> skills.using(listOf(name)).filter { it !in cogitation.usedSkills && it !in used }.mapNotNull { using ->
                    skills.find { it.name == using }?.let { contents.skill(using, it.document).also { used += using } }
                }
            }
        }
        val result = executedResult + documents
        val failed = result.any { it is Impediment }
        // resting once the cogitations it invoked rest is up to the host, see Agency.rest
        val resting = restAsked && requested.isEmpty() && !failed
        val rests = resting && output.isNotEmpty() && invoked.isEmpty()
        val restingUnheard = restAsked && output.isEmpty() && invoked.isEmpty() && !failed
        val enunciated = if (output.isEmpty()) inferred else inferred + Enunciation(
            actant = Actant.SELF,
            initiated = initiated,
            finalized = executed,
            phenomena = output,
            rests = resting
        )
        val unfolded = if (rests) {
            enunciated
        } else {
            enunciated + Enunciation(
                actant = computer,
                initiated = initiated,
                finalized = executed,
                respondsTo = intent.id,
                phenomena = (if (restingUnheard) result + nothingEnunciated else result.ifEmpty {
                    if (invoked.isEmpty() && output.isEmpty()) listOf(nothingPerceived) else emptyList()
                }) + spent(inferred)
            )
        }
        unfolded.copy(usedSkills = unfolded.usedSkills + used)
    }
}

/** Ends the impediment of an inference the cognizer is told to express again, see [unfold]. */
private const val EXPRESS_AGAIN = ": nothing of it was executed, express it again, in shorter steps, e.g. an intent writing a long file in parts."

/** The [cogitation] followed by the enunciation of self expressing what the [cognizer] inferred from it, under its constitution. */
private suspend fun infer(cognizer: Cognizer, cogitation: Cogitation): Cogitation {
    val initiated = Clock.System.now()
    (val phenomena, val inference) = cognizer.cognize(cogitation)
    return cogitation + Enunciation(
        actant = Actant.SELF,
        initiated = initiated,
        finalized = Clock.System.now(),
        phenomena = phenomena,
        inference = inference?.copy(constitution = cogitation.constitution.id)
    )
}

/** This cogitation, its last enunciation resting it, see [Enunciation.rests]. */
private fun Cogitation.resting(): Cogitation = copy(enunciations = enunciations.dropLast(1) + enunciations.last().copy(rests = true))

/** Whether the last inference of this cogitation was refused. */
private val Cogitation.refused: Boolean get() = enunciations.last().inference?.stop?.kind == Inference.Stop.Kind.REFUSED

/** This cogitation keeping its refused last inference, for what it spent, and discarding what it expressed, being cut short. */
private fun Cogitation.discardingRefused(): Cogitation = if (!refused) this else copy(
    enunciations = enunciations.dropLast(1) + enunciations.last().copy(phenomena = emptyList())
)
