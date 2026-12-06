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

import com.xemantic.kotlin.test.assert
import kotlin.io.path.createTempDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class ConstitutionStoreTest {

    private val original = newConstitution("Be honest", "claude-fable-5-2", created = Instant.fromEpochSeconds(1))

    private val altered = newConstitution("Be brief", "claude-fable-5-2", alters = original.id, reason = "Answers too long", created = Instant.fromEpochSeconds(2))

    private val other = newConstitution("Be bold", "kimi-k3", created = Instant.fromEpochSeconds(3))

    @Test
    fun `should identify a constitution by what it tells and not by when it was created`() {
        // given
        val constitution = newConstitution("Be honest", "claude-fable-5-2")

        // when
        val ids = listOf(constitution, constitution.copy(created = Instant.fromEpochSeconds(0)), constitution.copy(id = "copied")).map(::constitutionId)

        // then
        // the SHA-256 of ["Be honest","claude-fable-5-2",null,null]
        assert(ids.distinct() == listOf("e6942d6440352a5b2cafcfa7fdf5ee6b56a63535b455578228930a0a4f872780"))
    }

    @Test
    fun `should identify the same text altered for another reason as another constitution`() {
        // when
        val ids = listOf(
            original,
            newConstitution("Be brief", original.model, alters = original.id, reason = "Answers too long"),
            newConstitution("Be brief", original.model, alters = original.id, reason = "Context too small")
        ).map { it.id }

        // then
        assert(ids.distinct().size == 3)
    }

    @Test
    fun `should not identify values spilling into each other as the same constitution`() {
        // when
        val one = constitutionId("Be honest", "claude", reason = "fable")
        val other = constitutionId("Be honest", "claudefable")

        // then
        assert(one != other)
    }

    @Test
    fun `should give a kept constitution its id whatever id it carried`() = runTest {
        // given
        val told = newConstitution("Be honest", "claude-fable-5-2", created = Instant.fromEpochSeconds(1))
        val stores = listOf(InMemoryConstitutionStore(), FileConstitutionStore(createTempDirectory("constitutions")))

        // when
        val kept = stores.flatMap { listOf(it.keep(told), it.keep(told.copy(text = "Be bold", id = original.id))) }

        // then
        assert(kept.map { it.id } == kept.map(::constitutionId))
        assert(stores.all { it.load(original.id) == original && it.constitutions().size == 2 })
    }

    @Test
    fun `should tell the id of a constitution kept in a file before the constitutions carried their ids`() = runTest {
        // given
        val dir = createTempDirectory("constitutions")
        dir.resolve("${original.id}.json").writeText(
            """{"text":"Be honest","model":"claude-fable-5-2","created":"1970-01-01T00:00:01Z"}"""
        )

        // when
        val store = FileConstitutionStore(dir)

        // then
        assert(store.load(original.id) == original && store.constitutions() == listOf(original))
        assert(store.keep(original.copy(id = "carried")) == original)
    }

    @Test
    fun `should keep the constitutions in files telling them to another store of the same directory`() = runTest {
        // given
        val dir = createTempDirectory("constitutions")

        // when
        FileConstitutionStore(dir).apply {
            keep(other)
            keep(altered)
            keep(original)
        }
        val reopened = FileConstitutionStore(dir)

        // then
        assert(reopened.constitutions() == listOf(original, altered, other))
        assert(reopened.constitutions("claude-fable-5-2") == listOf(original, altered))
        assert(reopened.load(altered.id) == altered && reopened.load("unknown") == null)
        assert(dir.listDirectoryEntries().map { it.name }.sorted() == listOf(original, altered, other).map { "${it.id}.json" }.sorted())
    }

    @Test
    fun `should keep the first of the constitutions of the same id in a file`() = runTest {
        // given
        val store = FileConstitutionStore(createTempDirectory("constitutions"))
        store.keep(original)

        // when
        val kept = store.keep(original.copy(created = Instant.fromEpochSeconds(9)))

        // then
        assert(kept == original && store.constitutions() == listOf(original))
    }

    @Test
    fun `should keep the first of the constitutions of the same id in memory`() = runTest {
        // given
        val store = InMemoryConstitutionStore()
        store.keep(original)
        store.keep(other)

        // when
        val kept = store.keep(original.copy(created = Instant.fromEpochSeconds(9)))

        // then
        assert(kept == original && store.constitutions() == listOf(original, other))
        assert(store.constitutions("kimi-k3") == listOf(other) && store.load(other.id) == other)
    }

    @Test
    fun `should tell no constitutions of a directory not created yet`() = runTest {
        // when
        val constitutions = FileConstitutionStore(createTempDirectory("constitutions").resolve("none")).constitutions()

        // then
        assert(constitutions.isEmpty())
    }

}
