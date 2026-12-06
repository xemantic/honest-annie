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

package com.xemantic.annie.computer.local

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.Computer
import com.xemantic.annie.InMemoryContents
import com.xemantic.annie.IntentContext
import com.xemantic.annie.Phenomenon
import com.xemantic.kotlin.test.assert
import com.xemantic.kotlin.test.have
import com.xemantic.kotlin.test.should
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

class InProcessComputerProviderTest {

    private val contents = InMemoryContents()

    private val context = IntentContext(Cogitation(constitution = Constitution("kept", "", "test-model"), enunciations = emptyList(), depth = 2, usedSkills = listOf("metacognition")), ancestorCogitations = emptyList(), contents = contents)

    @Test
    fun `should execute intents in the process of the host, the declarations of each REPL apart`() = runTest(timeout = 5.minutes) {
        // given
        val computer = InProcessComputerProvider().start(Computer())
        val repl = computer.openRepl()
        val other = computer.openRepl()

        // when
        val inHost = repl.execute(Phenomenon.Intent(script = "val answer = ProcessHandle.current().pid()\nanswer"), context).output
        val apart = other.execute(Phenomenon.Intent(script = "answer"), context).result
        computer.close()

        // then
        assert(inHost == listOf(text("${ProcessHandle.current().pid()}")))
        assert(apart.single() is Impediment)
    }

    @Test
    fun `should return the cogitations an intent invoked, and what it perceived as its output`() = runTest(timeout = 5.minutes) {
        // given
        val repl = InProcessComputerProvider().start(Computer()).openRepl()

        // when
        val executed = repl.execute(
            Phenomenon.Intent(script = $$"agency.perceive(\"depth ${metacognition.cogitation().depth}\")\nagency.invoke(\"sub\", \"sub\")"),
            context
        )

        // then
        executed should {
            have(invoked.single().prompt == "sub")
            have(result.isEmpty())
            have(output == listOf(text("depth 2")))
        }
    }

}
