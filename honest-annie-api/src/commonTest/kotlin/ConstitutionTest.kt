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

import com.xemantic.kotlin.test.assert
import kotlin.test.Test
import kotlin.time.Instant

class ConstitutionTest {

    private val original = Constitution("Be honest", "claude-fable-5-2")

    @Test
    fun `should identify a constitution by what it tells and not by when it was created`() {
        // when
        val recreated = original.copy(created = Instant.fromEpochSeconds(0))

        // then
        assert(recreated.id == original.id && recreated.id.length == 64)
    }

    @Test
    fun `should identify the same text altered for another reason as another constitution`() {
        // when
        val altered = original.altered("Be brief", "Answers too long")
        val alteredOtherwise = original.altered("Be brief", "Context too small")

        // then
        assert(altered.id != alteredOtherwise.id && altered.id != original.id)
    }

    @Test
    fun `should not identify values spilling into each other as the same constitution`() {
        // when
        val one = Constitution("Be honest", "claude", reason = "fable")
        val other = Constitution("Be honest", "claudefable")

        // then
        assert(one.id != other.id)
    }

    @Test
    fun `should alter a constitution referring to it for the same model`() {
        // when
        val altered = original.altered("Be brief", "Answers too long")

        // then
        assert(altered.text == "Be brief" && altered.model == original.model)
        assert(altered.alters == original.id && altered.reason == "Answers too long")
    }

}
