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

import com.xemantic.annie.Computer
import com.xemantic.annie.Contents
import com.xemantic.annie.ExecutedIntent
import com.xemantic.annie.Constitution
import com.xemantic.annie.ConstitutionAlterer
import com.xemantic.annie.IntentContext
import com.xemantic.annie.Metacognition
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.ScriptExecutor
import com.xemantic.annie.computer.ComputerProvider
import com.xemantic.annie.computer.Repl
import com.xemantic.annie.computer.RunningComputer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * The computers started for a tree of cogitations, and the REPLs opened on them, see [Computer]:
 * the executor of every intent of the tree, executing it in the REPL it names, by default the one of its cogitation,
 * see [Phenomenon.Intent.repl], one intent at a time in each REPL,
 * as its declarations, and its `agency` and `metacognition`, belong to the intent it executes.
 * Each name of a REPL names a single one of its computer, opened on it by the first intent naming it,
 * the REPL of a cogitation being `default` on a computer started for it, unless its invoker named another one.
 *
 * A computer is started by the [provider] when an intent first executes on it, and a REPL opened on it
 * when an intent first executes in it, both kept until the cogitation it was started for rests, see [stop],
 * as the cogitations invoked by its cogitation share them, and no other cogitation can reach them,
 * the one of the root cogitation until the whole tree rests, see [close].
 * The content of the phenomena an intent reads is the one the [contents] of the host keep.
 */
internal class Computers(
    private val provider: ComputerProvider,
    private val contents: Contents
) : ScriptExecutor {

    private class OpenRepl(val repl: Repl) {
        val mutex = Mutex()
    }

    /** A computer started for the tree, by the [provider] once an intent first executes on it. */
    private inner class Started(val computer: Computer) {

        private val mutex = Mutex()

        private var running: RunningComputer? = null

        private val repls = HashMap<String, OpenRepl>()

        @Volatile
        private var closed = false

        suspend fun repl(id: String): OpenRepl = mutex.withLock {
            check(!closed) { "The computer ${computer.id} is stopped" }
            val running = running ?: provider.start(computer).also { running = it }
            repls.getOrPut(id) { OpenRepl(running.openRepl(id)) }
        }

        fun close() {
            closed = true
            repls.values.forEach { it.repl.close() }
            running?.close()
        }

    }

    /** The computers started, by their id. */
    private val started = ConcurrentHashMap<String, Started>()

    /** Gives the [computer] to the tree, started by the [provider] once an intent first executes on it. */
    fun start(computer: Computer) {
        started.computeIfAbsent(computer.id) { Started(computer) }
    }

    // the edits are applied by the computer, to its files
    override suspend fun execute(
        intent: Phenomenon.Intent,
        metacognition: Metacognition,
        usedSkills: Set<String>,
        skills: List<String>,
        constitution: Constitution?,
        repl: String?,
        alterer: ConstitutionAlterer?
    ): ExecutedIntent {
        val cogitation = metacognition.cogitation()
        val name = intent.repl ?: cogitation.repl
        val own = started[cogitation.computer.id] ?: return notRunning(cogitation.computer)
        val open = own.repl(name)
        val context = object : IntentContext {
            override val skills = skills
            override val usedSkills = usedSkills
            override val constitution = constitution
            override val repl = repl
            override suspend fun cogitation() = cogitation
            override suspend fun ancestorCogitations() = metacognition.ancestorCogitations()
            override suspend fun constitutions(model: String?) = metacognition.constitutions(model)
            override suspend fun alterConstitution(text: String, reason: String, model: String) =
                checkNotNull(alterer) { "No host alters constitutions for the intent" }.alter(text, reason, model)
            override suspend fun content(ref: String) = contents.content(ref)
        }
        return open.mutex.withLock { open.repl.execute(intent, context) }
    }

    // the script of an intent of no edits, as the edits are applied by the computer
    override suspend fun executeScript(
        intent: Phenomenon.Intent,
        metacognition: Metacognition,
        usedSkills: Set<String>,
        skills: List<String>,
        constitution: Constitution?,
        repl: String?,
        alterer: ConstitutionAlterer?
    ): ExecutedIntent = execute(intent.copy(edits = emptyList()), metacognition, usedSkills, skills, constitution, repl, alterer)

    private fun notRunning(computer: Computer) = ExecutedIntent(listOf(Phenomenon.Impediment(
        "The computer ${computer.id} of the cogitation is not running, " +
            "so that neither the edits of the intent were applied, nor its script executed."
    )))

    /** Stops the [computer], and closes the REPLs opened on it, once the cogitation it was started for rests. */
    fun stop(computer: Computer) {
        started.remove(computer.id)?.close()
    }

    /** Stops every computer started, and closes the REPLs opened on them, once the tree of cogitations rests. */
    override fun close() {
        started.values.forEach { it.close() }
    }

}
