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

import com.xemantic.annie.*
import com.xemantic.kotlin.test.assert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

class ExecutorServerTest {

    /** The content of the phenomena of the [cogitation], kept by the harness. */
    private val contents = InMemoryContents()

    private val prompt = contents.text("Count the lines\nof this prompt")

    private val cogitation = Cogitation(
        constitution = Constitution("kept", "Be honest", "test-model"),
        enunciations = listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(prompt))),
        depth = 2
    )

    private val ancestorCogitations = listOf(
        Cogitation(constitution = Constitution("kept", "Be wise", "test-model"), enunciations = emptyList(), depth = 0),
        Cogitation(constitution = Constitution("kept", "Be curious", "test-model"), enunciations = emptyList(), depth = 1)
    )

    /**
     * Serves the requests sent to the channel of [block], whose responses it receives, until the block returns,
     * answering the recalls of the intents like the harness, see [Serving.recalls].
     */
    private fun serving(
        block: suspend Serving.() -> Unit
    ) = runBlocking(Dispatchers.IO) { withTimeout(5.minutes) {
        val requests = Channel<String>(Channel.UNLIMITED)
        val responses = Channel<String>(Channel.UNLIMITED)
        val server = launch(Dispatchers.IO) {
            ExecutorServer { SessionScriptExecutor() }.serve(requests) { responses.trySend(it) }
        }
        try {
            Serving(requests, responses, cogitation, ancestorCogitations, contents).block()
        } finally {
            requests.close()
            server.join()
        }
    } }

    private class Serving(
        private val requests: Channel<String>,
        private val responses: Channel<String>,
        private val cogitation: Cogitation,
        private val ancestorCogitations: List<Cogitation>,
        private val contents: Contents
    ) {
        /** The recalls answered, in their order. */
        val recalls = mutableListOf<ExecutorResponse.Recall>()
        /** The recalls of constitutions answered, in their order, by the constitutions of the cogitations. */
        val constitutionRecalls = mutableListOf<ExecutorResponse.RecallConstitutions>()
        /** The alterations of constitutions answered, in their order, by [altered], refused when they tell no reason. */
        val alterations = mutableListOf<ExecutorResponse.AlterConstitution>()
        /** The loads answered, in their order. */
        val loads = mutableListOf<ExecutorResponse.Load>()
        suspend fun send(request: ExecutorRequest) = requests.send(request.encodeMessage())
        suspend fun send(line: String) = requests.send(line)
        /** The next response other than a recall or a load, the recalls and loads before it answered. */
        suspend fun receive(): ExecutorResponse {
            while (true) {
                when (val response = checkNotNull(decodeResponse(responses.receive()))) {
                    is ExecutorResponse.Recall -> {
                        recalls += response
                        send(ExecutorRequest.Recalled(response.recall, if (response.ancestors) ancestorCogitations else listOf(cogitation)))
                    }
                    is ExecutorResponse.RecallConstitutions -> {
                        constitutionRecalls += response
                        val constitutions = (ancestorCogitations + cogitation).map { it.constitution }
                        send(ExecutorRequest.RecalledConstitutions(response.recall, constitutions.filter { response.model == null || it.model == response.model }))
                    }
                    is ExecutorResponse.AlterConstitution -> {
                        alterations += response
                        send(
                            if (response.reason.isBlank()) ExecutorRequest.AlteredConstitution(response.alteration, refusal = "No reason")
                            else ExecutorRequest.AlteredConstitution(response.alteration, altered(response.text, response.reason, response.model))
                        )
                    }
                    is ExecutorResponse.Load -> {
                        loads += response
                        send(ExecutorRequest.Loaded(response.load, contents.content(response.ref)))
                    }
                    else -> return response
                }
            }
        }
    }

    @Test
    fun `should have the harness alter a constitution and tell the intent its refusal`() = serving {
        // when
        send(execute("request-1", $$"""
            val altered = agency.alterConstitution("Be brief", "Briefer counting", model = "other-model")
            val refusal = runCatching { agency.alterConstitution("Be brief", "") }.exceptionOrNull()
            "${altered.id} ${refusal!!::class.simpleName}: ${refusal.message}"
        """.trimIndent()))
        val response = receive()

        // then
        assert(response == executed("request-1", "altered-kept IllegalArgumentException: No reason"))
        assert(alterations.map { listOf(it.text, it.reason, it.model) } == listOf(
            listOf("Be brief", "Briefer counting", "other-model"),
            listOf("Be brief", "", "test-model")
        ))
    }

    /** The response executing the request of the [id] whose script evaluates to the [texts], enunciated, sent with their content. */
    private fun executed(id: String, vararg texts: String) = ExecutorResponse.Executed(
        id = id,
        result = emptyList(),
        output = texts.map { text(it) },
        contents = texts.associate { textOf(it).let { [text, content] -> text.ref to content } }
    )

    // the cogitation uses metacognition, as the intents of these tests recall it
    private fun execute(
        id: String,
        script: String,
        session: String = "session-1",
        edits: List<Edit> = emptyList(),
        usedSkills: Set<String> = setOf("metacognition"),
        skills: List<String> = usedSkills.toList()
    ) = ExecutorRequest.Execute(
        id = id,
        session = session,
        intent = Phenomenon.Intent(edits = edits, script = script),
        skills = skills,
        usedSkills = usedSkills,
        constitution = cogitation.constitution,
        repl = cogitation.repl
    )

    @Test
    fun `should respond with the skills the intent used`() = serving {
        // when
        send(execute("request-1", "agency.use(\"http\")", usedSkills = emptySet(), skills = listOf("http")))
        val response = receive() as ExecutorResponse.Executed

        // then
        assert(response.skills == listOf("http") && response.result.isEmpty())
    }

    @Test
    fun `should respond with the result of the intent and what it perceived`() = serving {
        // when
        send(execute("request-1", $$"""
            agency.perceive("first")
            agency.perceive(byteArrayOf(4, 2), "image/png")
            agency.impede("stuck")
            agency.invoke("Count", "Count", agency.alterConstitution("Be brief", "Briefer counting"))
            "${metacognition.cogitation().depth} ${metacognition.cogitation().constitution.text}"
        """.trimIndent()))
        val response = receive() as ExecutorResponse.Executed

        // then
        assert(response.id == "request-1")
        val invocation = response.invoked.single()
        assert(invocation.prompt == "Count" && invocation.constitution == altered("Be brief", "Briefer counting", "test-model"))
        assert(response.result.isEmpty())
        assert(response.output == listOf(
            text("first"),
            data(byteArrayOf(4, 2), "image/png"),
            Phenomenon.Impediment("stuck"),
            text("2 Be honest")
        ))
    }

    @Test
    fun `should provide the constitution told along the request without recalling the cogitation`() = serving {
        // when
        send(execute("request-1", "agency.constitution.text"))
        val response = receive()

        // then
        assert(response == executed("request-1", "Be honest"))
        assert(recalls.isEmpty())
    }

    @Test
    fun `should recall the constitutions of a model from the harness`() = serving {
        // when
        send(execute("request-1", "metacognition.constitutions(\"test-model\").map { it.text }"))
        val response = receive()

        // then
        assert(response == executed("request-1", "[Be wise, Be curious, Be honest]"))
        assert(constitutionRecalls.map { it.model } == listOf("test-model"))
    }

    @Test
    fun `should recall the cogitations only when the intent asks for them`() = serving {
        // when
        send(execute("request-1", "6 * 7"))
        val unasked = receive()
        val unaskedRecalls = recalls.toList()
        send(execute("request-2", $$"""
            "${metacognition.cogitation().depth} ${metacognition.cogitation().constitution.text} ${metacognition.ancestorCogitations().map { it.depth }} ${metacognition.ancestorCogitations().map { it.constitution.text }}"
        """.trimIndent()))
        val asked = receive()

        // then
        assert(unasked == executed("request-1", "42"))
        assert(unaskedRecalls.isEmpty())
        assert(asked == executed("request-2", "2 Be honest [0, 1] [Be wise, Be curious]"))
        // the cogitation of the intent recalled once, being the same for the whole intent, the ancestor ones at each call
        assert(recalls.map { it.id to it.ancestors } == listOf("request-2" to false, "request-2" to true, "request-2" to true))
    }

    @Test
    fun `should load the content of a phenomenon only when the intent reads it`() = serving {
        // when
        send(execute("request-1", "(metacognition.cogitation().enunciations[0].phenomena[0] as Phenomenon.Text).lines"))
        val unread = receive()
        val unreadLoads = loads.toList()
        send(execute("request-2", "metacognition.readText(metacognition.cogitation().enunciations[0].phenomena[0], 2..2)"))
        val read = receive()

        // then
        assert(unread == executed("request-1", "2"))
        assert(unreadLoads.isEmpty())
        assert(read == executed("request-2", "of this prompt"))
        assert(loads.map { it.id to it.ref } == listOf("request-2" to prompt.ref))
    }

    @Test
    fun `should fail the intent reading a content the harness does not keep`() = serving {
        // when
        send(execute("request-1", """metacognition.readText(Phenomenon.Text(ref = "sha256:00", length = 1, lines = 1))"""))
        val response = receive() as ExecutorResponse.Executed

        // then
        val impediment = response.result.single() as Phenomenon.Impediment
        assert("The harness keeps no content of sha256:00" in impediment.reason)
    }

    @Test
    fun `should keep what an intent declares for the next intents of its session only`() = serving {
        // when
        send(execute("request-1", "val answer = 42"))
        val declared = receive()
        send(execute("request-2", "answer"))
        val same = receive()
        send(execute("request-3", "answer", session = "session-2"))
        val other = receive()

        // then
        assert(declared == executed("request-1", "Nothing perceived"))
        assert(same == executed("request-2", "42"))
        assert(other is ExecutorResponse.Executed && other.result.single() is Impediment)
    }

    @Test
    fun `should apply the edits of the intent in the executor`() = serving {
        // given
        val file = createTempDirectory().resolve("a.py")

        // when
        send(execute("request-1", "", edits = listOf(Edit(path = file.toString(), new = "x = 1\n"))))
        (val result, val contents) = receive() as ExecutorResponse.Executed

        // then
        assert(file.readText() == "x = 1\n")
        assert(contents.getValue((result.single() as Phenomenon.Text).ref).decodeToString().startsWith("Wrote $file"))
    }

    // The slow intents suspend in delay, as a cancelled intent is not interrupted, see ScriptSession of xemantic-kotlin-script,
    // so that one blocking the thread of its session, e.g. in Thread.sleep, would run to its end.
    @Test
    fun `should respond to intents of other sessions while one is still executing`() = serving {
        // when
        send(execute("slow", "delay(600_000)"))
        send(execute("fast", "6 * 7", session = "session-2"))
        val response = receive()
        send(ExecutorRequest.Cancel("slow"))

        // then
        assert(response == executed("fast", "42"))
    }

    @Test
    fun `should cancel an intent and execute the next one of its session`() = serving {
        // when
        send(execute("slow", "delay(600_000)"))
        send(ExecutorRequest.Cancel("slow"))
        send(execute("next", "6 * 7"))
        val response = receive()

        // then
        // the cancelled intent is responded by nothing, as nothing awaits it anymore
        assert(response == executed("next", "42"))
    }

    @Test
    fun `should forget what a closed session declared`() = serving {
        // when
        send(execute("request-1", "val answer = 42"))
        receive()
        send(ExecutorRequest.Close("session-1"))
        send(execute("request-2", "answer"))
        val response = receive()

        // then
        assert(response is ExecutorResponse.Executed && response.result.single() is Impediment)
    }

    @Test
    fun `should respond with the failure of the executor`() = runBlocking(Dispatchers.IO) { withTimeout(5.minutes) {
        // given
        val requests = Channel<String>(Channel.UNLIMITED)
        val responses = Channel<String>(Channel.UNLIMITED)
        val server = CoroutineScope(Dispatchers.IO).launch {
            ExecutorServer { error("No session today") }.serve(requests) { responses.trySend(it) }
        }

        // when
        requests.send(execute("request-1", "6 * 7").encodeMessage())
        val response = decodeResponse(responses.receive())
        requests.close()
        server.join()

        // then
        assert(response is ExecutorResponse.Failed && response.id == "request-1" && "No session today" in response.reason)
    } }

    @Test
    fun `should ignore a line carrying no message`() = serving {
        // when
        send("printed by a native library")
        send(execute("request-1", "6 * 7"))
        val response = receive()

        // then
        assert(response == executed("request-1", "42"))
    }

}
