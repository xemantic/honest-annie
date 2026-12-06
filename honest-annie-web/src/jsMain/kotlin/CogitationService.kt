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

import com.xemantic.annie.Cogitation
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json

/** The cogitations the server recorded, see `CogitationsServer.kt` of honest-annie-server. */
interface CogitationService {

    /** The ids of the recorded cogitations, the newest first. */
    suspend fun ids(): List<String>

    suspend fun cogitation(id: String): Cogitation

}

/** The server refused a request, for the [reason] it answered with. */
class CogitationServiceException(val reason: String) : Exception(reason)

/** The [CogitationService] of the server this application is served by. */
class HttpCogitationService : CogitationService {

    private val client = HttpClient {
        expectSuccess = true
        install(ContentNegotiation) {
            json()
        }
    }

    override suspend fun ids(): List<String> = request { client.get("api/cogitations").body() }

    override suspend fun cogitation(id: String): Cogitation = request { client.get("api/cogitations/$id").body() }

    private suspend fun <T> request(block: suspend () -> T): T = try {
        block()
    } catch (e: ResponseException) {
        throw CogitationServiceException(e.response.bodyAsText())
    }

}
