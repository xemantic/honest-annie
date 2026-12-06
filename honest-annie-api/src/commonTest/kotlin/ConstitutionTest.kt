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
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.time.Instant

class ConstitutionTest {

    @Test
    fun `should serialize a constitution with the id the host gave it`() {
        // given
        val constitution = Constitution("01ab", "Be honest", "claude-fable-5-2", created = Instant.fromEpochSeconds(0))

        // when
        val json = Json.encodeToString(constitution)

        // then
        assert(json == """{"id":"01ab","text":"Be honest","model":"claude-fable-5-2","created":"1970-01-01T00:00:00Z"}""")
        assert(Json.decodeFromString<Constitution>(json) == constitution)
    }

}
