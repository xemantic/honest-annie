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

package com.xemantic.annie.harness

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.harness.host.newConstitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import com.xemantic.kotlin.test.assert
import kotlin.test.Test

class CogitationsTest {

    private fun cogitation(vararg enunciations: Enunciation) = Cogitation(
        constitution = newConstitution("", "test-model"),
        enunciations = listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(text("task")))) + enunciations
    )

    private fun intent() = Enunciation(actant = Actant.SELF, phenomena = listOf(Phenomenon.Intent(script = "…")))

    private fun self(vararg phenomena: Phenomenon, rests: Boolean = false) = Enunciation(actant = Actant.SELF, phenomena = phenomena.toList(), rests = rests)

    @Test
    fun `should output what the cogitation retained, the last of each name, before what rested it, by an intent or by text`() {
        // given
        val earlier = arrayOf(
            intent(), self(retained("[1]", name = "records"), retained("old", name = "notes"), text("interim")),
            intent(), self(retained("[1, 2]", name = "records")),
            // retained by an invoked cogitation, not by this one
            Enunciation(actant = Actant.SELF, respondsTo = "c1", invocation = "judge", phenomena = listOf(retained("other", name = "judgments")))
        )
        val enunciating = cogitation(*earlier, intent(), self(retained("new", name = "notes"), text("2 records"), rests = true))
        val answering = cogitation(*earlier, self(text("2 records"), rests = true))
        val going = cogitation(*earlier)

        // when
        val outputs = listOf(enunciating, answering, going).map { it.output }

        // then
        assert(outputs == listOf(
            listOf(retained("[1, 2]", name = "records"), retained("new", name = "notes"), text("2 records")),
            listOf(retained("old", name = "notes"), retained("[1, 2]", name = "records"), text("2 records")),
            emptyList()
        ))
    }

}
