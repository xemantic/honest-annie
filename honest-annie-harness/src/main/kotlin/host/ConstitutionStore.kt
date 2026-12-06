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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The id of a constitution, see [Constitution.id], the SHA-256 of what it tells, in hex: of its [text], the [model] it is meant for,
 * the id of the one it [alters], and the [reason], not of when it was created, so that the same constitution is kept once, whenever it was created.
 * Computed only here, by the host: the executors, and the applications reading the cogitations, are told the id.
 */
// of an array of JSON, so that no value spills into another one, e.g. the text into the model
fun constitutionId(text: String, model: String, alters: String? = null, reason: String? = null): String {
    val told = JsonArray(listOf(text, model, alters, reason).map(::JsonPrimitive)).toString()
    return MessageDigest.getInstance("SHA-256").digest(told.encodeToByteArray()).toHexString()
}

/**
 * The id of what the [constitution] tells, which is not the id it carries when a script gave it,
 * e.g. copied along another text: the host trusts only the id of a constitution a store returned.
 */
fun constitutionId(constitution: Constitution): String = with(constitution) { constitutionId(text, model, alters, reason) }

/** A constitution of the id of what it tells, see [constitutionId], to be kept by a [ConstitutionStore], e.g. the one a root cogitation is cognized under. */
fun newConstitution(
    text: String,
    model: String,
    alters: String? = null,
    reason: String? = null,
    created: Instant = Clock.System.now()
): Constitution = Constitution(constitutionId(text, model, alters, reason), text, model, alters, reason, created)

/**
 * Keeps every constitution cogitations unfold under, each one by its id, which the store gives it, see [constitutionId],
 * so that every alteration of a constitution is tracked, and the reason for it, see [com.xemantic.annie.Metacognition.constitutions].
 */
interface ConstitutionStore {
    /** Keeps the [constitution], unless one of the same id is kept already, returning the one kept, which carries its id. */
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
        val id = constitutionId(constitution)
        kept.getOrPut(id) { constitution.copy(id = id) }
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

    // the id is the one naming the file, which a file written before the constitutions carried their ids does not tell
    private fun read(file: Path): Constitution {
        val told = json.parseToJsonElement(file.readText()).jsonObject
        return json.decodeFromJsonElement(JsonObject(told + ("id" to JsonPrimitive(file.nameWithoutExtension))))
    }

    override suspend fun keep(constitution: Constitution): Constitution = withContext(Dispatchers.IO) {
        val id = constitutionId(constitution)
        val file = file(id)
        if (file.exists()) return@withContext read(file)
        val kept = constitution.copy(id = id)
        dir.createDirectories()
        // written whole before it is named by its id, so that a host of another process never reads it in part
        val written = Files.createTempFile(dir, "constitution", ".tmp")
        written.writeText(json.encodeToString(kept))
        try {
            Files.move(written, file, StandardCopyOption.ATOMIC_MOVE)
            kept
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
