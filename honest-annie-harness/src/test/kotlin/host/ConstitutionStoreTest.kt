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
import com.xemantic.kotlin.test.assert
import kotlin.io.path.createTempDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class ConstitutionStoreTest {

    private val original = Constitution("Be honest", "claude-fable-5-2", created = Instant.fromEpochSeconds(1))

    private val altered = original.altered("Be brief", "Answers too long").copy(created = Instant.fromEpochSeconds(2))

    private val other = Constitution("Be bold", "kimi-k3", created = Instant.fromEpochSeconds(3))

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
