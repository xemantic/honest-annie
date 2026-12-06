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

package com.xemantic.annie.viewmodel

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.kotlin.test.assert
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertFailsWith

class HttpCogitationServiceTest {

    private val cogitation = Cogitation(Constitution("kept", "# Kept", "test-model"), enunciations = emptyList())

    private val requested = mutableListOf<String>()

    /** A service of a server answering every request with the [content]. */
    private fun service(
        base: String,
        content: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        contentType: ContentType = ContentType.Application.Json
    ) = HttpCogitationService(
        HttpClient(MockEngine { request ->
            requested += request.url.toString()
            respond(content, status, headersOf(HttpHeaders.ContentType, contentType.toString()))
        }) {
            annieApi(base)
        }
    )

    @Test
    fun `should request the ids of the cogitations from the base of the API`() = runTest {
        // given
        val service = service("https://example.com/api", """["2026-12-06","2026-12-05"]""")

        // when
        val ids = service.ids()

        // then
        assert(ids == listOf("2026-12-06", "2026-12-05"))
        assert(requested == listOf("https://example.com/api/cogitations"))
    }

    @Test
    fun `should request a cogitation from the base of the API`() = runTest {
        // given
        val service = service("https://example.com/api", Json.encodeToString(cogitation))

        // when
        val received = service.cogitation("2026-12-06")

        // then
        assert(received == cogitation)
        assert(requested == listOf("https://example.com/api/cogitations/2026-12-06"))
    }

    @Test
    fun `should request from a base relative to the page of a web application`() = runTest {
        // given
        val service = service("api", "[]")

        // when
        service.ids()

        // then
        assert(requested.single().endsWith("/api/cogitations"))
    }

    @Test
    fun `should request from a base ending with a slash`() = runTest {
        // given
        val service = service("https://example.com/api/", "[]")

        // when
        service.ids()

        // then
        assert(requested == listOf("https://example.com/api/cogitations"))
    }

    @Test
    fun `should fail with the reason the server refused for`() = runTest {
        // given
        val service = service(
            "https://example.com/api",
            "No cogitation 2026-12-06 is recorded",
            HttpStatusCode.NotFound,
            ContentType.Text.Plain
        )

        // when
        val exception = assertFailsWith<AnnieApiException> {
            service.cogitation("2026-12-06")
        }

        // then
        assert(exception.reason == "No cogitation 2026-12-06 is recorded")
    }

}
