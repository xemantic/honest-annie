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
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Perceiving the current cogitation, its ancestors, and the content of their phenomena, provided to scripts as `metacognition` by the `metacognition` skill. */
interface Metacognition {
    /** current */
    suspend fun cogitation(): Cogitation
    /** The path from the root, or from an `independent` one, see [Agency.invoke], to the parent, empty for the root */
    suspend fun ancestorCogitations(): List<Cogitation>
    /**
     * The constitutions the host keeps, meant for the [model], or for any when `null`, in the order they were created:
     * the original ones, and every one altering another, see [Constitution.alters], also of earlier trees of cogitations.
     */
    suspend fun constitutions(model: String? = null): List<Constitution>
    /**
     * The content of the [phenomenon] as text: of a [Phenomenon.Text], a [Phenomenon.Monologue], or a [Phenomenon.Skill], or of [Phenomenon.Data] of UTF-8 text, e.g. JSON,
     * the script of an [Phenomenon.Intent], the reason of an [Phenomenon.Impediment],
     * e.g. `metacognition.readText(metacognition.cogitation().enunciations[3].phenomena[0])`.
     * @return the [lines], each range of line numbers, in their order, as in the text, unnumbered, the whole text when no [lines] is given
     */
    suspend fun readText(phenomenon: Phenomenon, vararg lines: IntRange): String
    /** The content of the [phenomenon] as bytes, e.g. of an image to save to a file, a text being encoded in UTF-8. */
    suspend fun readBytes(phenomenon: Phenomenon): ByteArray
}

/**
 * Cognitive process instance
 * @property depth how deep this cogitation is in its recursive tree: 0
 * @property computer the computer its intents execute on
 * @property repl the REPL of the [computer] its intents execute in, keeping their declarations, `default` the first one of each computer,
 * shared with the cogitations it invokes, unless they run in another one, see [Agency.invoke].
 * @property skills the names of the skills it can use, see [Agency.use], given by its invoker, see [Agency.invoke].
 * @property usedSkills the names of the skills it uses, in their order, provided to its scripts.
 */
@Serializable
data class Cogitation(
    val constitution: Constitution,
    val enunciations: List<Enunciation>,
    val depth: Int = 0,
    val computer: Computer = Computer(),
    val repl: String = "default",
    val skills: List<String> = emptyList(),
    val usedSkills: List<String> = emptyList()
)

/**
 * @property initiated the moment the expression of this enunciation started, e.g. the inference request.
 * @property finalized the moment the expression was completed; equal to [initiated] for instantaneous ones.
 * @property respondsTo the id of the [Phenomenon.Intent] this enunciation responds to,
 * or of the cogitation invoked, see [Agency.invoke], when this enunciation is its outcome.
 * @property id unique within its cogitation, the [responseId] of what it responds to,
 * so that enunciating the same response again is recognized as such.
 * @property invocation the name of the invocation this enunciation is the outcome of, see [Agency.invoke], `null` when it is none.
 * @property rests whether it rests its cogitation, its phenomena being perceived by the cogitation which invoked it.
 * @property inference the inference expressing this enunciation, `null` when it was not inferred.
 * Never perceived by the cognizer, so that the rendering of past turns never changes.
 */
@Serializable
data class Enunciation(
    val actant: Actant,
    val initiated: Instant = Clock.System.now(),
    val finalized: Instant = initiated,
    val respondsTo: String? = null,
    val id: String = respondsTo?.let(::responseId) ?: randomId(),
    val phenomena: List<Phenomenon>,
    val invocation: String? = null,
    val rests: Boolean = false,
    val inference: Inference? = null
) {
    init {
        require(finalized >= initiated) {
            "Enunciation finalized ($finalized) before initiated ($initiated)"
        }
    }
    val duration: Duration get() = finalized - initiated
    /** Whether this is the outcome of a cogitation invoked by this one, its output, enunciated by [Actant.SELF] responding to the invocation. */
    val isOutcome: Boolean get() = actant == Actant.SELF && respondsTo != null
}

/** Id of the enunciation responding to the request with [requestId], the same however many times it is enunciated. */
fun responseId(requestId: String): String = "response-to-$requestId"

/**
 * The content of phenomena with `ref` can be retrieved through [Metacognition.readText] and [Metacognition.readBytes],
 * and the one of a named text or data of the outcome of an invocation through [Agency.readText] and [Agency.readBytes]
 */
@Serializable
sealed interface Phenomenon {
    /**
     * A request to learn about [Computer] state or to alter it, by editing files and executing scripts in REPL.
     * A computer connected to the internet becomes a window for perceiving the state of affairs in the world and alter it.
     */
    @Serializable
    data class Intent(
        val repl: String? = null,
        val edits: List<Edit> = emptyList(),
        val language: Language = Language.KOTLIN,
        val script: String,
        val timeout: Duration? = null,
        val id: String = randomId()
    ) : Phenomenon {
        enum class Language { KOTLIN, BASH, PYTHON }
    }
    /**
     * @property perceivedBy other than [Perceiver.SELF] when only its markup is perceived, its [name], [length] and [lines], its content read by [Agency.readText]
     * @property name given when enunciated, see [Agency.enunciate]
     */
    @Serializable
    data class Text(
        val ref: String,
        val length: Int,
        val lines: Int,
        val contentType: String = "text/markdown",
        val perceivedBy: Perceiver = Perceiver.SELF,
        val name: String? = null
    ) : Phenomenon
    /** The document of the skill of the [name], perceived once it is used, see [Agency.use], or before the prompt of a cogitation invoked using it */
    @Serializable
    data class Skill(val name: String, val ref: String) : Phenomenon
    /** e.g. image, PDF, etc., [perceivedBy] and [name]d like a [Text] */
    @Serializable
    data class Data(val ref: String, val size: Long, val contentType: String, val perceivedBy: Perceiver = Perceiver.SELF, val name: String? = null) : Phenomenon
    /** What impeded an intent, as the [reason] for it, see [Agency.impede]. */
    @Serializable
    data class Impediment(val reason: String) : Phenomenon
    /** Your reasoning trace */
    @Serializable
    data class Monologue(
        val ref: String,
        val length: Int,
        val lines: Int,
        val id: String = randomId()
    ) : Phenomenon
}

/**
 * A change of the file at the [path], the record of an edit of an intent, see [Phenomenon.Intent.edits]:
 * an edit created in a script changes no file.
 * @param old the text replaced by the [new] one, its only occurrence, or each one when [all], the [new] text being the whole file without it.
 */
@Serializable
data class Edit(val path: String, val new: String, val old: String? = null, val all: Boolean = false)
@Serializable
data class Actant(val type: Type, val name: String, val spec: String? = null) {
    enum class Type { SELF, OTHER_AI, HUMAN, COMPUTER, UNIDENTIFIED }
    companion object {
        /**
         * The actant of what is enunciated within the selfhood of the cognizer, rather than coming from the outside, never revealing its model:
         * what it expresses, the outcomes of the cogitations it invoked, and the prompt of an invoked cogitation, its first enunciation, see [Agency.invoke],
         * whose id is the one of the invoked cogitation, which its outcome responds to in the invoking one, see [Enunciation.respondsTo].
         */
        val SELF = Actant(type = Type.SELF, name = "self")
    }
}

/**
 * A single inference of a model, as reported by the provider serving it, the same for every provider.
 *
 * @property model the canonical id of the model which inferred, the same at every endpoint serving it.
 * @property provider who served the inference, e.g. `anthropic`, `bedrock`, `openai`, or the host of another OpenAI-compatible endpoint.
 * @property constitution the [Constitution.id] of the constitution it inferred under, the one of the agency of the intent it expressed, see [Agency.constitution].
 * @property tokens the numbers of tokens by their category, the categories being disjoint, so that each token is counted once, and summing up to the [total]:
 * `input` processed anew, neither read from a cache, nor written to it, and `output`, except the `reasoning`, always present,
 * the other categories only with tokens, e.g. `cacheRead`, `cacheWrite`, of a cache whose lifetime is not reported, `cacheWrite5m`, `cacheWrite1h`,
 * `reasoning`, the output of the monologue, when reported apart, or another one a provider reports.
 * @property stop why the inference stopped, `null` when not reported.
 */
@Serializable
data class Inference(
    val model: String,
    val provider: String,
    val constitution: String? = null,
    val tokens: Map<String, Long> = mapOf("input" to 0L, "output" to 0L),
    val stop: Stop? = null
) {
    val total: Long get() = tokens.values.sum()

    /**
     * Why the inference stopped, the same for every provider.
     *
     * @property reason as reported by the provider, e.g. `end_turn` of Claude, or `length` of Chat Completions.
     * @property category of a refusal, as reported by the provider, e.g. `cyber` of Claude, `null` when not reported.
     */
    @Serializable
    data class Stop(val kind: Kind, val reason: String, val category: String? = null) {
        enum class Kind {
            /** The model completed what it expressed. */
            COMPLETED,
            /** Cut short by a limit of tokens, of the output or of the context window. */
            TRUNCATED,
            /** Cut short by the model refusing to continue, or by a filter of the provider. */
            REFUSED,
            /** Stopped for any other reason, e.g. one introduced by a newer API. */
            OTHER
        }
    }
}

/**
 * A computer the intents of cogitations execute on, see [Cogitation.computer], identified by its [id],
 * of a [type] the host offers, e.g. one with a GPU, a new one being started for an invoked cogitation, see [Agency.invoke].
 * Each computer runs REPLs, sessions keeping the declarations of the intents executed in them, see [Cogitation.repl],
 * each name of a REPL naming a single one of the computer, the first one being `default`, see [Phenomenon.Intent.repl].
 */
@Serializable
data class Computer(
    val id: String = randomId(),
    val type: String = "default"
)

fun randomId(): String = Uuid.random().toString()
