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

import kotlinx.serialization.json.JsonElement

/**
 * A node of data of an unknown shape, e.g. of JSON, navigated as in JavaScript or Python,
 * e.g. `gene["Transcript"][0]["Translation"]["id"].string`.
 * Each accessor fails on a node of another kind, or on an absent key or index, telling what there is instead.
 * Its `toString` is its JSON, so that it is equal to a node of the same JSON.
 */
interface Node {
    /** @throws NoSuchElementException if the [key] is absent, naming the keys present */
    operator fun get(key: String): Node
    /** `null` when the [key] is absent, or its value is `null`. */
    fun getOrNull(key: String): Node?
    /** @throws IndexOutOfBoundsException if the [index] is out of bounds, naming the size */
    operator fun get(index: Int): Node
    val keys: Set<String>
    val list: List<Node>
    /** The elements of this array, `null` when it is not one, e.g. `content.listOrNull?.map { it["text"].string } ?: listOf(content.string)`. */
    val listOrNull: List<Node>?
    /** The content of a string, or of a number or boolean, as written. */
    val string: String
    val int: Int
    val long: Long
    val double: Double
    /** Also `1` or `0`, as some APIs encode booleans, e.g. `is_canonical` of Ensembl. */
    val boolean: Boolean
    /*
     * The same values, `null` for `null`, or for a node of another kind, e.g. an object, or text not being a number,
     * e.g. `transcript.getOrNull("phase")?.intOrNull ?: 0`.
     */
    val contentOrNull: String?
    val intOrNull: Int?
    val longOrNull: Long?
    val doubleOrNull: Double?
    val booleanOrNull: Boolean?
}

/** The node of this JSON, e.g. received by `http.get(url).body<JsonElement>().node`. */
expect val JsonElement.node: Node

/** The node of this JSON text, e.g. `parseJson(Path("item.json").readText())`. */
expect fun parseJson(text: String): Node

/** The nodes of these JSON Lines, e.g. of a log, skipping blank lines, failing on a malformed one, naming its number. */
expect fun parseJsonLines(text: String): List<Node>
