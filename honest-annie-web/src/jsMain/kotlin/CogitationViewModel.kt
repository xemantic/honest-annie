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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What the [CogitationViewModel] shows. */
sealed interface CogitationState {

    data object Loading : CogitationState

    /** No cogitation is recorded yet. */
    data object Absent : CogitationState

    data class Loaded(val id: String, val cogitation: Cogitation) : CogitationState

    /** The server refused, for the [reason]. */
    data class Failed(val reason: String) : CogitationState

}

/**
 * The state of the application, with no dependency on the DOM, so that it is tested without a view:
 * the newest cogitation the [service] has.
 */
class CogitationViewModel(
    private val service: CogitationService,
    dispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    val scope = CoroutineScope(SupervisorJob() + dispatcher)

    val state: StateFlow<CogitationState>
        field = MutableStateFlow<CogitationState>(Loading)

    fun load() {
        state.value = Loading
        scope.launch {
            state.value = try {
                val id = service.ids().firstOrNull()
                if (id == null) Absent else CogitationState.Loaded(id, service.cogitation(id))
            } catch (e: CogitationServiceException) {
                CogitationState.Failed(e.reason)
            }
        }
    }

}
