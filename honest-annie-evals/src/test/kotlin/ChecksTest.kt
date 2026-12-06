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

package com.xemantic.annie.evals

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.InMemoryContents
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.text
import com.xemantic.kotlin.test.assert
import kotlin.io.path.Path
import kotlin.test.Test

class ChecksTest {

    private val contents = InMemoryContents()

    private val computer = Actant(type = Actant.Type.COMPUTER, name = "user's computer")

    private fun text(text: String) = contents.text(text)

    private fun retained(text: String, name: String) = contents.text(text).copy(perceived = false, name = name)

    private fun intent(id: String) = Enunciation(actant = Actant.SELF, phenomena = listOf(Phenomenon.Intent(script = "…", id = id)))

    private fun perceived(vararg phenomena: Phenomenon) = Enunciation(actant = Actant.SELF, phenomena = phenomena.toList())

    private fun responded(id: String, vararg phenomena: Phenomenon) = Enunciation(actant = computer, respondsTo = id, phenomena = phenomena.toList())

    private fun rested(vararg phenomena: Phenomenon) = Enunciation(actant = Actant.SELF, phenomena = phenomena.toList(), rests = true)

    private fun outcome(name: String, vararg phenomena: Phenomenon) =
        Enunciation(actant = Actant.SELF, respondsTo = "invoked-$name", invocation = name, phenomena = phenomena.toList())

    /** The cogitation of the task followed by the [enunciations], as recorded in the directory of the [name], with the ones it [invoked]. */
    private fun recorded(vararg enunciations: Enunciation, name: String = "root", invoked: List<Recorded> = emptyList()) = Recorded(
        dir = Path(name),
        cogitation = Cogitation(
            constitution = Constitution("kept", "", "test-model"),
            enunciations = listOf(Enunciation(actant = Actant(type = Actant.Type.HUMAN, name = "user"), phenomena = listOf(text("task")))) + enunciations
        ),
        contents = contents,
        invoked = invoked
    )

    @Test
    fun `should find a root rested by an intent which retains`() {
        // given
        val noting = recorded(intent("i1"), rested(retained("a\nb", "found"), text("Retained 2 instances as found")))
        val answering = recorded(intent("i1"), rested(text("Answer: 7")))
        // retained by an earlier intent, referred by the resting one
        val referring = recorded(
            intent("i1"), perceived(retained("a\nb", "found")), responded("i1"),
            intent("i2"), rested(retained("a\nb", "found"), text("Answer: 7"))
        )
        val answeringWithText = recorded(Enunciation(actant = Actant.SELF, phenomena = listOf(text("Answer: 7")), rests = true))

        // when
        val findings = listOf(noting, answering, referring, answeringWithText).map { rootRestedRetaining.find(it) }

        // then
        assert(findings == listOf(listOf("root#003 retained found"), emptyList(), emptyList(), emptyList()))
    }

    @Test
    fun `should find a cogitation enunciating a text it also retained`() {
        // given
        val duplicating = recorded(intent("c1"), rested(retained("2\n3\n5", "list"), text("2\n3\n5")), name = "primes")
        val digesting = recorded(intent("c1"), rested(retained("1\n4\n9", "list"), text("Retained 3 numbers as list")), name = "squares")
        val root = recorded(intent("i1"), outcome("primes"), outcome("squares"), intent("i2"), rested(text("22")), invoked = listOf(duplicating, digesting))

        // when
        val findings = enunciatedRetained.find(root)

        // then
        assert(findings == listOf("primes#003 enunciated what it retained as list"))
    }

    @Test
    fun `should find a cogitation invoking in several intents`() {
        // given
        val batched = recorded(intent("i1"), outcome("a"), outcome("b"), intent("i2"), perceived(text("42")), responded("i2"), intent("i3"), rested(text("done")))
        val oneByOne = recorded(intent("i1"), outcome("a"), intent("i2"), outcome("b"), intent("i3"), rested(text("done")))

        // when
        val findings = listOf(batched, oneByOne).map { invokedInSeveralIntents.find(it) }

        // then
        assert(findings == listOf(emptyList(), listOf("root#002 invoked in 2 intents")))
    }

    @Test
    fun `should find a large text perceived whole by a cogitation which invokes but not one retained or enunciated or read by a leaf`() {
        // given
        val large = "a".repeat(LARGE_TEXT_LENGTH + 1)
        // a judge reading the items it was invoked for
        val judge = recorded(intent("c1"), perceived(text(large)), responded("c1"), intent("c2"), rested(text("done")), name = "judge")
        val reading = recorded(
            intent("i1"), perceived(text(large)), responded("i1"), intent("i2"), outcome("judge", text("done")), intent("i3"), rested(text("done")),
            invoked = listOf(judge)
        )
        val retaining = recorded(
            intent("i1"), perceived(retained(large, "records")), responded("i1"), intent("i2"), outcome("judge", text("done")), intent("i3"), rested(text(large)),
            invoked = listOf(judge)
        )

        // when
        val findings = listOf(reading, retaining, judge).map { perceivedLargeText.find(it) }

        // then
        assert(findings == listOf(listOf("root#003 perceived ${LARGE_TEXT_LENGTH + 1} characters"), emptyList(), emptyList()))
    }

    @Test
    fun `should find each impeded intent of the tree once`() {
        // given
        val failing = recorded(intent("c1"), responded("c1", Phenomenon.Impediment("error: Unresolved reference 'x'\nmore")), intent("c2"), rested(text("done")), name = "child")
        val root = recorded(
            intent("i1"), outcome("child", text("done")),
            intent("i2"), perceived(Phenomenon.Impediment("no file")), responded("i2"),
            intent("i3"), rested(text("done")),
            invoked = listOf(failing)
        )

        // when
        val findings = intentImpeded.find(root)

        // then
        assert(findings == listOf("root#005 no file", "child#003 error: Unresolved reference 'x'"))
    }

}
