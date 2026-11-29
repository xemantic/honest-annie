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

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// The implementation of the nodes of JSON declared in Json.kt, kept out of the constitutions.

actual val JsonElement.node: Node get() = JsonNode(this)

actual fun parseJson(text: String): Node = Json.parseToJsonElement(text).node

actual fun parseJsonLines(text: String): List<Node> = text.lines().mapIndexedNotNull { index, line ->
    if (line.isBlank()) null else try {
        parseJson(line)
    } catch (e: SerializationException) {
        throw IllegalArgumentException("Malformed JSON of line ${index + 1}: ${e.message}", e)
    }
}

/** The [Node] of the [element]. */
private class JsonNode(private val element: JsonElement) : Node {

    override fun get(key: String): Node = when (element) {
        is JsonObject -> element[key]?.node ?: throw NoSuchElementException(
            "No key \"$key\" in JSON object of keys: ${element.keys.joinToString()}"
        )
        else -> error("Key \"$key\" of JSON ${kind()}, not object")
    }

    override fun getOrNull(key: String): Node? = when (element) {
        is JsonObject -> element[key]?.takeUnless { it is JsonNull }?.node
        else -> error("Key \"$key\" of JSON ${kind()}, not object")
    }

    override fun get(index: Int): Node = when (element) {
        is JsonArray -> element.getOrNull(index)?.node ?: throw IndexOutOfBoundsException(
            "No index $index in JSON array of size ${element.size}"
        )
        else -> error("Index $index of JSON ${kind()}, not array")
    }

    override val keys: Set<String> get() = (element as? JsonObject)?.keys ?: error("Keys of JSON ${kind()}, not object")

    override val list: List<Node> get() = listOrNull ?: error("List of JSON ${kind()}, not array")

    override val listOrNull: List<Node>? get() = (element as? JsonArray)?.map { it.node }

    override val string: String get() = primitive("String").content

    override val int: Int get() = primitive("Int").intOrNull ?: error("Int of JSON $element")

    override val long: Long get() = primitive("Long").longOrNull ?: error("Long of JSON $element")

    override val double: Double get() = primitive("Double").doubleOrNull ?: error("Double of JSON $element")

    override val boolean: Boolean get() = primitive("Boolean").toBoolean() ?: error("Boolean of JSON $element")

    override val contentOrNull: String? get() = (element as? JsonPrimitive)?.contentOrNull

    override val intOrNull: Int? get() = (element as? JsonPrimitive)?.intOrNull

    override val longOrNull: Long? get() = (element as? JsonPrimitive)?.longOrNull

    override val doubleOrNull: Double? get() = (element as? JsonPrimitive)?.doubleOrNull

    override val booleanOrNull: Boolean? get() = (element as? JsonPrimitive)?.toBoolean()

    override fun toString(): String = element.toString()

    override fun equals(other: Any?): Boolean = other is JsonNode && element == other.element

    override fun hashCode(): Int = element.hashCode()

    private fun JsonPrimitive.toBoolean(): Boolean? = booleanOrNull ?: if (isString) null else when (content) {
        "1" -> true
        "0" -> false
        else -> null
    }

    private fun primitive(type: String): JsonPrimitive = when (element) {
        is JsonNull -> error("$type of JSON null")
        is JsonPrimitive -> element
        else -> error("$type of JSON ${kind()}, not primitive: ${element.toString().take(200)}")
    }

    private fun kind(): String = when (element) {
        is JsonObject -> "object"
        is JsonArray -> "array"
        is JsonNull -> "null"
        is JsonPrimitive -> "primitive"
    }

}
