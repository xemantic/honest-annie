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

package com.xemantic.annie.harness.cognizer

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.harness.host.newConstitution
import com.xemantic.annie.harness.text
import com.xemantic.kotlin.test.assert
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.minutes

class CognizerTest {

    private val cogitation = Cogitation(constitution = newConstitution("", "test-model"), enunciations = emptyList())

    @Test
    fun `should infer again when an inference stalls beyond the limit`() = runTest {
        // given
        var inferences = 0
        var cancelled = 0
        val stallingOnce = Cognizer {
            if (++inferences == 1) {
                try { awaitCancellation() } finally { cancelled++ }
            }
            delay(9.minutes) // slow, yet within the limit
            Cognized(listOf(text("answer")))
        }

        // when
        val cognized = stallingOnce.limited(10.minutes).cognize(cogitation)

        // then
        assert(cognized.phenomena == listOf(text("answer")))
        assert(inferences == 2 && cancelled == 1)
    }

    @Test
    fun `should fail telling the limit once every attempt of an inference stalls`() = runTest {
        // given
        var inferences = 0
        val stalling = Cognizer {
            inferences++
            awaitCancellation()
        }

        // when
        val failure = assertFailsWith<InferenceStalledException> { stalling.limited(10.minutes).cognize(cogitation) }

        // then
        assert(failure.message == "No response to the inference within 10m, in any of 2 attempts")
        assert(inferences == 2)
    }

}
