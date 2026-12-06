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

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon

// Kept out of Harness.kt, so that they are not pasted into the document of the harness skill, see `generateConstitution`.

/** This cogitation followed by the [enunciation]. */
operator fun Cogitation.plus(enunciation: Enunciation): Cogitation = copy(
    enunciations = enunciations + enunciation
)

/**
 * The enunciations of this cogitation addressed to its invoker once it rests: the last ones resting it in a row, see [Enunciation.rests],
 * e.g. what the intent resting it enunciated and retained, or the text of the inference answering without an intent,
 * and never what an earlier intent perceived, perceived only by the cogitation itself.
 */
val Cogitation.outputEnunciations: List<Enunciation> get() {
    // from its last intent, so that what rested it before it was progressed again is no output of it
    val step = enunciations.drop(enunciations.indexOfLast { enunciation -> enunciation.phenomena.any { it is Intent } }.coerceAtLeast(0))
    val end = step.indexOfLast { it.rests }
    val start = step.take(end + 1).indexOfLast { !it.rests } + 1
    return step.subList(start, end + 1)
}

/**
 * The phenomena of the [outputEnunciations] of this cogitation, in their order, without the monologues, and an intent cut short,
 * as its invoker perceives them: whole, what was enunciated to it, and only as markup, what was retained, see [Phenomenon.Text.perceived].
 * They follow what the cogitation itself retained before, the last one of each name, unless retained by it again in the output,
 * so that the invoker reads it by the name, whichever intent retained it, and whether the cogitation rested by an intent or by a text.
 */
val Cogitation.output: List<Phenomenon> get() {
    val resting = outputEnunciations
    val answer = resting.flatMap { it.phenomena }.filter { it !is Monologue && it !is Intent }
    if (resting.isEmpty()) return answer
    val earlier = enunciations.takeWhile { it !== resting.first() }.filter { it.invocation == null }.flatMap { it.phenomena }
        .filter { it.retainedName != null && answer.none { again -> again.retainedName == it.retainedName } }
    return earlier.filterIndexed { index, phenomenon -> earlier.drop(index + 1).none { it.retainedName == phenomenon.retainedName } } + answer
}

/** The name of this text or data when it is retained, see `Agency.retain`, perceived only as its markup, `null` otherwise. */
private val Phenomenon.retainedName: String? get() = when (this) {
    is Text -> name.takeIf { !perceived }
    is Data -> name.takeIf { !perceived }
    else -> null
}
