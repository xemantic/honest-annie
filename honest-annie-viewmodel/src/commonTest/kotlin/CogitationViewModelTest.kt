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
import com.xemantic.annie.Constitution
import com.xemantic.kotlin.test.assert
import dev.mokkery.answering.returns
import dev.mokkery.answering.throws
import dev.mokkery.everySuspend
import dev.mokkery.mock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class CogitationViewModelTest {

    private val newest = Cogitation(Constitution("newest", "# Newest", "test-model"), enunciations = emptyList())

    private val service = mock<CogitationService>()

    @Test
    fun `should be loading before anything is loaded`() = runTest {
        // when
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // then
        assert(viewModel.state.value == CogitationState.Loading)
    }

    @Test
    fun `should load the newest cogitation`() = runTest {
        // given
        everySuspend { service.ids() } returns listOf("2026-12-06", "2026-12-05")
        everySuspend { service.cogitation("2026-12-06") } returns newest
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Loaded("2026-12-06", newest))
    }

    @Test
    fun `should tell that no cogitation is recorded yet`() = runTest {
        // given
        everySuspend { service.ids() } returns emptyList()
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Absent)
    }

    @Test
    fun `should tell the reason the server refused for`() = runTest {
        // given
        everySuspend { service.ids() } returns listOf("2026-12-06")
        everySuspend { service.cogitation("2026-12-06") } throws AnnieApiException(
            "The recording 2026-12-06 cannot be read"
        )
        val viewModel = CogitationViewModel(service, eagerDispatcher)

        // when
        viewModel.load()

        // then
        assert(viewModel.state.value == CogitationState.Failed("The recording 2026-12-06 cannot be read"))
    }

}
