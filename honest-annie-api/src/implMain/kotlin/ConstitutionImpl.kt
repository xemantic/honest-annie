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

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

// The implementation of the id of a constitution declared in Agency.kt, kept out of the constitutions.

// of an array of JSON, so that no value spills into another one, e.g. the text into the model
actual val Constitution.id: String get() = sha256(
    JsonArray(listOf(text, model, alters, reason).map(::JsonPrimitive)).toString().encodeToByteArray()
).toHexString()

private val hasher = CryptographyProvider.Default.get(SHA256).hasher()

internal fun sha256(content: ByteArray): ByteArray = hasher.hashBlocking(content)
