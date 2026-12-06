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

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.viewmodel.CogitationViewModel
import com.xemantic.kotlin.js.dom.NodeBuilder
import com.xemantic.kotlin.js.dom.html.*
import com.xemantic.kotlin.js.dom.invoke
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/** Builds the view of the state of the [viewModel], rebuilt whenever it changes. */
fun NodeBuilder<*>.cogitationView(viewModel: CogitationViewModel) {
    div("cogitation") {
        viewModel.state.onEach { state ->
            node {
                when (state) {
                    is Loading -> p { +"Loading…" }
                    is Absent -> p { +"No cogitation is recorded yet." }
                    is Loaded -> cogitation(state.id, state.cogitation, viewModel.scope)
                    is Failed -> p("error") { +state.reason }
                }
            }
        }.launchIn(viewModel.scope)
    }
}

private fun NodeBuilder<*>.cogitation(id: String, cogitation: Cogitation, scope: CoroutineScope) {
    h1 { +"Cogitation $id" }
    p {
        +"model ${cogitation.constitution.model}, depth ${cogitation.depth}, "
        +"computer ${cogitation.computer.type}, REPL ${cogitation.repl}, ${cogitation.enunciations.size} enunciations"
    }
    details("constitution") {
        summary { +"constitution ${cogitation.constitution.id}" }
        content(cogitation.constitution.text, "text/markdown", scope)
    }
    cogitation.enunciations.forEachIndexed { index, enunciation ->
        enunciation(index + 1, enunciation)
    }
}

private fun NodeBuilder<*>.enunciation(number: Int, enunciation: Enunciation) {
    section("enunciation") {
        h2 { +"#$number ${enunciation.actant.name}" }
        p {
            +"${enunciation.initiated}, ${enunciation.duration}"
            enunciation.inference?.let { +", ${it.model}, ${it.total} tokens" }
        }
        ul {
            enunciation.phenomena.forEach { phenomenon ->
                li { phenomenon(phenomenon) }
            }
        }
    }
}

// the content of the texts, data, monologues and skills is not served yet, only what the cogitation itself carries:
// once it is, a text is rendered by content, according to its content type
private fun NodeBuilder<*>.phenomenon(phenomenon: Phenomenon) {
    when (phenomenon) {
        is Intent -> {
            +"intent in ${phenomenon.language.name.lowercase()}, ${phenomenon.edits.size} edits"
            pre { code { +phenomenon.script } }
        }
        is Text -> +"text of ${phenomenon.contentType}, ${phenomenon.length} characters, ${phenomenon.lines} lines"
        is Skill -> +"skill ${phenomenon.name}"
        is Data -> +"data of ${phenomenon.contentType}, ${phenomenon.size} bytes"
        is Impediment -> +"impediment: ${phenomenon.reason}"
        is Monologue -> +"monologue, ${phenomenon.length} characters, ${phenomenon.lines} lines"
    }
}
