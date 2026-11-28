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

package com.xemantic.annie.harness.host

import com.xemantic.annie.Constitution
import com.xemantic.annie.id
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Keeps every constitution cogitations unfold under, each one by its id, see [Constitution.id],
 * so that every alteration of a constitution is tracked, and the reason for it, see [com.xemantic.annie.Metacognition.constitutions].
 */
interface ConstitutionStore {
    /** Keeps the [constitution], unless one of the same id is kept already, returning the one kept. */
    suspend fun keep(constitution: Constitution): Constitution
    /** The constitution of the [id], `null` when none is kept. */
    suspend fun load(id: String): Constitution?
    /** The constitutions meant for the [model], or for any when `null`, in the order they were created. */
    suspend fun constitutions(model: String? = null): List<Constitution>
}

class InMemoryConstitutionStore : ConstitutionStore {

    private val mutex = Mutex()

    private val kept = LinkedHashMap<String, Constitution>()

    override suspend fun keep(constitution: Constitution): Constitution = mutex.withLock {
        kept.getOrPut(constitution.id) { constitution }
    }

    override suspend fun load(id: String): Constitution? = mutex.withLock { kept[id] }

    override suspend fun constitutions(model: String?): List<Constitution> = mutex.withLock {
        kept.values.filter { model == null || it.model == model }
    }

}

/**
 * Keeps the constitutions in the [dir], each one in the JSON file named by its id, e.g. `<id>.json`,
 * so that they are tracked across the runs of the host, and shared by the hosts of other processes keeping them in the same [dir],
 * listed anew each time they are asked for.
 */
class FileConstitutionStore(private val dir: Path) : ConstitutionStore {

    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    private fun file(id: String): Path = dir.resolve("$id.json")

    private fun read(file: Path): Constitution = json.decodeFromString(Constitution.serializer(), file.readText())

    override suspend fun keep(constitution: Constitution): Constitution = withContext(Dispatchers.IO) {
        val file = file(constitution.id)
        if (file.exists()) return@withContext read(file)
        dir.createDirectories()
        // written whole before it is named by its id, so that a host of another process never reads it in part
        val written = Files.createTempFile(dir, "constitution", ".tmp")
        written.writeText(json.encodeToString(Constitution.serializer(), constitution))
        try {
            Files.move(written, file, StandardCopyOption.ATOMIC_MOVE)
            constitution
        } catch (_: FileAlreadyExistsException) {
            // kept meanwhile by a host of another process
            Files.deleteIfExists(written)
            read(file)
        }
    }

    override suspend fun load(id: String): Constitution? = withContext(Dispatchers.IO) {
        file(id).takeIf { it.exists() }?.let(::read)
    }

    override suspend fun constitutions(model: String?): List<Constitution> = withContext(Dispatchers.IO) {
        if (!dir.exists()) return@withContext emptyList()
        dir.listDirectoryEntries("*.json").map(::read)
            .filter { model == null || it.model == model }
            .sortedBy { it.created }
    }

}
