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

import com.xemantic.annie.Actant
import com.xemantic.annie.Enunciation
import com.xemantic.annie.harness.retained
import com.xemantic.annie.harness.testContents
import com.xemantic.annie.harness.text
import com.xemantic.kotlin.test.assert
import kotlin.test.Test

class MainTest {

    @Test
    fun `should print the content of what the root cogitation enunciated and only the reference of what it retained`() {
        // given
        val records = retained("1: NUM\n2: LOC", "text/plain", name = "records")
        val output = Enunciation(actant = Actant.SELF, phenomena = listOf(records, text("Answer: 17")), rests = true)

        // when
        val printed = output.printed(testContents)

        // then
        assert("Text(text=Answer: 17, contentType=text/markdown)" in printed)
        assert(records.toString() in printed && "1: NUM" !in printed)
    }

}
