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

package com.xemantic.annie.server

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException

/**
 * Serves the [recordings] as JSON, as the classes of the API are serialized:
 * the ids of the recorded cogitations at `/api/cogitations`, and each cogitation at `/api/cogitations/{id}`.
 */
fun Application.cogitations(recordings: Recordings) {
    install(ContentNegotiation) {
        json()
    }
    routing {
        route("/api/cogitations") {
            get {
                call.respond(recordings.ids())
            }
            get("{id}") {
                val id = call.parameters["id"]!!
                val cogitation = try {
                    recordings.cogitation(id)
                } catch (e: SerializationException) {
                    return@get call.respondText("The recording $id cannot be read: ${e.message}", status = HttpStatusCode.UnprocessableEntity)
                }
                if (cogitation == null) call.respondText("No cogitation $id is recorded", status = HttpStatusCode.NotFound)
                else call.respond(cogitation)
            }
        }
    }
}
