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

import kotlin.coroutines.CoroutineContext

/**
 * Told the JSON a [Cognizer] exchanges with the API of its model, when given in the context of the coroutine cognizing,
 * e.g. by `withContext(exchanges) { cognizer.cognize(cogitation) }`, so that it reaches the cognizer through any cognizer wrapping it, see [limited],
 * and tells apart the cogitations a single cognizer infers concurrently.
 * A request is told before it is sent, so that the one of a failing, or never answered, inference is told too.
 */
fun interface Exchanges : CoroutineContext.Element {

    /**
     * Tells the [json] of the body of a request about to be sent.
     *
     * @return told the JSON of the body of the response to this very request, as it was received, the one of an error included.
     */
    suspend fun request(json: String): suspend (json: String) -> Unit

    override val key: CoroutineContext.Key<*> get() = Key

    companion object Key : CoroutineContext.Key<Exchanges>

}
