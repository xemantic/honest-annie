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

package com.xemantic.annie.evals

import com.xemantic.annie.Phenomenon
import com.xemantic.annie.ref

/**
 * A check of how a recorded tree of cogitations unfolded, rather than of what it answered:
 * what it [find]s in the tree of a root cogitation, each finding telling where, none when the tree unfolded as the [description] expects.
 * A model being stochastic, a check is told as a rate over the runs of an eval, see [report], never as a failure of a single run.
 */
class Check(
    val name: String,
    val description: String,
    val find: (Recorded) -> List<String>
)

/** How long a text perceived whole is found as large, see [perceivedLargeText]. */
const val LARGE_TEXT_LENGTH: Int = 10_000

/**
 * The root rested by an intent which also retained: the root has no invoker whose scripts read what it retains,
 * so the intent likely took a note of what it retained for its answer, e.g. `Retained 10 instances`.
 */
val rootRestedRetaining = Check(
    name = "root-rested-retaining",
    description = "The intent resting the root retains nothing, as no script reads it"
) { root ->
    val enunciations = root.enunciations
    val last = enunciations.lastOrNull()?.takeIf { [_, enunciation] -> enunciation.rests && !enunciation.isExpressed }
    // what the earlier intents retained is referred by the resting one too
    val earlier = enunciations.dropLast(1).flatMap { it.value.phenomena }.filter { it.isRetained }
    val retained = last?.value?.phenomena.orEmpty().filter { it.isRetained && it !in earlier }
    if (last == null || retained.isEmpty()) emptyList() else listOf("${root.at(last.index)} retained ${retained.joinToString { it.name.orEmpty() }}")
}

/** A cogitation enunciated a text it also retained: its invoker perceives whole what its scripts were to read by the name. */
val enunciatedRetained = Check(
    name = "enunciated-retained",
    description = "No cogitation enunciates a text it also retained, perceived whole by its invoker"
) { root ->
    root.tree.flatMap { recorded ->
        recorded.enunciations.filter { it.value.rests }.flatMap { [number, enunciation] ->
            val retained = enunciation.phenomena.filter { it.isRetained }
            enunciation.phenomena.filterIsInstance<Phenomenon.Text>().filter { it.perceived }.mapNotNull { text ->
                retained.firstOrNull { it.ref == text.ref }?.let { "${recorded.at(number)} enunciated what it retained as ${it.name}" }
            }
        }
    }
}

/** A cogitation invoked in more than one of its intents, rather than all at once, the invoked ones unfolding one batch after another. */
val invokedInSeveralIntents = Check(
    name = "invoked-in-several-intents",
    description = "A cogitation invokes in a single intent, so that the invoked ones unfold concurrently"
) { root ->
    root.tree.mapNotNull { recorded ->
        // the intents followed by outcomes, before the next thing the cognizer expressed
        val invoking = recorded.enunciations.filter { [_, enunciation] -> enunciation.phenomena.any { it is Intent } }.filter { [number, _] ->
            recorded.enunciations.drop(number).takeWhile { !it.value.isExpressed }.any { it.value.isOutcome }
        }
        if (invoking.size < 2) null else "${recorded.at(invoking.first().index)} invoked in ${invoking.size} intents"
    }
}

/**
 * A cogitation which invokes perceived whole a text of more than [LARGE_TEXT_LENGTH] characters, after its task: data read by the cognizer
 * rather than by a script, or by the cogitations it invokes. A leaf is not found, as reading is what it is invoked for, e.g. a judge reading its items.
 */
val perceivedLargeText = Check(
    name = "perceived-large-text",
    description = "No cogitation which invokes perceives whole a text of more than $LARGE_TEXT_LENGTH characters after its task"
) { root ->
    root.tree.filter { it.invoked.isNotEmpty() }.flatMap { recorded ->
        // the first enunciation is the task, or the prompt, given whole
        recorded.enunciations.drop(1).filter { !it.value.isExpressed && !it.value.rests }.flatMap { [number, enunciation] ->
            enunciation.phenomena.filterIsInstance<Phenomenon.Text>().filter { it.perceived && it.length > LARGE_TEXT_LENGTH }
                .map { "${recorded.at(number)} perceived ${it.length} characters" }
        }
    }
}

/** An intent was impeded: it failed, timed out, was refused, or impeded itself, costing its cogitation a step. */
val intentImpeded = Check(
    name = "intent-impeded",
    description = "No intent is impeded, e.g. failing to compile"
) { root ->
    root.tree.flatMap { recorded ->
        // the impediment of a call which could not be executed is expressed too, and told again by the computer, counted once
        recorded.enunciations.filter { !it.value.isExpressed && !it.value.isOutcome }.flatMap { [number, enunciation] ->
            enunciation.phenomena.filterIsInstance<Phenomenon.Impediment>().map { "${recorded.at(number)} ${it.reason.lineSequence().first().take(120)}" }
        }
    }
}

/** The name of this text or data, `null` of any other phenomenon. */
val Phenomenon.name: String? get() = when (this) {
    is Text -> name
    is Data -> name
    else -> null
}

/** The checks applied to every eval, see [report]. */
val checks: List<Check> = listOf(rootRestedRetaining, enunciatedRetained, invokedInSeveralIntents, perceivedLargeText, intentImpeded)
