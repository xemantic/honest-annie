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

package com.xemantic.annie.web

import com.xemantic.kotlin.js.dom.NodeBuilder
import com.xemantic.kotlin.js.dom.html.div
import com.xemantic.kotlin.js.dom.html.pre
import com.xemantic.markanywhere.SemanticEvent
import com.xemantic.markanywhere.js.appendSemanticEvents
import com.xemantic.markanywhere.parse.parse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Renders the [text] according to its [contentType]: `text/markdown` as HTML, see [markdown], and any other as it is written.
 * @param scope the rendering of Markdown is launched in
 */
fun NodeBuilder<*>.content(text: String, contentType: String, scope: CoroutineScope) {
    when (contentType) {
        "text/markdown" -> markdown(text, scope)
        else -> pre { +text }
    }
}

/** Renders the [text] of Markdown as HTML, [harmless], as most of the Markdown of a cogitation was written by a cognizer, or read from the web. */
fun NodeBuilder<*>.markdown(text: String, scope: CoroutineScope) {
    div("markdown") {
        scope.launch {
            node.appendSemanticEvents(flowOf(text).parse().harmless())
        }
    }
}

/**
 * These events without what would act in the page rendering them, as Markdown carries any HTML:
 * the elements running scripts, embedding documents, styling the page or submitting forms, with everything inside them,
 * the attributes handling events, or styling, and the URLs of other schemes than the ones of links, e.g. `javascript:`.
 */
fun Flow<SemanticEvent>.harmless(): Flow<SemanticEvent> = flow {
    var dropped = 0 // how deep inside a dropped element the events are
    collect { event ->
        when (event) {
            is Mark -> when {
                dropped > 0 || event.name.lowercase() in ACTING_ELEMENTS -> dropped++
                else -> emit(event.copy(attributes = event.attributes.filter { (name, value) -> isHarmless(name, value) }))
            }
            is Unmark -> if (dropped > 0) dropped-- else emit(event)
            is Text -> if (dropped == 0) emit(event)
        }
    }
}

private val ACTING_ELEMENTS = setOf(
    "script", "style", "link", "meta", "base",
    "iframe", "frame", "frameset", "object", "embed",
    "form", "input", "button", "select", "textarea",
    // their own elements and attributes run scripts too, e.g. animate
    "svg", "math"
)

private val URL_ATTRIBUTES = setOf("href", "src", "cite", "poster")

private val URL_SCHEMES = setOf("http", "https", "mailto")

private val SCHEME = Regex("^([a-z][a-z0-9+.-]*):")

private fun isHarmless(name: String, value: String): Boolean {
    val attribute = name.lowercase()
    return when {
        attribute.startsWith("on") || attribute == "style" || attribute == "srcdoc" || attribute == "srcset" -> false
        attribute in URL_ATTRIBUTES -> {
            // the browsers ignore whitespace and control characters in a scheme
            val url = value.filterNot { it.isWhitespace() || it.isISOControl() }.lowercase()
            val scheme = SCHEME.find(url)?.groupValues?.get(1)
            scheme == null || scheme in URL_SCHEMES
        }
        else -> true
    }
}
