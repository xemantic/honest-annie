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

package com.xemantic.annie.harness.host

import com.xemantic.annie.harness.content
import com.xemantic.annie.harness.testContents
import com.xemantic.annie.harness.answer
import com.xemantic.annie.harness.text
import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Perceiver
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.computer.local.LocalComputerProvider
import com.xemantic.annie.harness.cognizer.Cognized
import com.xemantic.annie.harness.cognizer.Cognizer
import com.xemantic.kotlin.test.assert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

/** The harness unfolding cogitations on the computers of the host, each one an executor process, see [LocalComputerProvider]. */
class LocalComputersTest {

    private val computers = LocalComputerProvider()

    @AfterTest
    fun closeComputers() {
        computers.close()
    }

    private fun test(block: suspend () -> Unit) = runBlocking(Dispatchers.IO) { withTimeout(5.minutes) { block() } }

    @Test
    fun `should unfold a tree of cogitations whose intents execute on a computer of an executor process`() = test {
        // given
        val cognizer = Cognizer { (val enunciations, val depth) ->
            val prompt = enunciations.first().phenomena.single() as Phenomenon.Text
            Cognized(listOf(
                when {
                    depth > 0 -> text("echo: ${prompt.content}")
                    enunciations.size == 1 -> Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\")")
                    // the task, the intent invoking, the response to the intent, and the one to the invocation
                    enunciations.size == 4 -> Phenomenon.Intent(
                        script = "agency.enunciate(\"got: \" + metacognition.readText(metacognition.cogitation().enunciations[3].phenomena.single()), perceivedBy = Perceiver.NONE, name = \"answer\")"
                    )
                    // answering, so that the cogitation rests, rather than inferring again and again
                    else -> text("unexpected: ${enunciations.last().phenomena}")
                }
            ))
        }

        // when
        val output = HarnessHost(cognizer, computers = computers, contents = testContents).cognize(Cogitation(
            constitution = Constitution("", "test-model"),
            enunciations = listOf(Enunciation(
                actant = Actant(type = Actant.Type.HUMAN, name = "user"),
                phenomena = listOf(text("test"))
            )),
            // its script reads the outcome
            skills = listOf("metacognition"),
            usedSkills = listOf("metacognition")
        ))

        // then
        assert(output.phenomena == listOf(answer("got: echo: sub")))
    }
}
