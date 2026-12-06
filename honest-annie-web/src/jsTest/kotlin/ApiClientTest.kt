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

import com.xemantic.annie.viewmodel.HttpCogitationService
import com.xemantic.kotlin.test.assert
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.browser.window
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class ApiClientTest {

    @Test
    fun `should request the API of the server the application is served by`() = runTest {
        // given
        val requested = mutableListOf<String>()
        val service = HttpCogitationService(
            apiClient(MockEngine { request ->
                requested += request.url.toString()
                respond("[]", headers = headersOf(HttpHeaders.ContentType, "application/json"))
            })
        )

        // when
        service.ids()

        // then
        assert(requested == listOf("${window.location.origin}/api/cogitations"))
    }

}
