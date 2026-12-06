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

package com.xemantic.annie.evals

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Contents
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import kotlinx.serialization.json.Json
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.readText

/** The file of a recorded cogitation holding it as JSON, written by the recorder of the harness next to the files of its phenomena. */
const val COGITATION_FILE: String = "cogitation.json"

/** The file of a recorded cogitation telling the file holding the content of each ref, as a JSON object. */
const val CONTENTS_FILE: String = "contents.json"

/**
 * A cogitation recorded in the [dir], as the recorder of the harness left it, with the cogitations it [invoked], recorded in the directories within,
 * in the order they were invoked, the content of its texts and data being read from the files of the recording, see [contents].
 */
class Recorded(
    val dir: Path,
    val cogitation: Cogitation,
    val contents: Contents,
    val invoked: List<Recorded> = emptyList()
) {

    /** This cogitation followed by every one invoked in its tree. */
    val tree: List<Recorded> get() = listOf(this) + invoked.flatMap { it.tree }

    /** The enunciations of the cogitation, each with its number, counted from 1, as the files of the recording are numbered. */
    val enunciations: List<IndexedValue<Enunciation>> get() = cogitation.enunciations.mapIndexed { index, enunciation -> IndexedValue(index + 1, enunciation) }

    /** Where the enunciation of the [number] is recorded, e.g. `2026-12-04T15-27-26.239985Z#005`, to tell a finding. */
    fun at(number: Int): String = "${dir.name}#${number.toString().padStart(3, '0')}"

}

/** The cogitation recorded in the [dir], see [Recorded], which holds its [COGITATION_FILE]. */
fun recorded(dir: Path): Recorded {
    val index = dir.resolve(CONTENTS_FILE).takeIf { it.exists() }
        ?.let { json.decodeFromString<Map<String, String>>(it.readText()) } ?: emptyMap()
    return Recorded(
        dir = dir,
        cogitation = json.decodeFromString(Cogitation.serializer(), dir.resolve(COGITATION_FILE).readText()),
        contents = object : Contents {
            override fun keep(content: ByteArray): String = throw UnsupportedOperationException("A recording is only read")
            override fun content(ref: String): ByteArray? = index[ref]?.let { dir.resolve(it).readBytes() }
        },
        invoked = dir.listDirectoryEntries().filter { it.isRecorded }.sortedBy { it.name }.map(::recorded)
    )
}

/**
 * The root cogitations recorded anywhere within the [dir], e.g. the directory of a run of an eval, in the order of their paths:
 * the ones recorded in no directory of another cogitation.
 */
fun recordedRoots(dir: Path): List<Recorded> = when {
    dir.isRecorded -> listOf(recorded(dir))
    dir.isDirectory() -> dir.listDirectoryEntries().sortedBy { it.name }.flatMap(::recordedRoots)
    else -> emptyList()
}

private val Path.isRecorded: Boolean get() = isDirectory() && resolve(COGITATION_FILE).exists()

// a recording of a later version may tell more than this one reads
private val json = Json { ignoreUnknownKeys = true }

/** Whether this text or data was retained, see `Agency.retain`: perceived only as its markup, by its name. */
val Phenomenon.isRetained: Boolean get() = when (this) {
    is Text -> !perceived && name != null
    is Data -> !perceived && name != null
    else -> false
}

/** Whether the cognizer expressed this enunciation in an inference: an intent, a monologue, or the text it answered with. */
val Enunciation.isExpressed: Boolean get() = inference != null || phenomena.any { it is Intent || it is Monologue }
