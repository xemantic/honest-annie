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

package com.xemantic.annie.harness.cognizer

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Inference
import com.xemantic.annie.Phenomenon
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration

private val logger = KotlinLogging.logger {}

/**
 * The cognizer unfolding every cogitation, e.g. by inferring with a model through its API.
 * Hidden from intents, together with the specificity of its model, it cognizes
 * only through the harness, provided to it as `cognizer`, see [com.xemantic.annie.Cogitation].
 */
fun interface Cognizer {

    /** A single inference, see [Cognized]. */
    suspend fun cognize(cogitation: Cogitation): Cognized

}

/** No response came to an inference within its limit, in any of its attempts, see [limited]. */
class InferenceStalledException(message: String) : IllegalStateException(message)

/**
 * This cognizer, each of its inferences answering within the [limit], or cancelled and inferred again, [attempts] times in all,
 * failing with an [InferenceStalledException] once the last one stalls: an endpoint now and then accepts a request and never answers,
 * which would otherwise keep the cogitation, and every cogitation awaiting it, from ever resting.
 * The limit bounds the whole inference, its monologue included, as the response is not streamed.
 */
fun Cognizer.limited(limit: Duration, attempts: Int = 2): Cognizer = Cognizer { cogitation ->
    repeat(attempts) { attempt ->
        withTimeoutOrNull(limit) { cognize(cogitation) }?.let { return@Cognizer it }
        logger.warn { "No response to the inference within $limit, attempt ${attempt + 1} of $attempts" }
    }
    throw InferenceStalledException("No response to the inference within $limit, in any of $attempts attempts")
}

/**
 * @property phenomena of a single inference, in the order they were expressed,
 * e.g. a [Phenomenon.Monologue], followed by a [Phenomenon.Text], and a [Phenomenon.Intent].
 * @property inference expressing the [phenomena], `null` when nothing was inferred, e.g. by a scripted cognizer.
 */
data class Cognized(
    val phenomena: List<Phenomenon>,
    val inference: Inference? = null
)

/** How much effort a cognizer puts into its monologue and its response, mapped to what its model offers. */
enum class Effort { NONE, MINIMAL, LOW, MEDIUM, HIGH, XHIGH, MAX }

/** How much of its monologue a cognizer reveals, see [Phenomenon.Monologue]. */
enum class MonologueVisibility { HIDDEN, UPDATES, SUMMARY }
