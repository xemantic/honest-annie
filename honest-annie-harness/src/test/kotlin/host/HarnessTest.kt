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

import com.xemantic.annie.harness.retained
import com.xemantic.annie.harness.content
import com.xemantic.annie.harness.data
import com.xemantic.annie.harness.monologue
import com.xemantic.annie.harness.testContents
import com.xemantic.annie.text
import com.xemantic.annie.harness.text
import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.computer.RunningComputer
import com.xemantic.annie.computer.ComputerProvider
import com.xemantic.annie.Computer
import com.xemantic.annie.Edit
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Inference
import com.xemantic.annie.Invocation
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.harness.cognizer.Cognized
import com.xemantic.annie.harness.Skill
import com.xemantic.annie.harness.annieSkills
import com.xemantic.annie.harness.cognizer.Cognizer
import com.xemantic.annie.harness.cognizer.Exchanges
import com.xemantic.annie.harness.cognizer.limited
import com.xemantic.annie.computer.local.InProcessComputerProvider
import com.xemantic.annie.readText
import com.xemantic.annie.responseId
import com.xemantic.kotlin.test.assert
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

class HarnessTest {

    private val store = InMemoryCogitationStore()

    private val computers = InProcessComputerProvider()

    /** Computers of two types, so that a cogitation can start one for the cogitation it invokes. */
    private val gpuComputers = InProcessComputerProvider(types = listOf("default", "GPU64GB"))

    /**
     * Expresses the next of its [intents] on each inference of the root cogitation, recording the cogitations it perceived,
     * each inference consuming as many input tokens as the enunciations it perceived.
     * The cogitations it invokes are unfolded by the same harness, and so inferred by [invoked]:
     * by default each one answers with its prompt, by the text of an inference expressing no intent, without being recorded.
     */
    private class ScriptedCognizer(
        private vararg val intents: String,
        private val stop: Inference.Stop? = null,
        private val invoked: (Cogitation) -> Phenomenon = { text("echo: " + it.prompt) }
    ) : Cognizer {
        val perceived = mutableListOf<Cogitation>()
        override suspend fun cognize(cogitation: Cogitation): Cognized {
            if (cogitation.depth > 0) return Cognized(listOf(invoked(cogitation)))
            perceived += cogitation
            return Cognized(
                phenomena = listOf(Phenomenon.Intent(script = intents[perceived.size - 1])),
                inference = Inference(
                    model = "scripted",
                    provider = "test",
                    tokens = mapOf("input" to cogitation.enunciations.size.toLong()),
                    stop = stop
                )
            )
        }
    }

    /** Unfolds the [cogitation] with the [cognizer], by the [skills] of honest-annie by default. */
    private suspend fun cognize(
        cognizer: Cognizer,
        cogitation: Cogitation,
        skills: List<Skill> = annieSkills
    ) = HarnessHost(cognizer, store, contents = testContents, computers = computers, skills = skills).cognize(cogitation)

    /** The skills of honest-annie, the `http` one using `json`, see [Skill.uses]. */
    private val httpUsingJson = annieSkills.map { if (it.name == "http") it.copy(uses = listOf("json")) else it }

    /** The root cogitation, which can use every skill, its scripts reading it, as it uses metacognition. */
    private fun cogitation(
        constitution: String = "",
        skills: List<String> = annieSkills.map { it.name },
        usedSkills: List<String> = listOf("metacognition")
    ) = Cogitation(
        constitution = newConstitution(constitution, "test-model"),
        enunciations = listOf(Enunciation(
            actant = Actant(type = Actant.Type.HUMAN, name = "user"),
            phenomena = listOf(text("test"))
        )),
        skills = skills,
        usedSkills = usedSkills
    )

    @Test
    fun `should list the skills of the cogitation in its constitution`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(restingIntent)

        // when
        cognize(cognizer, cogitation(constitution = "Skills:\n{{skills}}", skills = listOf("http")))

        // then
        val http = annieSkills.single { it.name == "http" }
        assert(cognizer.perceived.single().constitution.text == "Skills:\n- `http`: ${http.description}")
    }

    @Test
    fun `should respond to using a skill with its document and provide it to the next intents`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.use(\"metacognition\")",
            "agency.enunciate(\"depth \" + metacognition.cogitation().depth)"
        )

        // when
        val output = cognize(cognizer, cogitation(skills = listOf("metacognition"), usedSkills = emptyList()))

        // then
        val using = cognizer.perceived[1]
        val document = annieSkills.single { it.name == "metacognition" }.document
        val skill = using.enunciations.last().phenomena.first() as Phenomenon.Skill
        assert(skill.name == "metacognition" && testContents.readText(skill) == document)
        assert(using.usedSkills == listOf("metacognition"))
        assert(testContents.readText(output.phenomena.single()) == "depth 0")
    }

    @Test
    fun `should respond to using a skill with the documents of the skills it uses before its own`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.use(\"http\")", restingIntent)

        // when
        cognize(cognizer, cogitation(skills = listOf("http"), usedSkills = emptyList()), httpUsingJson)

        // then
        val using = cognizer.perceived[1]
        val documents = using.enunciations.last().phenomena.filterIsInstance<Phenomenon.Skill>()
        assert(documents.map { it.name } == listOf("json", "http"))
        assert(using.usedSkills == listOf("json", "http"))
    }

    @Test
    fun `should impede using a skill the cogitation cannot use`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.use(\"http\")", restingIntent)

        // when
        cognize(cognizer, cogitation(skills = emptyList(), usedSkills = emptyList()))

        // then
        val using = cognizer.perceived[1]
        val impediment = using.enunciations.last().phenomena.first() as Phenomenon.Impediment
        assert("No skill http can be used by this cogitation, only: none" in impediment.reason)
        assert(using.usedSkills.isEmpty())
    }

    @Test
    fun `should give an invoked cogitation the skills of its invocation`() = runTest(timeout = 5.minutes) {
        // given
        // both invoked cogitations unfold concurrently
        val invoked = CopyOnWriteArrayList<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"limited\", \"limited\", skills = listOf(\"http\"))\nagency.invoke(\"inheriting\", \"inheriting\")",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        cognize(cognizer, cogitation(constitution = "{{skills}}", skills = listOf("http", "python")))

        // then
        val (limited, inheriting) = invoked.sortedBy { it.prompt }.reversed()
        val http = annieSkills.single { it.name == "http" }
        assert(limited.skills == listOf("http") && limited.usedSkills.isEmpty())
        assert(limited.constitution.text == "- `http`: ${http.description}")
        assert(inheriting.skills == listOf("http", "python"))
    }

    @Test
    fun `should invoke a cogitation using the skills of its invocation under the constitution of its invoker`() = runTest(timeout = 5.minutes) {
        // given
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", use = listOf(\"python\"))",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        cognize(cognizer, cogitation(constitution = "{{skills}}", skills = listOf("http", "python"), usedSkills = emptyList()))

        // then
        // the constitution stays the one of the invoker, cached once for both of them
        val sub = invoked.single()
        assert(sub.constitution.id == cognizer.perceived.first().constitution.id)
        assert(sub.skills == listOf("http", "python") && sub.usedSkills == listOf("python"))
    }

    @Test
    fun `should invoke a cogitation using the skills the skills of its invocation use`() = runTest(timeout = 5.minutes) {
        // given
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", use = listOf(\"http\"))",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        cognize(cognizer, cogitation(skills = listOf("http"), usedSkills = emptyList()), httpUsingJson)

        // then
        val sub = invoked.single()
        assert(sub.usedSkills == listOf("json", "http") && sub.skills == listOf("http", "json"))
        assert(sub.enunciations.single().phenomena.dropLast(1).map { (it as Phenomenon.Skill).name } == listOf("json", "http"))
    }

    @Test
    fun `should invoke a cogitation perceiving the documents of the skills it uses in the same order whichever order they are named in`() = runTest(timeout = 5.minutes) {
        // given
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", use = listOf(\"python\", \"http\"))",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        cognize(cognizer, cogitation(skills = listOf("http", "python"), usedSkills = emptyList()), httpUsingJson)

        // then
        // sorted by name, each preceded by the ones it uses, so that invocations using the same skills share a cached prefix
        val sub = invoked.single()
        assert(sub.usedSkills == listOf("json", "http", "python"))
        assert(sub.enunciations.single().phenomena.dropLast(1).map { (it as Phenomenon.Skill).name } == listOf("json", "http", "python"))
    }

    @Test
    fun `should invoke a cogitation perceiving the documents of the skills it uses before its prompt`() = runTest(timeout = 5.minutes) {
        // given
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", skills = listOf(\"http\"), use = listOf(\"python\"))",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        cognize(cognizer, cogitation(constitution = "{{skills}}", skills = listOf("http", "python"), usedSkills = emptyList()))

        // then
        val sub = invoked.single()
        val (http, python) = listOf("http", "python").map { name -> annieSkills.single { it.name == name } }
        assert(sub.skills == listOf("http", "python") && sub.usedSkills == listOf("python"))
        assert(sub.constitution.text == "- `http`: ${http.description}\n- `python`: ${python.description}")
        val (skill, prompt) = sub.enunciations.single().phenomena
        assert(testContents.readText(prompt) == "sub")
        assert(skill is Phenomenon.Skill && skill.name == "python" && testContents.readText(skill) == python.document)
    }

    @Test
    fun `should impede invoking a cogitation using a skill its invoker cannot use`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.invoke(\"sub\", \"sub\", use = listOf(\"python\"))", restingIntent)

        // when
        cognize(cognizer, cogitation(skills = listOf("http")))

        // then
        val impeded = cognizer.perceived[1]
        val impediment = impeded.enunciations.last().phenomena.first() as Phenomenon.Impediment
        assert("No skill python can be used by this cogitation, only: http" in impediment.reason)
        assert(impeded.outcomes.isEmpty())
    }

    @Test
    fun `should impede invoking a cogitation given a skill its invoker cannot use`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.invoke(\"sub\", \"sub\", skills = listOf(\"python\"))", restingIntent)

        // when
        cognize(cognizer, cogitation(skills = listOf("http")))

        // then
        val impeded = cognizer.perceived[1]
        val impediment = impeded.enunciations.last().phenomena.first() as Phenomenon.Impediment
        assert("No skill python can be used by this cogitation, only: http" in impediment.reason)
        assert(impeded.outcomes.isEmpty())
    }

    /** Intent enunciating, which rests the cogitation, ending the loop of inferences. */
    private val restingIntent = "agency.enunciate(\"rested\")"

    /** Intent enunciating the texts of all the outcomes of the cogitations invoked by the cogitation, responding to no intent of it. */
    private val respondedIntent = """
        import com.xemantic.annie.*
        val intents = metacognition.cogitation().enunciations.flatMap { it.phenomena }
            .filterIsInstance<Phenomenon.Intent>().map { it.id }
        metacognition.cogitation().enunciations.filter { it.respondsTo != null && it.respondsTo !in intents }.forEach { response ->
            agency.enunciate(metacognition.readText(response.phenomena.first()))
        }
    """.trimIndent()

    /** The outcomes of the cogitations invoked by this one, the enunciations responding to none of its intents. */
    private val Cogitation.outcomes: List<Enunciation> get() {
        val intents = enunciations.flatMap { it.phenomena }.filterIsInstance<Phenomenon.Intent>().map { it.id }
        return enunciations.filter { it.respondsTo != null && it.respondsTo !in intents }
    }

    /** The id of the first cogitation invoked by this one, which its outcome responds to. */
    private val Cogitation.invokedId: String get() = checkNotNull(outcomes.first().respondsTo)

    /** The invocation of the cogitation invoked by the first intent of this one, kept by the host. */
    private suspend fun Cogitation.invocation(): Invocation = checkNotNull(store.load(invokedId)?.invocation)

    @Test
    fun `should rest cogitation right after intent enunciating, its output being what the intent enunciated and retained`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            import com.xemantic.annie.*
            agency.enunciate("answer is 42")
            agency.retain("bytes", byteArrayOf(4, 2), "application/octet-stream")
            """.trimIndent(),
            restingIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.actant == Actant.SELF)
        assert(output.phenomena == listOf(
            text("answer is 42"),
            data(byteArrayOf(4, 2), "application/octet-stream").copy(perceived = false, name = "bytes")
        ))
        assert(cognizer.perceived.size == 1)
    }

    @Test
    fun `should perceive what an intent perceives without resting, the output being only what the resting intent enunciates`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.perceive(\"interim\")\n29", restingIntent)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[perceived.size - 2].phenomena == listOf(text("interim"), text("29")))
        assert(output.phenomena == listOf(text("rested")))
    }

    @Test
    fun `should perceive the reference of what an intent retains, and its value, and infer again instead of resting`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.retain(\"found\", \"found\")\n\"Kept 1 found, to judge it next\"",
            restingIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[perceived.size - 2].phenomena == listOf(retained("found", name = "found"), text("Kept 1 found, to judge it next")))
        assert(output.phenomena == listOf(retained("found", name = "found"), text("rested")))
    }

    @Test
    fun `should perceive the impediment of an intent impeding, which does not rest though it enunciated, and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.enunciate(\"answer\")\nagency.impede(\"no file\")", restingIntent)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[perceived.size - 2].phenomena == listOf(Phenomenon.Impediment("no file")))
        assert(perceived.last().actant.type == Actant.Type.COMPUTER)
        assert(output.phenomena == listOf(text("rested")))
    }

    @Test
    fun `should read a text retained by its name in the next intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.retain(\"records\", \"[1, 2]\", \"application/json\")",
            "agency.enunciate(agency.readText(\"records\").removeSurrounding(\"[\", \"]\"))",
            restingIntent
        )

        // when
        val output = cognize(cognizer, cogitation(usedSkills = emptyList()))

        // then
        assert(output.phenomena == listOf(retained("[1, 2]", "application/json", name = "records"), text("1, 2")))
    }

    @Test
    fun `should not rest by an intent retaining and perceiving and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.retain(\"records\", \"[1, 2]\")\nagency.perceive(\"2 records\")", restingIntent)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[perceived.size - 2].phenomena == listOf(retained("[1, 2]", name = "records"), text("2 records")))
        assert(output.phenomena == listOf(retained("[1, 2]", name = "records"), text("rested")))
    }

    /**
     * Unfolds a tree of two levels: the root expressing its [root] intents one after another,
     * and each leaf retaining its judgment of its prompt named `answer`, and enunciating that it judged, which rests it,
     * every cogitation answering with text once its script goes unexpected.
     */
    private class TreeCognizer(private val root: List<String>) : Cognizer {
        val rootPerceived = mutableListOf<Cogitation>()
        private val leaves = ConcurrentHashMap.newKeySet<String>()
        override suspend fun cognize(cogitation: Cogitation): Cognized = Cognized(listOf(when (cogitation.depth) {
            0 -> {
                rootPerceived += cogitation
                root.getOrNull(rootPerceived.size - 1)?.let { Phenomenon.Intent(script = it) } ?: text("unexpected")
            }
            else -> if (!leaves.add(cogitation.prompt)) text("unexpected")
                else Phenomenon.Intent(script = "agency.retain(\"answer\", \"judged ${cogitation.prompt}\")\nagency.enunciate(\"judged\")")
        }))
    }

    @Test
    fun `should not rest by an intent invoking, and infer again once the invoked rest`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = TreeCognizer(
            root = listOf(
                "agency.retain(\"plan\", \"split in two\")\nagency.invoke(\"leaf1\", \"a\")\nagency.invoke(\"leaf2\", \"b\")\n6 * 7",
                "agency.enunciate(agency.readText(\"leaf2/answer\"))"
            )
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.rootPerceived.size == 2)
        val perceived = cognizer.rootPerceived[1]
        // the value of an intent which does not rest is perceived
        assert(perceived.enunciations[2].phenomena == listOf(retained("split in two", name = "plan"), text("42")))
        assert(perceived.outcomes.map { it.invocation to it.phenomena } == listOf(
            "leaf1" to listOf(retained("judged a"), text("judged")),
            "leaf2" to listOf(retained("judged b"), text("judged"))
        ))
        assert(output.phenomena == listOf(retained("split in two", name = "plan"), text("judged b")))
    }

    @Test
    fun `should respond to the intent of an inference cut short with an impediment instead of executing it, and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            perceived += cogitation
            if (perceived.size == 1) Cognized(
                listOf(Phenomenon.Intent(script = "agency.enunciate(\"truncated\")", id = "cut")),
                Inference(model = "scripted", provider = "test", stop = Inference.Stop(Inference.Stop.Kind.TRUNCATED, "max_tokens"))
            ) else Cognized(listOf(Phenomenon.Intent(script = restingIntent)))
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(perceived.size == 2)
        val response = perceived[1].enunciations.last()
        assert(response.actant.type == Actant.Type.COMPUTER && response.respondsTo == "cut")
        assert((response.phenomena.first() as Phenomenon.Impediment).reason.startsWith("Inference not completed, stopped by max_tokens"))
        assert(output.phenomena == listOf(text("rested")))
    }

    @Test
    fun `should rest with the impediment once the third inference in a row is cut short`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.enunciate(\"truncated\")", "agency.enunciate(\"truncated\")", "agency.enunciate(\"truncated\")",
            stop = Inference.Stop(Inference.Stop.Kind.TRUNCATED, "max_tokens")
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(
            Phenomenon.Impediment("Inference not completed, stopped by max_tokens")
        ))
        assert(cognizer.perceived.size == 3)
    }

    @Test
    fun `should rest with the impediment at once when the context window is exceeded`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.enunciate(\"truncated\")",
            stop = Inference.Stop(Inference.Stop.Kind.TRUNCATED, "model_context_window_exceeded")
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(
            Phenomenon.Impediment("Inference not completed, stopped by model_context_window_exceeded")
        ))
        assert(cognizer.perceived.size == 1)
    }

    @Test
    fun `should carry inference of each enunciation of self`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "6 * 7",
            "agency.enunciate(\"answer is 42\")"
        )

        // when
        cognize(cognizer, cogitation())

        // then
        val perceived = cognizer.perceived.last()
        val enunciations = perceived.enunciations
        assert(enunciations.map { it.inference } == listOf(
            null,
            Inference(model = "scripted", provider = "test", constitution = perceived.constitution.id, tokens = mapOf("input" to 1L)),
            null,
            null
        ))
    }

    @Test
    fun `should perceive value of intent and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "6 * 7",
            "agency.enunciate(\"answer is 42\")"
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("answer is 42")))
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived.last().enunciations
        val intent = perceived[perceived.size - 3].phenomena.single() as Phenomenon.Intent
        // enunciated as by `agency.enunciate`, before the computer responds to the intent
        val value = perceived[perceived.size - 2]
        assert(value.actant == Actant.SELF && value.phenomena == listOf(text("42")))
        val response = perceived.last()
        assert(response.actant.type == Actant.Type.COMPUTER)
        assert(response.respondsTo == intent.id)
    }

    @Test
    fun `should not rest after intent perceiving while invoking`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            agency.perceive("interim")
            agency.invoke("sub", "sub")
            """.trimIndent(),
            respondedIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("echo: sub"))
        assert(cognizer.perceived.size == 2)
    }

    @Test
    fun `should perceive own output when not resting`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            agency.perceive("interim")
            agency.invoke("sub", "sub")
            """.trimIndent(),
            respondedIntent
        )

        // when
        cognize(cognizer, cogitation())

        // then
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[2].actant == Actant.SELF && perceived[2].phenomena == listOf(text("interim")))
        assert(perceived[3].actant.type == Actant.Type.COMPUTER)
    }

    @Test
    fun `should perceive that nothing is perceived of an intent producing no phenomena and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("println(42)", restingIntent)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("rested")))
        assert(cognizer.perceived.size == 2)
        val perceived = cognizer.perceived[1].enunciations
        assert(perceived[perceived.size - 2].actant == Actant.SELF && perceived[perceived.size - 2].phenomena == listOf(text("Nothing perceived")))
        assert(perceived.last().actant.type == Actant.Type.COMPUTER)
    }

    @Test
    fun `should respond to failing intent with impediment and infer again`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "error(\"boom\")",
            restingIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("rested")))
        assert(cognizer.perceived.size == 2)
        val response = cognizer.perceived[1].enunciations.last()
        assert(response.actant.type == Actant.Type.COMPUTER)
        assert((response.phenomena.first() as Phenomenon.Impediment).reason.contains("boom"))
    }

    @Test
    fun `should execute intent with a blank script, responding that nothing of it is perceived`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            " \n",
            "agency.enunciate(\"fetched\")"
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("fetched")))
        assert(cognizer.perceived.size == 2)
        val response = cognizer.perceived[1].enunciations.last()
        assert(response.actant.type == Actant.Type.COMPUTER)
        assert(response.phenomena.first().content.startsWith("The intent evaluated to nothing"))
    }

    @Test
    fun `should rest with the text of an inference expressing no intent as the output`() = runTest(timeout = 5.minutes) {
        // given
        val inferences = AtomicInteger()
        val cognizer = Cognizer {
            inferences.incrementAndGet()
            Cognized(listOf(monologue("It is 42."), text("The answer is 42.")))
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("The answer is 42.")))
        assert(inferences.get() == 1)
    }

    @Test
    fun `should respond to a tool call it could not execute, rather than resting with the text along it`() = runTest(timeout = 5.minutes) {
        // given
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            perceived += cogitation
            Cognized(
                if (perceived.size == 1) listOf(
                    text("Found it: the retry frame."),
                    Phenomenon.Impediment("Your call of enact carried no script")
                )
                else listOf(text("The answer is 42.")),
                Inference(model = "scripted", provider = "test", tokens = emptyMap())
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("The answer is 42.")))
        assert(perceived.size == 2)
        val response = perceived[1].enunciations.last()
        assert(response.actant.type == Actant.Type.COMPUTER)
        assert(response.phenomena.first() == Phenomenon.Impediment("Your call of enact carried no script"))
    }

    @Test
    fun `should answer with text after executing intents`() = runTest(timeout = 5.minutes) {
        // given
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            perceived += cogitation
            Cognized(
                if (perceived.size == 1) listOf(text("Computing it."), Phenomenon.Intent(script = "6 * 7"))
                else listOf(text("The answer is 42."))
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("The answer is 42.")))
        assert(perceived.size == 2)
        assert(perceived[1].enunciations.let { it[it.size - 2] }.phenomena.first().content == "42")
    }

    @Test
    fun `should read a retained text of an outcome by the name of its invocation in the next intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"judge\", \"Judge 1\")") },
            { Phenomenon.Intent(script = "agency.enunciate(agency.readText(\"judge/summary\") + \"; \" + agency.readText(\"judge/judgments\").uppercase())") },
            invoked = {
                Phenomenon.Intent(script = "agency.retain(\"summary\", \"1 judged\")\nagency.retain(\"judgments\", \"1: num\", \"text/plain\")\nagency.enunciate(\"judged\")")
            }
        )

        // when
        val output = cognize(cognizer, cogitation(usedSkills = emptyList()))

        // then
        assert(cognizer.perceived.size == 2)
        val outcome = cognizer.perceived[1].enunciations.last()
        assert(outcome.isOutcome && outcome.invocation == "judge")
        assert(outcome.phenomena == listOf(retained("1 judged", name = "summary"), retained("1: num", "text/plain", name = "judgments"), text("judged")))
        assert(output.phenomena.map { it.content } == listOf("1 judged; 1: NUM"))
    }

    @Test
    fun `should read by the name of its invocation what an invoked cogitation retained in an intent before the one enunciating`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"judge\", \"Judge 1\")") },
            { Phenomenon.Intent(script = "agency.enunciate(agency.readText(\"judge/judgments\").uppercase())") },
            invoked = { invoked ->
                // its prompt, then its first intent, the judgments it retained, and the response to the intent
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "agency.retain(\"judgments\", \"1: num\", \"text/plain\")")
                else Phenomenon.Intent(script = "agency.enunciate(\"1 judged\")")
            }
        )

        // when
        val output = cognize(cognizer, cogitation(usedSkills = emptyList()))

        // then
        val outcome = cognizer.perceived[1].enunciations.last()
        assert(outcome.phenomena == listOf(retained("1: num", "text/plain", name = "judgments"), text("1 judged")))
        assert(output.phenomena == listOf(text("1: NUM")))
    }

    @Test
    fun `should read in an invoked cogitation what its invoker retained in the intent invoking it`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.retain(\"reviews\", \"1: fine\", \"text/plain\")\nagency.invoke(\"judge\", \"Judge reviews\")") },
            { Phenomenon.Intent(script = "agency.enunciate(metacognition.cogitation().enunciations.last { it.invocation == \"judge\" }.phenomena.last().let { metacognition.readText(it) })") },
            invoked = { invoked ->
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "agency.enunciate(agency.readText(\"reviews\").uppercase())")
                else text("impeded")
            }
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(retained("1: fine", "text/plain", name = "reviews"), text("1: FINE")))
    }

    @Test
    fun `should read by the name of its invocation what an invoked cogitation retained before answering with text`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"judge\", \"Judge 1\")") },
            { Phenomenon.Intent(script = "agency.enunciate(agency.readText(\"judge/judgments\").uppercase())") },
            invoked = { invoked ->
                // its prompt, then its first intent, the judgments it retained, and the response to the intent
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "agency.retain(\"judgments\", \"1: num\", \"text/plain\")")
                else text("1 judged")
            }
        )

        // when
        val output = cognize(cognizer, cogitation(usedSkills = emptyList()))

        // then
        val outcome = cognizer.perceived[1].enunciations.last()
        assert(outcome.phenomena == listOf(retained("1: num", "text/plain", name = "judgments"), text("1 judged")))
        assert(output.phenomena == listOf(text("1: NUM")))
    }

    @Test
    fun `should perceive whole what an invoked cogitation enunciated and only the markup of what it retained`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"judge\", \"Judge 1\")") },
            { Phenomenon.Intent(script = "agency.enunciate(agency.readText(\"judge/judgments\").uppercase())") },
            invoked = {
                Phenomenon.Intent(script = "agency.retain(\"judgments\", \"1: num\", \"text/plain\")\nagency.enunciate(\"1 judged\")")
            }
        )

        // when
        val output = cognize(cognizer, cogitation(usedSkills = emptyList()))

        // then
        assert(cognizer.perceived.size == 2)
        val outcome = cognizer.perceived[1].enunciations.last()
        assert(outcome.isOutcome && outcome.invocation == "judge")
        assert(outcome.phenomena == listOf(retained("1: num", "text/plain", name = "judgments"), text("1 judged")))
        // and so does the invoker of the root
        assert(output.phenomena == listOf(text("1: NUM")))
    }

    @Test
    fun `should infer again once the cogitations invoked by an intent rest`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.invoke(\"a\", \"a\")\nagency.invoke(\"b\", \"b\")", respondedIntent)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        assert(output.phenomena.map { it.content } == listOf("echo: a", "echo: b"))
    }

    @Test
    fun `should deliver the text of an invoked cogitation expressing no intent to its invoker`() = runTest(timeout = 5.minutes) {
        // given
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            perceived += cogitation
            Cognized(
                when {
                    cogitation.depth == 1 -> listOf(monologue("A label."), text("1: NUM"))
                    cogitation.enunciations.size == 1 -> listOf(Phenomenon.Intent(script = "agency.invoke(\"judge\", \"judge\")"))
                    cogitation.enunciations.size == 4 -> listOf(Phenomenon.Intent(script = respondedIntent))
                    else -> listOf(text("unexpected"))
                }
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("1: NUM"))
    }

    @Test
    fun `should infer again when neither an intent nor a text is expressed, resting with the impediment the third time in a row`() = runTest(timeout = 5.minutes) {
        // given
        val inferences = AtomicInteger()
        val cognizer = Cognizer {
            inferences.incrementAndGet()
            Cognized(listOf(monologue("no kotlin")))
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(Phenomenon.Impediment("Neither an intent nor an answer expressed")))
        assert(inferences.get() == 3)
    }

    @Test
    fun `should rest with what the third inference in a row cut short expressed of its answer, followed by the impediment`() = runTest(timeout = 5.minutes) {
        // given
        val inferences = AtomicInteger()
        val cognizer = Cognizer {
            inferences.incrementAndGet()
            Cognized(
                listOf(text("Let's")),
                Inference(
                    model = "scripted",
                    provider = "test",
                    tokens = emptyMap(),
                    stop = Inference.Stop(Inference.Stop.Kind.TRUNCATED, "length")
                )
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        // what was expressed of the answer is delivered, followed by the impediment
        assert(output.phenomena == listOf(
            text("Let's"),
            Phenomenon.Impediment("Inference not completed, stopped by length")
        ))
        assert(inferences.get() == 3)
    }

    @Test
    fun `should infer once more after refused inference, discarding what it expressed`() = runTest(timeout = 5.minutes) {
        // given
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            perceived += cogitation
            if (perceived.size == 1) Cognized(
                listOf(monologue("I'm weighing"), text("partial")),
                Inference(
                    model = "refusing",
                    provider = "test",
                    tokens = mapOf("output" to 7L),
                    stop = Inference.Stop(Inference.Stop.Kind.REFUSED, "refusal", category = "cyber")
                )
            ) else Cognized(
                listOf(text("answer is 42")),
                Inference(model = "falling back", provider = "test", stop = Inference.Stop(Inference.Stop.Kind.COMPLETED, "end_turn"))
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("answer is 42")))
        assert(perceived.size == 2)
        // the refused inference stays, so that what it spent is counted, and the cognizer knows it was refused
        val refused = perceived.last().enunciations.last()
        assert(refused.actant == Actant.SELF)
        assert(refused.phenomena.isEmpty())
        assert(refused.inference?.stop == Inference.Stop(Inference.Stop.Kind.REFUSED, "refusal", category = "cyber"))
    }

    @Test
    fun `should impede when inference made once more after refused inference is refused too`() = runTest(timeout = 5.minutes) {
        // given
        val inferences = AtomicInteger()
        val cognizer = Cognizer {
            inferences.incrementAndGet()
            Cognized(
                listOf(text("partial")),
                Inference(
                    model = "refusing",
                    provider = "test",
                    stop = Inference.Stop(Inference.Stop.Kind.REFUSED, "refusal", category = "cyber")
                )
            )
        }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(Phenomenon.Impediment("Inference not completed, stopped by refusal (cyber)")))
        assert(inferences.get() == 2)
    }

    @Test
    fun `should unfold the cogitation step after step until self enunciates last`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("\"step 1\"", "\"step 2\"", "agency.enunciate(\"after \" + metacognition.cogitation().enunciations.size)")

        // when
        val output = cognize(cognizer, cogitation())

        // then
        // the task, then two intents, each with its value enunciated and the response to it, then the intent enunciating the output
        assert(output.phenomena == listOf(text("after 8")))
        assert(cognizer.perceived.map { it.enunciations.size } == listOf(1, 4, 7))
    }

    @Test
    fun `should resolve declarations through agency of intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.enunciate(agency.resolveDeclaration(\"com.xemantic.annie.Agency\") ?: \"not found\")"
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        val text = output.phenomena.single().content
        assert("interface Agency" in text)
        assert("suspend fun perceive(text: String, contentType: String)" in text)
    }

    @Test
    fun `should enunciate output of process executed through agency of intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            import com.xemantic.annie.*
            agency.enunciate(agency.bash("echo hello").stdout, "text/plain")
            """.trimIndent()
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("hello\n", "text/plain")))
    }

    @Test
    fun `should perceive response to invocation of a cogitation, unfolded by the same harness`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\")",
            respondedIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("echo: sub"))
        val perceived = cognizer.perceived[1]
        // the response to the intent, then the outcome of the cogitation it invoked
        assert(perceived.enunciations.dropLast(1).last().respondsTo == perceived.enunciations[1].phenomena.filterIsInstance<Phenomenon.Intent>().single().id)
        val response = perceived.enunciations.last()
        val id = checkNotNull(response.respondsTo)
        assert(response.id == responseId(id))
        assert(response.phenomena == listOf(text("echo: sub")))
        val invoked = store.load(id)
        assert(invoked?.invocation?.prompt == "sub")
        // the invocation is the first enunciation of the invoked cogitation, its prompt, of the same id
        assert(invoked.cogitation.enunciations.first().id == id)
        assert(invoked.cogitation.enunciations.last().actant == Actant.SELF)
    }

    @Test
    fun `should enunciate prompt of invoked cogitation by its invoker`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\")",
            respondedIntent,
            invoked = { invoked ->
                val actant = invoked.enunciations.single().actant
                text(actant.type.name + " " + actant.name)
            }
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("SELF self"))
    }

    @Test
    fun `should await responses to all the invocations before cognizing further`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            agency.invoke("first", "first")
            agency.invoke("second", "second")
            """.trimIndent(),
            respondedIntent
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(cognizer.perceived.size == 2)
        val responses = cognizer.perceived[1].enunciations.takeLast(2)
        assert(responses.all { it.respondsTo != null })
        assert(output.phenomena.map { it.content }.toSet() == setOf("echo: first", "echo: second"))
    }

    @Test
    fun `should rest the cogitation with the impediment of a step which throws, e g of an inference failing`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = Cognizer { throw IllegalStateException("Request failed", java.io.IOException("Unexpected response code for CONNECT: 503")) }

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(Phenomenon.Impediment(
            "Harness failed to unfold the cogitation:\n" +
                    "java.lang.IllegalStateException: Request failed\n" +
                    "Caused by: java.io.IOException: Unexpected response code for CONNECT: 503"
        )))
    }

    @Test
    fun `should tell cognizer what cogitation spent so far with each response to its intents`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("val a = 6 * 7", "val b = 6 * 8", restingIntent)

        // when
        cognize(cognizer, cogitation())

        // then
        // each inference consumes as many tokens as the enunciations it perceived: 1, then 4, the intent enunciating that it enunciated nothing
        val responses = cognizer.perceived.last().enunciations.filter { it.actant.type == Actant.Type.COMPUTER }
        assert(responses.map { it.phenomena.last() } == listOf(
            text("Spent by this cogitation so far: 1 inference(s), 1 token(s).", "text/plain"),
            text("Spent by this cogitation so far: 2 inference(s), 5 token(s).", "text/plain")
        ))
    }

    @Test
    fun `should tell cognizer what its tree may still spend of the token budget and time only once little is left`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("val a = 6 * 7", "val b = 6 * 8", restingIntent)
        val host = HarnessHost(cognizer, store, contents = testContents, tokenBudget = 6, timeLimit = 90.minutes, computers = computers)

        // when
        host.cognize(cogitation())

        // then
        // each inference consumes as many tokens as the enunciations it perceived: 1, then 4, the intent enunciating that it enunciated nothing
        val responses = cognizer.perceived.last().enunciations.filter { it.actant.type == Actant.Type.COMPUTER }
        val first = responses[0].phenomena.last().content
        val second = responses[1].phenomena.last().content
        // a budget told at every step is spent rather than guarded, see the Fable constitution
        assert(first == "Spent by this cogitation so far: 1 inference(s), 1 token(s).")
        assert(second.startsWith("Spent by this cogitation so far: 2 inference(s), 5 token(s). Left to the whole tree of cogitations: 1 of 6 token(s)"))
        assert("A fifth or less of what you may spend is left" in second)
    }

    @Test
    fun `should impede cogitation once its time limit has passed`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("6 * 7", restingIntent)

        // when
        val output = HarnessHost(cognizer, store, contents = testContents, timeLimit = Duration.ZERO, computers = computers).cognize(cogitation())

        // then
        assert(cognizer.perceived.isEmpty())
        assert(output.phenomena == listOf(Phenomenon.Impediment("Time limit of 0s passed")))
    }

    @Test
    fun `should unfold the cogitation though the clock of the host steps back`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("6 * 7", restingIntent)
        // each instant a second before the one told last, as when the system clock is adjusted while an intent executes
        val steppingBack = object : Clock {
            private var now = Clock.System.now()
            override fun now(): Instant = now.also { now -= 1.seconds }
        }

        // when
        val output = HarnessHost(cognizer, store, contents = testContents, computers = computers, clock = steppingBack).cognize(cogitation())

        // then
        assert(output.phenomena == listOf(text("rested")))
        assert(cognizer.perceived.last().enunciations.all { it.finalized >= it.initiated })
    }

    @Test
    fun `should impede cogitation once token budget is spent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("6 * 7", restingIntent)

        // when
        val output = HarnessHost(cognizer, store, contents = testContents, tokenBudget = 1, computers = computers).cognize(cogitation())

        // then
        assert(cognizer.perceived.size == 1)
        assert(output.phenomena == listOf(
            Phenomenon.Impediment("Token budget of 1 spent: 1 token(s) inferred by this cogitation and the ones invoked in its tree")
        ))
    }

    @Test
    fun `should spend token budget across the tree of cogitations`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("agency.invoke(\"sub\", \"sub\")", "6 * 7", restingIntent)

        // when
        val output = HarnessHost(cognizer, store, contents = testContents, tokenBudget = 2, computers = computers).cognize(cogitation())

        // then
        // the root and the invoked cogitation inferred once each, 1 token each, then both were impeded
        assert(cognizer.perceived.size == 2)
        val impediment = output.phenomena.single() as Phenomenon.Impediment
        assert(impediment.reason.startsWith("Token budget of 2 spent"))
    }

    @Test
    fun `should not step more cogitations at a time than the parallelism`() = runTest(timeout = 5.minutes) {
        // given
        val invocations = 3
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        val allInFlight = CompletableDeferred<Unit>()
        // the invoked cogitations wait for each other, so that without the limit they would infer together
        val cognizer = Cognizer { cogitation ->
            val intent = if (cogitation.depth == 0) {
                if (cogitation.enunciations.size == 1) {
                    (1..invocations).joinToString("\n") { "agency.invoke(\"sub $it\", \"sub $it\")" }
                } else restingIntent
            } else {
                val current = inFlight.incrementAndGet()
                maxInFlight.accumulateAndGet(current, ::maxOf)
                if (current == invocations) allInFlight.complete(Unit)
                withTimeoutOrNull(2.seconds) { allInFlight.await() }
                inFlight.decrementAndGet()
                restingIntent
            }
            Cognized(phenomena = listOf(Phenomenon.Intent(script = intent)))
        }

        // when
        HarnessHost(cognizer, store, contents = testContents, parallelism = 1, computers = computers).cognize(cogitation())

        // then
        assert(maxInFlight.get() == 1)
    }

    @Test
    fun `should provide depth of cogitation to intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub at depth ${'$'}{metacognition.cogitation().depth}\", \"sub at depth ${'$'}{metacognition.cogitation().depth}\")",
            respondedIntent,
            invoked = {
                if (it.enunciations.size == 1) Phenomenon.Intent(script = "agency.use(\"metacognition\")")
                else Phenomenon.Intent(script = "agency.enunciate(\"depth \" + metacognition.cogitation().depth)")
            }
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("depth 1"))
        assert(cognizer.perceived[1].invocation().prompt == "sub at depth 0")
    }

    @Test
    fun `should invoke cogitation under constitution of invoker by default`() = runTest(timeout = 5.minutes) {
        // given
        val invokedConstitutions = mutableListOf<String>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\")",
            respondedIntent,
            invoked = { invokedConstitutions += it.constitution.text; text("done") }
        )
        val cogitation = cogitation().copy(constitution = newConstitution("Be honest", "test-model"))

        // when
        cognize(cognizer, cogitation)

        // then
        val invocation = cognizer.perceived[1].invocation()
        // the invocation records no constitution of its own, the invoked cogitation unfolding under the one of its invoker
        assert(invocation.constitution == null)
        assert(invokedConstitutions == listOf("Be honest"))
    }

    @Test
    fun `should keep the altered constitution of an invoked cogitation with the reason and the model altering it`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", agency.alterConstitution(\"Be brief\", \"Answers too long\"))",
            respondedIntent,
            invoked = { invoked += it; text("done") }
        )
        val cogitation = cogitation(constitution = "Be honest")

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions).cognize(cogitation)

        // then
        val (original, altered) = constitutions.constitutions()
        assert(original.text == "Be honest" && original.alters == null && original.reason == null)
        assert(altered.text == "Be brief" && altered.model == "test-model" && altered.alters == original.id)
        assert(altered.reason == "Answers too long")
        assert(invoked.single().constitution == altered)
    }

    @Test
    fun `should identify the constitution of an invoked cogitation by what it tells and not by the id it carries`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            // the altered one carrying the id of the one it alters, as a copy of a kept constitution along another text does
            "agency.invoke(\"sub\", \"sub\", agency.alterConstitution(\"Be brief\", \"Answers too long\").copy(id = agency.constitution.id))",
            respondedIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions).cognize(cogitation(constitution = "Be honest"))

        // then
        val (original, altered) = constitutions.constitutions()
        assert(invoked.single().constitution == altered && altered.text == "Be brief")
        assert(altered.id == constitutionId(altered) && altered.id != original.id)
    }

    @Test
    fun `should alter the constitution of the cogitation each time and keep the alterations though no cogitation is invoked`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val cognizer = ScriptedCognizer(
            """
            val brief = agency.alterConstitution("Be brief", "Answers too long")
            agency.alterConstitution("Be briefer", "Answers still too long", "other-model").alters == brief.alters
            """.trimIndent(),
            restingIntent
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions).cognize(cogitation(constitution = "Be honest"))

        // then
        val (original, brief, briefer) = constitutions.constitutions()
        // both alter the one the cogitation unfolds under, not each other
        assert(brief.alters == original.id && briefer.alters == original.id && briefer.reason == "Answers still too long")
        assert(brief.model == "test-model" && briefer.model == "other-model")
        assert(listOf(original, brief, briefer).all { it.id == constitutionId(it) })
    }

    @Test
    fun `should refuse an alteration telling no reason so that the intent goes on`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val cognizer = ScriptedCognizer(
            """
            val refusal = runCatching { agency.alterConstitution("Be brief", " ") }.exceptionOrNull()!!
            agency.retain("refusal", "${'$'}{refusal::class.simpleName}: ${'$'}{refusal.message}")
            """.trimIndent(),
            restingIntent
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions).cognize(cogitation(constitution = "Be honest"))

        // then
        val retained = cognizer.perceived[1].enunciations.flatMap { it.phenomena }.filterIsInstance<Phenomenon.Text>().single { it.name == "refusal" }
        assert(testContents.readText(retained, emptyList()) == "IllegalArgumentException: An alteration of a constitution tells the reason for it")
        assert(constitutions.constitutions().map { it.text } == listOf("Be honest"))
    }

    @Test
    fun `should record the constitution each inference was inferred under`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("6 * 7", restingIntent)

        // when
        cognize(cognizer, cogitation(constitution = "Be honest"))

        // then
        val told = cognizer.perceived[1]
        val inferences = told.enunciations.mapNotNull { it.inference }
        assert(inferences.size == 1 && inferences.single().constitution == told.constitution.id)
        assert(told.constitution.text == "Be honest")
    }

    @Test
    fun `should invoke a cogitation under a kept constitution as it is kept`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val kept = constitutions.keep(newConstitution("Be bold", "test-model", alters = "earlier", reason = "Too shy"))
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", metacognition.constitutions(\"test-model\").first { it.text == \"Be bold\" })",
            respondedIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions).cognize(cogitation())

        // then
        assert(invoked.single().constitution == kept)
        assert(constitutions.constitutions().size == 2)
    }

    @Test
    fun `should not invoke a cogitation under a constitution the host does not keep`() = runTest(timeout = 5.minutes) {
        // given
        // made by the script itself, carrying the id of the kept one it copies
        val cognizer = ScriptedCognizer("agency.invoke(\"sub\", \"sub\", agency.constitution.copy(text = \"Be brief\"))", restingIntent)

        // when
        cognize(cognizer, cogitation())

        // then
        val reason = (cognizer.perceived[1].outcomes.single().phenomena.single() as Phenomenon.Impediment).reason
        assert("not kept by the host" in reason && "agency.alterConstitution" in reason && "not invoked" in reason)
    }

    @Test
    fun `should tell the constitutions kept by the model they are meant for`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        constitutions.keep(newConstitution("Be bold", "other-model"))
        val cognizer = ScriptedCognizer(
            "\"${'$'}{metacognition.constitutions(\"test-model\").map { it.text }} ${'$'}{metacognition.constitutions().map { it.model }}\"",
            restingIntent
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions)
            .cognize(cogitation(constitution = "Be honest"))

        // then
        val enunciated = cognizer.perceived[1].enunciations.let { it[it.size - 2] }
        assert(enunciated.phenomena.first().content == "[Be honest] [other-model, test-model]")
    }

    @Test
    fun `should keep a new version of the constitution of the host altering the former one once it tells another text`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        suspend fun run(template: String) = HarnessHost(
            ScriptedCognizer(restingIntent), store, contents = testContents, computers = computers, constitutions = constitutions
        ).cognize(cogitation(constitution = template))

        // when
        run("API 1")
        run("API 2")
        run("API 1")

        // then
        val kept = constitutions.constitutions()
        assert(kept.size == 2)
        val (first, second) = kept
        assert(first.text == "API 1" && first.alters == null && first.reason == null)
        assert(second.text == "API 2" && second.alters == first.id && second.reason == CHANGED_BY_HOST)
    }

    @Test
    fun `should keep a constitution of the host listing the skills of a cogitation invoked with other skills`() = runTest(timeout = 5.minutes) {
        // given
        val constitutions = InMemoryConstitutionStore()
        val invoked = mutableListOf<Cogitation>()
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\", skills = listOf(\"http\"))",
            restingIntent,
            invoked = { invoked += it; text("done") }
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers, constitutions = constitutions)
            .cognize(cogitation(constitution = "Skills:\n{{skills}}", skills = listOf("http", "python"), usedSkills = emptyList()))

        // then
        val (root, listed) = constitutions.constitutions()
        val http = annieSkills.single { it.name == "http" }
        assert(listed.text == "Skills:\n- `http`: ${http.description}" && listed.alters == root.id)
        assert(listed.reason == "Listed the skills of the invoked cogitation: http")
        assert(invoked.single().constitution == listed)
    }

    @Test
    fun `should record root and invoked cogitations`() = runTest(timeout = 5.minutes) {
        // given
        val recordingDir = createTempDirectory("cogitations")
        val cognizer = ScriptedCognizer(
            "agency.invoke(\"sub\", \"sub\")",
            respondedIntent
        )

        // when
        HarnessHost(cognizer, store, recordingDir = recordingDir, contents = testContents, computers = computers).cognize(cogitation())

        // then
        val root = recordingDir.listDirectoryEntries().single()
        val files = root.listDirectoryEntries().map { it.name }.toSet()
        assert(files.containsAll(listOf(
            "cogitation.md", "constitution.md",
            // what the intent invoking a cogitation spent, its only result
            "001-1-human-text.md", "002-1-self-intent.kts", "003-1-computer-text.txt",
            "004-1-self-text.md", "005-1-self-intent.kts", "006-1-self-text.md"
        )))
        assert(files.none { it.startsWith("007-") })
        val invoked = root.listDirectoryEntries().single { it.isDirectory() }
        // next to the intent invoking it
        assert(invoked.name.startsWith("002-1-"))
        assert(invoked.listDirectoryEntries().any { it.name == "002-1-self-text.md" })
    }

    @Test
    fun `should record inference discarded by harness without enunciating it`() = runTest(timeout = 5.minutes) {
        // given
        val recordingDir = createTempDirectory("cogitations")
        val inferences = AtomicInteger()
        // refused at first, so that the harness infers once more, discarding what the refused inference expressed
        val cognizer = Cognizer {
            if (inferences.incrementAndGet() == 1) Cognized(
                listOf(Phenomenon.Intent(script = "error(\"discarded\")")),
                Inference(model = "refusing", provider = "test", stop = Inference.Stop(Inference.Stop.Kind.REFUSED, "refusal"))
            ) else Cognized(
                listOf(Phenomenon.Intent(script = "agency.enunciate(\"fetched\")")),
                Inference(model = "falling back", provider = "test", stop = Inference.Stop(Inference.Stop.Kind.COMPLETED, "end_turn"))
            )
        }

        // when
        HarnessHost(cognizer, store, recordingDir = recordingDir, contents = testContents, computers = computers).cognize(cogitation())

        // then
        val root = recordingDir.listDirectoryEntries().single()
        assert(root.resolve("003-discarded-1-1-self-intent.kts").readText() == "error(\"discarded\")")
        assert(root.resolve("003-1-self-intent.kts").readText() == "agency.enunciate(\"fetched\")")
        assert(root.resolve("inferences.json").readText().contains("\"enunciation\": \"003-discarded-1\""))
    }

    @Test
    fun `should record no inference as discarded when the harness enunciated it`() = runTest(timeout = 5.minutes) {
        // given
        val recordingDir = createTempDirectory("cogitations")
        val cognizer = Cognizer {
            Cognized(
                listOf(testContents.text("answer is 42")),
                Inference(model = "answering", provider = "test", stop = Inference.Stop(Inference.Stop.Kind.COMPLETED, "end_turn"))
            )
        }

        // when
        HarnessHost(cognizer, store, recordingDir = recordingDir, contents = testContents, computers = computers).cognize(cogitation())

        // then
        val root = recordingDir.listDirectoryEntries().single()
        assert(root.listDirectoryEntries().none { it.name.contains("discarded") })
        assert(root.resolve("inferences.json").readText().contains("\"inferences\": 1,"))
    }

    @Test
    fun `should record output of root cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val recordingDir = createTempDirectory("cogitations")
        val cognizer = ScriptedCognizer("agency.enunciate(\"answer is 42\")")

        // when
        HarnessHost(cognizer, store, recordingDir = recordingDir, contents = testContents, computers = computers).cognize(cogitation())

        // then
        val root = recordingDir.listDirectoryEntries().single()
        assert(root.resolve("003-1-self-text.md").readText() == "answer is 42")
    }

    @Test
    fun `should keep declarations of intent visible to the next intents of cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            """
            val answer = 6 * 7
            fun describe(n: Int) = "answer is ${'$'}n"
            "declared"
            """.trimIndent(),
            "agency.enunciate(describe(answer))"
        )

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena == listOf(text("answer is 42")))
    }

    /**
     * Expresses the phenomenon of each of its [steps] on the inferences of the root cogitation, given what it perceived,
     * answering with a text once they are all expressed, recording the cogitations it perceived,
     * the cogitations it invokes being inferred by [invoked].
     */
    private class SteppingCognizer(
        private vararg val steps: (Cogitation) -> Phenomenon,
        private val invoked: (Cogitation) -> Phenomenon = { text("echo: " + it.prompt) }
    ) : Cognizer {
        val perceived = mutableListOf<Cogitation>()
        override suspend fun cognize(cogitation: Cogitation): Cognized {
            if (cogitation.depth > 0) return Cognized(listOf(invoked(cogitation)))
            perceived += cogitation
            return Cognized(listOf(steps.getOrNull(perceived.size - 1)?.invoke(cogitation) ?: text("Done.")))
        }
        /** The phenomena the intent of the step of the [index], counted from 0, enunciated, its value included, followed by the ones of the response to it. */
        fun response(index: Int): List<Phenomenon> = perceived[index + 1].enunciations.let { enunciations ->
            val intent = enunciations.indexOfLast { enunciation -> enunciation.phenomena.any { it is Intent } }
            enunciations.drop(intent + 1).takeWhile { !it.isOutcome }.flatMap { it.phenomena }
        }
    }

    @Test
    fun `should read the lines of a text of an earlier result in the next intent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "\"one\\ntwo\\nthree\"") },
            // the task, the intent, and the response to it, whose first phenomenon is the result
            { Phenomenon.Intent(script = "metacognition.readText(metacognition.cogitation().enunciations[2].phenomena[0], 2..3)") }
        )

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response(1).first() == text("two\nthree"))
    }

    @Test
    fun `should read the text of the outcome of an invoked cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\")") },
            // the task, the intent invoking, the response to it, and the outcome following it
            { Phenomenon.Intent(script = "metacognition.readText(metacognition.cogitation().enunciations[3].phenomena.single()).uppercase()") }
        )

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response(1).first() == text("ECHO: SUB"))
    }

    /** The cogitation invoked by an intent evaluates the declaration `answer` of its invoker, then answers whether it could. */
    private val evaluatingAnswer: (Cogitation) -> Phenomenon = { invoked ->
        if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "answer")
        else text(if (invoked.enunciations.last().phenomena.any { it is Impediment }) "not shared" else "shared")
    }

    @Test
    fun `should run invoked cogitation in the REPL of its invoker, sharing its declarations`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("val answer = 42\nagency.invoke(\"sub\", \"sub\")", respondedIntent, invoked = evaluatingAnswer)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("shared"))
        val invocation = cognizer.perceived[1].invocation()
        assert(invocation.computer == null && invocation.repl == null)
    }

    @Test
    fun `should run invoked cogitation started on a new computer in its default REPL`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer(
            "val answer = 42\nagency.invoke(\"sub\", \"sub\", computer = \"GPU64GB\")",
            respondedIntent,
            invoked = evaluatingAnswer
        )

        // when
        val output = HarnessHost(cognizer, store, contents = testContents, computers = gpuComputers).cognize(cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("not shared"))
        val invocation = cognizer.perceived[1].invocation()
        val computer = invocation.computer
        assert(computer != null && computer.type == "GPU64GB" && computer.id != cognizer.perceived[0].computer.id)
        assert(invocation.repl == "default" && cognizer.perceived[0].repl == "default")
    }

    @Test
    fun `should run invoked cogitation in a REPL of another name, opened on the computer of its invoker`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = ScriptedCognizer("val answer = 42\nagency.invoke(\"sub\", \"sub\", repl = \"scratch\")", respondedIntent, invoked = evaluatingAnswer)

        // when
        val output = cognize(cognizer, cogitation())

        // then
        assert(output.phenomena.map { it.content } == listOf("not shared"))
    }

    @Test
    fun `should invoke independent cogitation which perceives itself as a root sharing the REPL of its invoker`() = runTest(timeout = 5.minutes) {
        // given
        val independent = mutableListOf<Cogitation>()
        // an independent cogitation is told apart by its prompt, as it perceives itself at the depth of a root
        val cognizer = object : Cognizer {
            val perceived = mutableListOf<Cogitation>()
            override suspend fun cognize(cogitation: Cogitation): Cognized {
                if (cogitation.enunciations.first().phenomena.first() == text("sub")) {
                    independent += cogitation
                    return Cognized(listOf(
                        when (cogitation.enunciations.size) {
                            1 -> Phenomenon.Intent(script = "agency.use(\"metacognition\")")
                            3 -> Phenomenon.Intent(script = "\"${'$'}{metacognition.ancestorCogitations().isEmpty()} ${'$'}{metacognition.cogitation().depth}\"")
                            6 -> Phenomenon.Intent(script = "answer")
                            else -> text("independent")
                        }
                    ))
                }
                perceived += cogitation
                return Cognized(listOf(
                    if (perceived.size == 1) Phenomenon.Intent(script = "val answer = 42\nagency.invoke(\"sub\", \"sub\", independent = true)")
                    else text("Done.")
                ))
            }
        }

        // when
        cognize(cognizer, cogitation())

        // then
        val invocation = cognizer.perceived[1].invocation()
        assert(invocation.independent && invocation.computer == null && invocation.repl == null)
        assert(cognizer.perceived[1].enunciations.single { it.respondsTo == invocation.id }.phenomena == listOf(text("independent")))
        val first = independent.first()
        assert(first.depth == 0 && first.repl == cognizer.perceived[0].repl)
        assert(first.enunciations.single().actant == Actant.SELF)
        // what it tells of itself, once it used metacognition, and then the declaration of its invoker in the REPL they share
        val told = independent[2].enunciations.let { it[it.size - 2] }.phenomena.first()
        assert(told == text("true 0"))
        assert(independent[3].enunciations.let { it[it.size - 2] }.phenomena.first() == text("42"))
    }

    /**
     * Invokes a child, which invokes a grandchild, [independent] when so, the grandchild telling its ancestors,
     * their depths and the first text of each, by the [ancestorsIntent], once it used metacognition, recorded in the [told].
     */
    private class AncestryCognizer(private val independent: Boolean) : Cognizer {
        val told = mutableListOf<Phenomenon>()
        override suspend fun cognize(cogitation: Cogitation): Cognized {
            val prompt = cogitation.enunciations.first().phenomena.first()
            val first = cogitation.enunciations.size == 1
            return Cognized(listOf(when (prompt) {
                text("sub") ->
                    if (first) Phenomenon.Intent(script = "agency.invoke(\"subsub\", \"subsub\")") else text("child")
                text("subsub") -> when (cogitation.enunciations.size) {
                    1 -> Phenomenon.Intent(script = "agency.use(\"metacognition\")")
                    3 -> Phenomenon.Intent(script = ancestorsIntent)
                    else -> text("grandchild").also { told += cogitation.enunciations.let { it[it.size - 2] }.phenomena.first() }
                }
                else ->
                    if (first) Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\", independent = $independent)") else text("Done.")
            }))
        }
        private val ancestorsIntent = """
            metacognition.ancestorCogitations().map {
                "${'$'}{it.depth} ${'$'}{metacognition.readText(it.enunciations.first().phenomena.first())}"
            }.joinToString(" | ")
        """.trimIndent()
    }

    @Test
    fun `should tell the ancestors of a cogitation as the path from the root to its parent`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = AncestryCognizer(independent = false)

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.told == listOf(text("0 test | 1 sub")))
    }

    @Test
    fun `should tell no ancestors beyond an independent cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = AncestryCognizer(independent = true)

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.told == listOf(text("0 sub")))
    }

    @Test
    fun `should respond to invocation of a computer type the host does not offer with an impediment`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\", computer = \"GPU64GB\")") },
            { Phenomenon.Intent(script = restingIntent) }
        )

        // when
        cognize(cognizer, cogitation())

        // then
        val id = cognizer.perceived[1].invokedId
        val outcome = cognizer.perceived[1].enunciations.single { it.respondsTo == id }.phenomena
        val reason = (outcome.single() as Phenomenon.Impediment).reason
        assert("GPU64GB" in reason && "default" in reason)
    }

    @Test
    fun `should execute intent in the REPL it names, opened by the first intent naming it`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "val answer = 42") },
            { Phenomenon.Intent(repl = "scratch", script = "val other = 7") },
            { Phenomenon.Intent(repl = "scratch", script = "other * 6") },
            { Phenomenon.Intent(repl = "scratch", script = "answer") },
            { Phenomenon.Intent(script = "answer") }
        )

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response(2).first() == text("42"))
        assert(cognizer.response(3).first() is Impediment)
        assert(cognizer.response(4).first() == text("42"))
    }

    @Test
    fun `should execute an intent naming a REPL on the computer of its cogitation, not on one started by an invocation`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\", computer = \"GPU64GB\", repl = \"training\")") },
            { Phenomenon.Intent(repl = "training", script = "trained") },
            { Phenomenon.Intent(script = "trained") },
            // the invoked cogitation declares in its REPL, on the computer started for it
            invoked = { invoked ->
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "val trained = 42") else text("trained")
            }
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = gpuComputers).cognize(cogitation())

        // then
        val invoked = store.load(cognizer.perceived[1].invokedId)?.cogitation
        assert(invoked?.computer?.type == "GPU64GB" && invoked.repl == "training")
        // declared in the REPL of that name of the other computer, neither in the one of this computer, nor in the one of the cogitation
        assert(cognizer.response(1).first() is Impediment)
        assert(cognizer.response(2).first() is Impediment)
    }

    /** The [gpuComputers] recording the ids of the computers stopped, in their order. */
    private class StoppingComputers(private val provider: ComputerProvider) : ComputerProvider by provider {
        val stopped = CopyOnWriteArrayList<String>()
        override suspend fun start(computer: Computer): RunningComputer {
            val running = provider.start(computer)
            return object : RunningComputer by running {
                override fun close() {
                    stopped += computer.id
                    running.close()
                }
            }
        }
    }

    @Test
    fun `should stop the computer started for an invoked cogitation once it rests`() = runTest(timeout = 5.minutes) {
        // given
        val computers = StoppingComputers(gpuComputers)
        val stoppedOnceRested = mutableListOf<String>()
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\", computer = \"GPU64GB\")") },
            { stoppedOnceRested += computers.stopped; Phenomenon.Intent(script = restingIntent) },
            invoked = { invoked ->
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "6 * 7") else text("done")
            }
        )

        // when
        val root = cogitation()
        HarnessHost(cognizer, store, contents = testContents, computers = computers).cognize(root)

        // then
        val started = store.load(cognizer.perceived[1].invokedId)?.cogitation?.computer
        assert(started != null && started.type == "GPU64GB")
        // stopped before the invoking cogitation unfolded further, while its own computer runs until the whole tree rests
        assert(stoppedOnceRested == listOf(started.id))
        assert(computers.stopped == listOf(started.id, root.computer.id))
    }

    @Test
    fun `should open the REPL named for a new computer apart from the one of the same name of the invoker`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer(
            { Phenomenon.Intent(repl = "scratch", script = "val here = 1") },
            { Phenomenon.Intent(script = "agency.invoke(\"sub\", \"sub\", computer = \"GPU64GB\", repl = \"scratch\")") },
            { Phenomenon.Intent(script = restingIntent) },
            invoked = { invoked ->
                if (invoked.enunciations.size == 1) Phenomenon.Intent(script = "here")
                else text(if (invoked.enunciations.last().phenomena.any { it is Impediment }) "not shared" else "shared")
            }
        )

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = gpuComputers).cognize(cogitation())

        // then
        assert(cognizer.perceived[2].outcomes.single().phenomena == listOf(text("not shared")))
    }

    @Test
    fun `should deliver outcomes in the order of invocations, once all invoked cogitations rest`() = runTest(timeout = 5.minutes) {
        // given
        val secondBuffered = CompletableDeferred<Unit>()
        // the outcome of the second cogitation is kept by the host, before the first one rests
        val observedStore = object : CogitationStore by store {
            override suspend fun save(unfolding: Unfolding) {
                store.save(unfolding)
                if (unfolding.outcomes.isNotEmpty()) secondBuffered.complete(Unit)
            }
        }
        val perceived = mutableListOf<Cogitation>()
        val cognizer = Cognizer { cogitation ->
            if (cogitation.depth > 0) {
                if (cogitation.prompt == "first") secondBuffered.await()
                Cognized(listOf(text(cogitation.prompt)))
            } else {
                perceived += cogitation
                Cognized(listOf(
                    if (perceived.size == 1) Phenomenon.Intent(script = "listOf(\"first\", \"second\").map { agency.invoke(it, it) }")
                    else text("Done.")
                ))
            }
        }

        // when
        HarnessHost(cognizer, observedStore, contents = testContents, computers = computers).cognize(cogitation())

        // then
        // unfolded once more, after both of them rested
        assert(perceived.size == 2)
        val outcomes = perceived[1].outcomes
        assert(outcomes.map { it.phenomena } == listOf(listOf(text("first")), listOf(text("second"))))
        assert(perceived[1].enunciations.takeLast(2) == outcomes)
    }

    @Test
    fun `should tell the cognizer the computer types the host offers in the constitution`() = runTest(timeout = 5.minutes) {
        // given
        val cognizer = SteppingCognizer()
        val cogitation = cogitation().copy(constitution = newConstitution("Computers: {{computers}}", "test-model"))

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = gpuComputers).cognize(cogitation)

        // then
        assert(cognizer.perceived.single().constitution.text == "Computers: `default`, `GPU64GB`")
    }

    /** Expresses the [intent] first, then answers with the text of the response to it. */
    private class EditingCognizer(private val intent: Phenomenon.Intent) : Cognizer {
        val perceived = mutableListOf<Cogitation>()
        override suspend fun cognize(cogitation: Cogitation): Cognized {
            perceived += cogitation
            return Cognized(if (perceived.size == 1) listOf(intent) else listOf(text("Done.")))
        }
        val response: List<Phenomenon> get() = perceived[1].enunciations.takeLast(2).reversed().flatMap { it.phenomena }
    }

    @Test
    fun `should apply edits of intent before executing its script, responding with where`() = runTest(timeout = 5.minutes) {
        // given
        val dir = createTempDirectory()
        val source = dir.resolve("main.py").apply { writeText("def f():\n    return 1\n") }
        val created = dir.resolve("notes.md")
        val cognizer = EditingCognizer(Phenomenon.Intent(
            edits = listOf(
                Edit(path = source.toString(), old = "    return 1\n", new = "    ${'"'}${'"'}${'"'}Docstring of ${'$'}f.${'"'}${'"'}${'"'}\n    return 2\n"),
                Edit(path = created.toString(), new = "notes\n")
            ),
            script = "java.io.File(${'"'}$source${'"'}).readText()"
        ))

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response.filter { !it.content.startsWith("Spent") } == listOf(
            text(
                "Edited $source at line 2, as:\n" +
                    "     1\tdef f():\n" +
                    "     2\t    ${'"'}${'"'}${'"'}Docstring of ${'$'}f.${'"'}${'"'}${'"'}\n" +
                    "     3\t    return 2\n" +
                    "Wrote $created, 1 lines",
                "text/plain"
            ),
            text("def f():\n    ${'"'}${'"'}${'"'}Docstring of ${'$'}f.${'"'}${'"'}${'"'}\n    return 2\n")
        ))
        assert(created.readText() == "notes\n")
    }

    @Test
    fun `should apply edits of intent without script`() = runTest(timeout = 5.minutes) {
        // given
        val created = createTempDirectory().resolve("notes.md")
        val cognizer = EditingCognizer(Phenomenon.Intent(edits = listOf(Edit(path = created.toString(), new = "notes\n")), script = ""))

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response.first() == text("Wrote $created, 1 lines", "text/plain"))
        assert(created.readText() == "notes\n")
    }

    @Test
    fun `should not execute script of intent when one of its edits fails`() = runTest(timeout = 5.minutes) {
        // given
        val dir = createTempDirectory()
        val source = dir.resolve("main.py").apply { writeText("x = 1\n") }
        val executed = dir.resolve("executed")
        val cognizer = EditingCognizer(Phenomenon.Intent(
            edits = listOf(Edit(path = source.toString(), old = "y = 1\n", new = "y = 2\n")),
            script = "java.io.File(${'"'}$executed${'"'}).writeText(${'"'}yes${'"'})"
        ))

        // when
        cognize(cognizer, cogitation())

        // then
        assert(cognizer.response.first() == Phenomenon.Impediment(
            "Edit 1 of 1 failed: the old text does not occur in $source, its closest line being 1: \"x = 1\"\n" +
                    "No file was changed, and the script was not executed."
        ))
        assert(!executed.exists())
        assert(source.readText() == "x = 1\n")
    }

    @Test
    fun `should record the requests and responses its cognizer tells`() = runTest(timeout = 5.minutes) {
        // given
        val recordingDir = createTempDirectory("cogitations")
        // wrapped, as the cognizer of Main is
        val scripted = ScriptedCognizer("agency.invoke(\"sub\", \"sub\")", respondedIntent)
        val cognizer = Cognizer { cogitation ->
            val response = currentCoroutineContext()[Exchanges]!!.request("""{"messages": ${cogitation.enunciations.size}}""")
            response("""{"content": "answer"}""")
            scripted.cognize(cogitation)
        }.limited(1.minutes)

        // when
        HarnessHost(cognizer, store, recordingDir = recordingDir, contents = testContents, computers = computers).cognize(cogitation())

        // then
        val root = recordingDir.listDirectoryEntries().single()
        assert(root.resolve("exchanges/002-request.json").readText() == """{"messages": 1}""")
        assert(root.resolve("exchanges/002-response.json").readText() == """{"content": "answer"}""")
        // the invoked cogitation in a subfolder of its own
        val invoked = root.listDirectoryEntries().single { it.name.startsWith("002-1-") && it.isDirectory() }
        assert(invoked.resolve("exchanges/002-request.json").readText() == """{"messages": 1}""")
    }

    @Test
    fun `should tell no exchanges to its cognizer when cogitations are not recorded`() = runTest(timeout = 5.minutes) {
        // given
        var exchanges: Exchanges? = null
        val cognizer = Cognizer {
            exchanges = currentCoroutineContext()[Exchanges]
            Cognized(listOf(text("answer")))
        }

        // when
        HarnessHost(cognizer, store, contents = testContents, computers = computers).cognize(cogitation())

        // then
        assert(exchanges == null)
    }

}

/** The prompt of this invoked cogitation, enunciated first, by its invoker. */
private val Cogitation.prompt: String get() = enunciations.first().phenomena.first().content
