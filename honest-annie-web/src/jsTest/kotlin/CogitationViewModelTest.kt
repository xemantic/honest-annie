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

package com.xemantic.annie.web

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.kotlin.test.assert
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class CogitationViewModelTest {

    private val older = Cogitation(Constitution("older", "# Older", "test-model"), enunciations = emptyList())

    private val newest = Cogitation(Constitution("newest", "# Newest", "test-model"), enunciations = emptyList())

    private class TestService(
        private val cogitations: Map<String, Cogitation> = emptyMap(),
        private val refusal: String? = null
    ) : CogitationService {

        override suspend fun ids() = cogitations.keys.toList()

        override suspend fun cogitation(id: String) = if (refusal != null) throw CogitationServiceException(refusal) else cogitations.getValue(id)

    }

    @Test
    fun `should be loading before anything is loaded`() = runTest {
        // when
        val viewModel = CogitationViewModel(TestService(), eagerDispatcher)

        // then
        assert(viewModel.state.value == CogitationState.Loading)
    }

    @Test
    fun `should load the newest cogitation`() = runTest {
        // given
        val service = TestService(mapOf("2026-12-06" to newest, "2026-12-05" to older))
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Loaded("2026-12-06", newest))
    }

    @Test
    fun `should tell that no cogitation is recorded yet`() = runTest {
        // given
        val viewModel = CogitationViewModel(TestService(), eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Absent)
    }

    @Test
    fun `should tell the reason the server refused for`() = runTest {
        // given
        val service = TestService(mapOf("2026-12-06" to newest), refusal = "The recording 2026-12-06 cannot be read")
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Failed("The recording 2026-12-06 cannot be read"))
    }

}
