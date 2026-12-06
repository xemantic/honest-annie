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
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get

/**
 * The [CogitationService] of a server of recorded cogitations.
 *
 * @param client the client requesting the API of the server, configured by [annieApi].
 */
class HttpCogitationService(private val client: HttpClient) : CogitationService {

    override suspend fun ids(): List<String> = client.get("cogitations").body()

    override suspend fun cogitation(id: String): Cogitation = client.get("cogitations/$id").body()

}
