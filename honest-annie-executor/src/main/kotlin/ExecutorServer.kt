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

package com.xemantic.annie.executor

import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.ExecutedIntent
import com.xemantic.annie.ExecutorRequest
import com.xemantic.annie.ExecutorResponse
import com.xemantic.annie.IntentContext
import com.xemantic.annie.Metacognition
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.ScriptExecutor
import com.xemantic.annie.bytesOf
import com.xemantic.annie.ref
import com.xemantic.annie.textOf
import com.xemantic.annie.decodeRequest
import com.xemantic.annie.encodeMessage
import com.xemantic.annie.randomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Serves the requests of a harness of another process, see [ExecutorRequest], each session by an executor of its own,
 * created by the [executors] on its first intent, and closed with the session.
 *
 * The intents of different sessions execute at the same time, each one on a thread of its own,
 * as a snippet of a script blocks the thread evaluating it, while the intents of a session execute one after another.
 */
class ExecutorServer(
    private val executors: () -> ScriptExecutor
) {

    private class Session(val executor: ScriptExecutor) {
        val mutex = Mutex()
    }

    /**
     * Serves the requests of the [lines], until there are no more, e.g. as the harness exits,
     * when the intents still executing are cancelled, and every session closed.
     * Each response is passed as a line to [respond], one at a time, though from any thread.
     * A line carrying no request is ignored, see [decodeRequest].
     */
    suspend fun serve(
        lines: ReceiveChannel<String>,
        respond: (String) -> Unit
    ): Unit = coroutineScope {
        val sessions = HashMap<String, Session>()
        val executions = ConcurrentHashMap<String, Job>()
        val recalls = ConcurrentHashMap<String, CompletableDeferred<List<Cogitation>>>()
        val constitutionRecalls = ConcurrentHashMap<String, CompletableDeferred<List<Constitution>>>()
        val alterations = ConcurrentHashMap<String, CompletableDeferred<ExecutorRequest.AlteredConstitution>>()
        val loads = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
        val lock = Any()
        fun send(response: ExecutorResponse) {
            val line = response.encodeMessage()
            synchronized(lock) { respond(line) }
        }
        fun context(request: ExecutorRequest.Execute) = RecallingContext(
            skills = request.skills,
            usedSkills = request.usedSkills,
            constitution = request.constitution,
            repl = request.repl,
            recall = { ancestors ->
                val recall = randomId()
                val recalled = CompletableDeferred<List<Cogitation>>()
                recalls[recall] = recalled
                try {
                    send(ExecutorResponse.Recall(request.id, recall, ancestors))
                    recalled.await()
                } finally {
                    recalls.remove(recall)
                }
            },
            recallConstitutions = { model ->
                val recall = randomId()
                val recalled = CompletableDeferred<List<Constitution>>()
                constitutionRecalls[recall] = recalled
                try {
                    send(ExecutorResponse.RecallConstitutions(request.id, recall, model))
                    recalled.await()
                } finally {
                    constitutionRecalls.remove(recall)
                }
            },
            alter = { text, reason, model ->
                val alteration = randomId()
                val altered = CompletableDeferred<ExecutorRequest.AlteredConstitution>()
                alterations[alteration] = altered
                try {
                    send(ExecutorResponse.AlterConstitution(request.id, alteration, text, reason, model))
                    val answer = altered.await()
                    answer.constitution ?: throw IllegalArgumentException(answer.refusal ?: "The harness refused the alteration, telling no reason")
                } finally {
                    alterations.remove(alteration)
                }
            },
            load = { ref ->
                val load = randomId()
                val loaded = CompletableDeferred<ByteArray?>()
                loads[load] = loaded
                try {
                    send(ExecutorResponse.Load(request.id, load, ref))
                    loaded.await()
                } finally {
                    loads.remove(load)
                }
            }
        )
        try {
            for (line in lines) {
                val request = try {
                    decodeRequest(line)
                } catch (e: SerializationException) {
                    System.err.println("Executor ignored a malformed request: ${e.message}")
                    null
                } ?: continue
                when (request) {
                    is ExecutorRequest.Execute -> {
                        val session = try {
                            sessions.getOrPut(request.session) { Session(executors()) }
                        } catch (e: Exception) {
                            send(ExecutorResponse.Failed(request.id, "Cannot start the session of the intent:\n${e.described()}"))
                            continue
                        }
                        // started once registered, so that a quick execution is not removed before it is registered
                        val execution = launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                            val response = try {
                                session.mutex.withLock { execute(request, session.executor, context(request)) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                ExecutorResponse.Failed(request.id, e.described())
                            }
                            send(response)
                        }
                        executions[request.id] = execution
                        execution.invokeOnCompletion { executions.remove(request.id) }
                        execution.start()
                    }
                    is ExecutorRequest.Recalled -> recalls[request.recall]?.complete(request.cogitations)
                    is ExecutorRequest.RecalledConstitutions -> constitutionRecalls[request.recall]?.complete(request.constitutions)
                    is ExecutorRequest.AlteredConstitution -> alterations[request.alteration]?.complete(request)
                    is ExecutorRequest.Loaded -> loads[request.load]?.complete(request.content)
                    is ExecutorRequest.Cancel -> executions[request.id]?.cancel()
                    is ExecutorRequest.Close -> sessions.remove(request.session)?.executor?.close()
                }
            }
        } finally {
            coroutineContext.cancelChildren()
            sessions.values.forEach { it.executor.close() }
        }
    }

    private suspend fun execute(
        request: ExecutorRequest.Execute,
        executor: ScriptExecutor,
        context: IntentContext
    ): ExecutorResponse {
        val (result, output, invoked, contents, skills, rests) = executor.execute(request.intent, context)
        return ExecutorResponse.Executed(request.id, result, output, invoked, contents, skills, rests)
    }

}

/**
 * The [IntentContext] of an intent executed for a harness of another process, recalling the cogitations from it,
 * the cogitation of the intent only once, as it is the same for the whole intent, see [Metacognition.cogitation],
 * and loading the content of their phenomena from it, each time it is read, as the executor keeps none,
 * and so the constitutions it keeps, which it alters.
 */
internal class RecallingContext(
    override val skills: List<String>,
    override val usedSkills: Set<String>,
    override val constitution: Constitution?,
    override val repl: String?,
    private val recall: suspend (ancestors: Boolean) -> List<Cogitation>,
    private val recallConstitutions: suspend (model: String?) -> List<Constitution>,
    private val alter: suspend (text: String, reason: String, model: String) -> Constitution,
    private val load: suspend (ref: String) -> ByteArray?
) : IntentContext {

    private val mutex = Mutex()

    private var cogitation: Cogitation? = null

    override suspend fun cogitation(): Cogitation = mutex.withLock {
        cogitation ?: checkNotNull(recall(false).singleOrNull()) { "The harness recalled no cogitation of the intent" }.also { cogitation = it }
    }

    override suspend fun ancestorCogitations(): List<Cogitation> = recall(true)

    override suspend fun constitutions(model: String?): List<Constitution> = recallConstitutions(model)

    override suspend fun alterConstitution(text: String, reason: String, model: String): Constitution =
        alter(text, reason, model)

    override suspend fun content(ref: String): ByteArray? = load(ref)

}

/**
 * Executes the [intent] as for a harness of another process, given what its metacognition tells of the cogitation, the [context]:
 * what the intent invokes and enunciates is kept by the executor, see [ExecutedIntent],
 * e.g. for a REPL of the process of the harness itself.
 */
suspend fun ScriptExecutor.execute(intent: Phenomenon.Intent, context: IntentContext): ExecutedIntent =
    execute(intent, ProtocolMetacognition(context), context.usedSkills, context.skills, context.constitution, context.repl, context::alterConstitution)

/**
 * The metacognition of the harness of another process: what it tells of the cogitation is the [context] of the request,
 * the content of the phenomena loaded from the harness, as the executor keeps none.
 */
internal class ProtocolMetacognition(
    private val context: IntentContext
) : Metacognition {

    override suspend fun cogitation(): Cogitation = context.cogitation()

    override suspend fun ancestorCogitations(): List<Cogitation> = context.ancestorCogitations()

    override suspend fun constitutions(model: String?): List<Constitution> = context.constitutions(model)

    override suspend fun readText(phenomenon: Phenomenon, vararg lines: IntRange): String =
        phenomenon.textOf(content(phenomenon), lines.toList())

    override suspend fun readBytes(phenomenon: Phenomenon): ByteArray =
        phenomenon.bytesOf(content(phenomenon))

    /** The content of the [phenomenon] the harness keeps, `null` when it carries its content itself, e.g. an intent. */
    private suspend fun content(phenomenon: Phenomenon): ByteArray? = phenomenon.ref?.let { ref ->
        context.content(ref) ?: throw NoSuchElementException("The harness keeps no content of $ref")
    }

}

/** This exception and its causes, each by its class and message, as the stack tells nothing to a cognizer. */
internal fun Throwable.described(): String =
    generateSequence(this) { it.cause }.take(5).joinToString("\nCaused by: ") { it.toString() }
