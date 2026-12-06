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

import com.xemantic.annie.Cogitation
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.serialization.json.Json

/** The file of a recorded cogitation holding it as JSON, written by the recorder of the harness next to the files of its phenomena. */
const val COGITATION_FILE: String = "cogitation.json"

/**
 * The cogitations recorded in the [dir], as the recorder of the harness left them, each root one in a directory of its own,
 * named after the moment it started, which is its id here.
 */
class Recordings(private val dir: Path) {

    /** The ids of the recorded root cogitations, from the newest one, none when the [dir] does not exist yet. */
    fun ids(): List<String> =
        if (SystemFileSystem.metadataOrNull(dir)?.isDirectory != true) emptyList()
        else SystemFileSystem.list(dir).filter { SystemFileSystem.exists(Path(it, COGITATION_FILE)) }.map { it.name }.sortedDescending()

    /**
     * The cogitation recorded under the [id], `null` when there is none: only a listed id is read, so that no id leads out of the [dir].
     * @throws kotlinx.serialization.SerializationException when the recording is not a cogitation of this version, e.g. one of an older version.
     */
    fun cogitation(id: String): Cogitation? =
        if (id !in ids()) null
        else SystemFileSystem.source(Path(dir, id, COGITATION_FILE)).buffered().use {
            json.decodeFromString<Cogitation>(it.readString())
        }

}

// a recording of a later version may tell more than this one reads
private val json = Json { ignoreUnknownKeys = true }
