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

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.routing
import kotlinx.io.files.Path

/**
 * Serves the cogitations recorded in the directory given as the argument, `cogitations` by default, at the port given as `--port=…`, 8090 by default,
 * together with the web application rendering them, packaged into the resources.
 * Only to this machine, as the recordings can hold anything the cogitations perceived.
 */
fun main(args: Array<String>) {
    val dir = args.firstOrNull { !it.startsWith("--") } ?: "cogitations"
    val port = args.firstOrNull { it.startsWith("--port=") }?.substringAfter('=')?.toInt() ?: 8090
    println("Serving the cogitations of $dir at http://localhost:$port")
    embeddedServer(CIO, port = port, host = "127.0.0.1") {
        cogitations(Recordings(Path(dir)))
        routing {
            staticResources("/", "web")
        }
    }.start(wait = true)
}
