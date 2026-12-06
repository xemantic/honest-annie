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

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json

/** The API of the server refused a request, for the [reason] it answered with. */
class AnnieApiException(val reason: String) : Exception(reason)

/**
 * Configures a client to request the API of a server of honest-annie, e.g. `HttpClient { annieApi("https://example.com/api") }`:
 * its requests are relative to the [base], it reads JSON, and a request the server refuses fails with an [AnnieApiException].
 *
 * @param base the URL of the API, or one relative to the page of a web application the server serves itself, e.g. `api`.
 */
fun HttpClientConfig<*>.annieApi(base: String) {
    defaultRequest {
        // ending with a slash, as the last segment of the path is dropped otherwise
        url(if (base.endsWith('/')) base else "$base/")
    }
    install(ContentNegotiation) {
        json()
    }
    HttpResponseValidator {
        validateResponse { response ->
            if (!response.status.isSuccess()) throw AnnieApiException(response.bodyAsText())
        }
    }
}
