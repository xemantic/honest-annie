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

import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import com.xemantic.annie.*
import com.xemantic.kotlin.test.assert
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

class ScriptExecutorTest {

    private val executor = TellingExecutor(SessionScriptExecutor())

    /**
     * The [executor] told the constitution and the REPL of the cogitation of the metacognition, unless given,
     * as the harness tells them, see `agency.constitution` and `agency.repl`.
     */
    private class TellingExecutor(private val executor: ScriptExecutor) : ScriptExecutor by executor {
        override suspend fun execute(
            script: String,
            metacognition: Metacognition,
            usedSkills: Set<String>,
            skills: List<String>,
            constitution: Constitution?,
            repl: String?,
            alterer: ConstitutionAlterer?
        ): ExecutedIntent = execute(Phenomenon.Intent(script = script), metacognition, usedSkills, skills, constitution, repl, alterer)
        override suspend fun execute(
            intent: Phenomenon.Intent,
            metacognition: Metacognition,
            usedSkills: Set<String>,
            skills: List<String>,
            constitution: Constitution?,
            repl: String?,
            alterer: ConstitutionAlterer?
        ): ExecutedIntent = executor.execute(
            intent, metacognition, usedSkills, skills,
            constitution ?: metacognition.cogitation().constitution, repl ?: metacognition.cogitation().repl, alterer
        )
    }


    @AfterTest
    fun closeExecutor() {
        executor.close()
    }

    /** The skills loaded by the cogitation of the intents using what they provide. */
    private val usedSkills = setOf("metacognition", "python", "http")

    /** [Metacognition] of the cogitation given, the content of its phenomena kept by the [contents]. */
    private class TestMetacognition(
        private val cogitation: Cogitation = Cogitation(constitution = Constitution("kept", "", "test-model"), enunciations = emptyList()),
        private val contents: Contents = InMemoryContents(),
        private val ancestors: List<Cogitation> = emptyList()
    ) : Metacognition {
        override suspend fun cogitation() = cogitation
        override suspend fun ancestorCogitations(): List<Cogitation> = ancestors
        override suspend fun constitutions(model: String?): List<Constitution> = listOf(cogitation.constitution)
        override suspend fun readText(phenomenon: Phenomenon, vararg lines: IntRange): String =
            contents.readText(phenomenon, lines.toList())
        override suspend fun readBytes(phenomenon: Phenomenon): ByteArray = contents.readBytes(phenomenon)
    }

    @Test
    fun `should perceive value after what the intent perceived, apart from the cogitations it invoked`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()

        // when
        val executed = executor.execute(
            """
            agency.perceive("first")
            agency.invoke("sub", "sub")
            agency.perceive(byteArrayOf(4, 2), "image/png")
            agency.impede("stuck")
            42
            """.trimIndent(),
            metacognition
        )

        // then
        assert(executed.result.isEmpty())
        assert(executed.invoked.single().prompt == "sub")
        assert(!executed.rests && executed.output == listOf(
            text("first"),
            data(byteArrayOf(4, 2), "image/png"),
            Phenomenon.Impediment("stuck"),
            text("42")
        ))
    }

    @Test
    fun `should retain a named text and data not perceived without resting`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            """
            agency.retain("numbers", "[1, 2]", "application/json")
            agency.retain("pixel", byteArrayOf(4, 2), "image/png")
            """.trimIndent(),
            TestMetacognition()
        )

        // then
        assert(!executed.rests && executed.result.isEmpty() && executed.output == listOf(
            text("[1, 2]", "application/json").copy(perceived = false, name = "numbers"),
            data(byteArrayOf(4, 2), "image/png").copy(perceived = false, name = "pixel")
        ))
    }

    @Test
    fun `should impede retaining without a name or twice by the same name in an intent`() = runTest(timeout = 5.minutes) {
        // when
        val unnamed = executor.execute("agency.retain(\"\", \"[1, 2]\")", TestMetacognition())
        val twice = executor.execute("agency.retain(\"x\", \"a\")\nagency.retain(\"x\", \"b\")", TestMetacognition())

        // then
        assert("needs a name" in (unnamed.result.single() as Phenomenon.Impediment).reason && unnamed.output.isEmpty())
        assert("The name x is already retained" in (twice.result.single() as Phenomenon.Impediment).reason)
        assert(twice.output == listOf(text("a").copy(perceived = false, name = "x")))
    }

    @Test
    fun `should rest only an intent enunciating, its output being what it enunciated and retained`() = runTest(timeout = 5.minutes) {
        // when
        val resting = executor.execute(
            "agency.retain(\"judgments\", \"1: NUM\")\nagency.enunciate(\"1 judged\")\nagency.enunciate(byteArrayOf(4, 2), \"image/png\")",
            TestMetacognition()
        )
        val perceiving = executor.execute("agency.perceive(\"interim\")", TestMetacognition())
        val retaining = executor.execute("agency.retain(\"found\", \"found\")", TestMetacognition())
        val value = executor.execute("6 * 7", TestMetacognition())

        // then
        assert(resting.rests && resting.result.isEmpty() && resting.output == listOf(
            text("1: NUM").copy(perceived = false, name = "judgments"),
            text("1 judged"),
            data(byteArrayOf(4, 2), "image/png")
        ))
        assert(!perceiving.rests && perceiving.output == listOf(text("interim")))
        assert(!retaining.rests && retaining.output == listOf(text("found").copy(perceived = false, name = "found")))
        assert(!value.rests && value.output == listOf(text("42")))
    }

    @Test
    fun `should drop what an intent enunciating perceives or evaluates to, perceived by no one`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "agency.perceive(\"interim\")\nagency.enunciate(\"answer\")\nagency.perceive(\"more\")\n6 * 7",
            TestMetacognition()
        )

        // then
        assert(executed.rests && executed.result.isEmpty() && executed.output == listOf(text("answer")))
    }

    @Test
    fun `should not rest an intent enunciating which impedes or fails, dropping what it enunciated`() = runTest(timeout = 5.minutes) {
        // when
        (val output, val rests) = executor.execute("agency.retain(\"kept\", \"kept\")\nagency.enunciate(\"answer\")\nagency.impede(\"stuck\")", TestMetacognition())
        val failed = executor.execute("agency.enunciate(\"answer\")\nerror(\"broken\")", TestMetacognition())

        // then
        assert(!rests && output == listOf(text("kept").copy(perceived = false, name = "kept"), Phenomenon.Impediment("stuck")))
        assert(!failed.rests && failed.result.single() is Impediment && failed.output.isEmpty())
    }

    @Test
    fun `should impede enunciating in an intent which invokes or uses a skill, whatever the order`() = runTest(timeout = 5.minutes) {
        // given
        val answer = "agency.enunciate(\"answer\")"

        // when
        val refused = listOf(
            "agency.invoke(\"sub\", \"sub\")\n$answer",
            "$answer\nagency.invoke(\"sub\", \"sub\")",
            "agency.use(\"python\")\n$answer",
            "$answer\nagency.use(\"python\")"
        ).map { executor.execute(it, TestMetacognition(), skills = listOf("python")) }

        // then
        val reasons = refused.map { (it.result.single() as Phenomenon.Impediment).reason.lineSequence().first().substringAfter(": ") }
        assert(refused.none { it.rests })
        assert(reasons == listOf("invoke", "invoke", "use a skill", "use a skill").map {
            "An intent enunciating rests your cogitation, what it enunciated being your answer: it cannot also $it. " +
                    "To tell yourself something while going on, use agency.perceive, and enunciate your answer in a later intent."
        })
    }

    @Test
    fun `should not perceive a function as the value of an intent but that nothing is perceived`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("val double = { x: Int -> x * 2 }\ndouble", TestMetacognition())

        // then
        assert(executed.result.isEmpty() && !executed.rests && executed.output == listOf(text("Nothing perceived")))
    }

    @Test
    fun `should perceive that nothing is perceived only of an intent which neither perceives nor retains nor impedes nor invokes nor uses a skill`() = runTest(timeout = 5.minutes) {
        // when
        val silent = executor.execute("println(\"unheard\")", TestMetacognition())
        val impeding = executor.execute("agency.impede(\"stuck\")", TestMetacognition())
        val invoking = executor.execute("agency.invoke(\"sub\", \"sub\")", TestMetacognition())
        val using = executor.execute("agency.use(\"python\")", TestMetacognition(), skills = listOf("python"))
        val failing = executor.execute("error(\"broken\")", TestMetacognition())

        // then
        assert(silent.output == listOf(text("Nothing perceived")))
        assert(impeding.output == listOf(Phenomenon.Impediment("stuck")))
        assert(invoking.output.isEmpty() && using.output.isEmpty() && failing.output.isEmpty())
    }

    @Test
    fun `should name the invocations of an intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("listOf(\"a\", \"b\").forEachIndexed { i, prompt -> agency.invoke(\"part${'$'}i\", prompt) }", TestMetacognition())

        // then
        assert(executed.invoked.map { it.name to it.prompt } == listOf("part0" to "a", "part1" to "b"))
        assert(executed.result.isEmpty())
    }

    @Test
    fun `should impede invoking twice by the same name in an intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.invoke(\"part\", \"a\")\nagency.invoke(\"part\", \"b\")", TestMetacognition())

        // then
        val impediment = executed.result.single() as Phenomenon.Impediment
        assert("The invocation part is already made" in impediment.reason && executed.invoked.map { it.prompt } == listOf("a"))
    }

    @Test
    fun `should read a named text of the last outcome of an invocation by its path without metacognition`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val cogitation = Cogitation(
            constitution = Constitution("kept", "", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, phenomena = listOf(contents.text("task"))),
                Enunciation(actant = Actant.SELF, respondsTo = "c1", invocation = "judge", phenomena = listOf(contents.text("1: LOC").copy(name = "judgments"))),
                Enunciation(actant = Actant.SELF, respondsTo = "c2", invocation = "judge", phenomena = listOf(
                    contents.text("1 judged").copy(name = "summary"),
                    contents.text("1: NUM\n2: LOC").copy(perceived = false, name = "judgments"),
                    contents.data(byteArrayOf(4, 2), "image/png").copy(perceived = false, name = "pixel")
                )),
                // forwarded by the cogitation of judge, whose intent invoking it rested
                Enunciation(actant = Actant.SELF, respondsTo = "c2", invocation = "judge/leaf", phenomena = listOf(contents.text("deep").copy(name = "answer")))
            )
        )

        // when
        val executed = executor.execute(
            """
            listOf(
                agency.readText("judge/summary"),
                agency.readText("judge/judgments", 2..2),
                agency.readBytes("judge/pixel").toList(),
                agency.readText("judge/leaf/answer")
            ).joinToString("; ")
            """.trimIndent(),
            TestMetacognition(cogitation, contents),
            usedSkills = emptySet()
        )

        // then
        assert(executed.output == listOf(text("1 judged; 2: LOC; [4, 2]; deep")))
    }

    @Test
    fun `should read a text and data the cogitation retained by their name`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val cogitation = Cogitation(
            constitution = Constitution("kept", "", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, phenomena = listOf(contents.text("task"))),
                Enunciation(actant = Actant.SELF, phenomena = listOf(contents.text("[1]", "application/json").copy(perceived = false, name = "records"))),
                Enunciation(actant = Actant.SELF, phenomena = listOf(
                    contents.text("[1, 2]", "application/json").copy(perceived = false, name = "records"),
                    contents.data(byteArrayOf(4, 2), "image/png").copy(perceived = false, name = "pixel")
                )),
                // of an invoked cogitation, read by its path only
                Enunciation(actant = Actant.SELF, respondsTo = "c1", invocation = "judge", phenomena = listOf(contents.text("other").copy(name = "records")))
            )
        )

        // when
        val executed = executor.execute(
            "agency.readText(\"records\") + \"; \" + agency.readBytes(\"pixel\").toList()",
            TestMetacognition(cogitation, contents),
            usedSkills = emptySet()
        )

        // then
        assert(executed.output == listOf(text("[1, 2]; [4, 2]")))
    }

    @Test
    fun `should impede reading the outcome of a cogitation invoked by the same intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.invoke(\"sub\", \"sub\")\nagency.readText(\"sub/answer\")", TestMetacognition())

        // then
        val impediment = executed.result.single() as Phenomenon.Impediment
        assert("once this intent is executed" in impediment.reason)
    }

    @Test
    fun `should impede reading a path of nothing retained telling the names there are`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val cogitation = Cogitation(
            constitution = Constitution("kept", "", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, phenomena = listOf(contents.text("[1]").copy(name = "records"))),
                Enunciation(actant = Actant.SELF, respondsTo = "c1", invocation = "judge", phenomena = listOf(contents.text("1 judged").copy(name = "summary")))
            )
        )

        // when
        val invocation = executor.execute("agency.readText(\"other/summary\")", TestMetacognition(cogitation, contents))
        val name = executor.execute("agency.readText(\"judge/judgments\")", TestMetacognition(cogitation, contents))
        val own = executor.execute("agency.readText(\"summary\")", TestMetacognition(cogitation, contents))

        // then
        assert("No outcome of the invocation other in this cogitation, but of: judge" in (invocation.result.single() as Phenomenon.Impediment).reason)
        assert("No judgments in the outcome of the invocation judge, but: summary" in (name.result.single() as Phenomenon.Impediment).reason)
        assert("Nothing named summary is retained by this cogitation, but: records" in (own.result.single() as Phenomenon.Impediment).reason)
    }

    @Test
    fun `should read what the invoker retained unless the cogitation retained by the name itself, the nearest ancestor first`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        fun retaining(vararg retained: Pair<String, String>, outcome: Pair<String, String>? = null) = Cogitation(
            constitution = Constitution("kept", "", "test-model"),
            enunciations = listOfNotNull(
                Enunciation(actant = Actant.SELF, phenomena = retained.map { [name, text] -> contents.text(text).copy(perceived = false, name = name) }),
                outcome?.let { [name, text] ->
                    Enunciation(actant = Actant.SELF, respondsTo = "c1", invocation = "filter", phenomena = listOf(contents.text(text).copy(perceived = false, name = name)))
                }
            )
        )
        val metacognition = TestMetacognition(
            cogitation = retaining("own" to "of the child"),
            contents = contents,
            ancestors = listOf(
                retaining("reviews" to "of the root", "task" to "of the root"),
                retaining("reviews" to "of the parent", "own" to "of the parent", outcome = "kept" to "of the sibling")
            )
        )

        // when
        val executed = executor.execute(
            """listOf("own", "reviews", "task", "filter/kept").map { agency.readText(it) }.joinToString()""", metacognition
        )
        val missing = executor.execute("agency.readText(\"other\")", metacognition)

        // then
        assert(executed.output == listOf(text("of the child, of the parent, of the root, of the sibling")))
        assert("Nothing named other is retained by this cogitation, but: own, nor by its invokers, but: reviews, task" in (missing.result.single() as Phenomenon.Impediment).reason)
    }

    @Test
    fun `should return value of intent as text`() = runTest(timeout = 5.minutes) {
        // when
        val number = executor.execute("6 * 7", TestMetacognition()).output
        val string = executor.execute("\"*answer*\"", TestMetacognition()).output

        // then
        assert(number == listOf(text("42")))
        assert(string == listOf(text("*answer*")))
    }

    @Test
    fun `should resolve the API of annie without importing it`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            "fun said(phenomenon: Phenomenon) = (phenomenon as Phenomenon.Impediment).reason\n" +
                "said(Phenomenon.Impediment(\"no import needed\"))",
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("no import needed")))
    }

    @Test
    fun `should resolve durations and paths without importing them`() = runTest(timeout = 5.minutes) {
        // given
        val file = kotlin.io.path.createTempFile()

        // when
        // e.g. the timeout of `agency.bash`, whose missing import failed an 8 KB intent of edits
        val phenomena = executor.execute(
            "Path(\"$file\").writeText(\"edited\")\n" +
                    $$"\"${10.minutes} ${Path(\"$$file\").readText()}\"",
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("10m edited")))
    }

    @Test
    fun `should write triple quotes into raw strings as TQ`() = runTest(timeout = 5.minutes) {
        // given
        // e.g. a Python docstring, whose triple quotes would end the raw string, which failed a 13 KB intent of edits
        val q = "\"\"\""
        val script = "val plain = ${q}def f():\n    \${TQ}Docstring.\${TQ}\n$q\n" +
                $$$"val multiDollar = $$$$${q}price = \"$\" + $$TQ + \"$$\" + $$TQ$$$q\n" +
            "plain + multiDollar"

        // when
        val phenomena = executor.execute(script, TestMetacognition()).output

        // then
        assert(phenomena == listOf(text(
            "def f():\n    ${q}Docstring.$q\nprice = \"$\" + $q + \"$$\" + $q"
        )))
    }

    @Test
    fun `should keep whole value of intent up to 1,000,000 characters`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute("\"a\".repeat(1_000_000)", TestMetacognition()).output

        // then
        assert(phenomena == listOf(text("a".repeat(1_000_000))))
    }

    @Test
    fun `should digest longer value of intent, telling the file of the whole value`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("(0 until 200_000).joinToString(\"\\n\")", TestMetacognition())

        // then
        val value = executed.text(executed.output.single())
        assert(value.length in 1_000_000..1_001_000)
        assert(value.startsWith("0\n1\n2\n"))
        assert(value.contains(Regex("\\d+ more characters omitted")))
        val file = Regex("the whole text being in (\\S+);").find(value)?.groupValues?.get(1)
        assert(file != null && Path(file).readText() == (0 until 200_000).joinToString("\n"))
        assert(value.contains("val"))
    }

    @Test
    fun `should interpolate only multi-dollar references in multi-dollar string of intent`() = runTest(timeout = 5.minutes) {
        // given
        val intent = "val n = 42\n\$\$\"\"\"for c in a b; do echo \"\$c \$\$n\"; done\"\"\""

        // when
        val result = executor.execute(intent, TestMetacognition()).output

        // then
        assert(result == listOf(text("""for c in a b; do echo "${'$'}c 42"; done""")))
    }

    @Test
    fun `should interpolate triple quotes of embedded code in multi-dollar string of intent`() = runTest(timeout = 5.minutes) {
        // given
        val intent = "\$\$\"\"\"\ndef f(\$x):\n    \$\${\"\\\"\\\"\\\"\"}Doc.\$\${\"\\\"\\\"\\\"\"}\n\"\"\".trimIndent()"

        // when
        val result = executor.execute(intent, TestMetacognition()).output

        // then
        val python = "def f(\$x):\n    \"\"\"Doc.\"\"\""
        assert(result == listOf(text(python)))
    }

    @Test
    fun `should return bytes value of intent as data, to perceive an image`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("byteArrayOf(4, 2)", TestMetacognition())

        // then
        assert(executed.output == listOf(data(byteArrayOf(4, 2), "application/octet-stream")))
        assert(executed.contents.getValue(data(byteArrayOf(4, 2), "application/octet-stream").ref).contentEquals(byteArrayOf(4, 2)))
    }

    @Test
    fun `should perceive a phenomenon the intent evaluates to as text like any other value`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val image = contents.data(byteArrayOf(4, 2), "image/png")
        val metacognition = TestMetacognition(cogitationOf(image), contents)

        // when
        val executed = executor.execute("metacognition.cogitation().enunciations[0].phenomena[0]", metacognition, usedSkills)

        // then
        assert(executed.output == listOf(text(image.toString())))
    }

    @Test
    fun `should read the lines of a text of the cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val metacognition = TestMetacognition(cogitationOf(contents.text("one\ntwo\nthree\n")), contents)

        // when
        val result = executor.execute("metacognition.readText(metacognition.cogitation().enunciations[0].phenomena[0], 2..3)", metacognition, usedSkills).output

        // then
        assert(result == listOf(text("two\nthree")))
    }

    @Test
    fun `should read the bytes of data of the cogitation`() = runTest(timeout = 5.minutes) {
        // given
        val contents = InMemoryContents()
        val metacognition = TestMetacognition(cogitationOf(contents.data(byteArrayOf(4, 2, 0), "image/png")), contents)

        // when
        val result = executor.execute("metacognition.readBytes(metacognition.cogitation().enunciations[0].phenomena[0]).sum()", metacognition, usedSkills).output

        // then
        assert(result == listOf(text("6")))
    }

    /** The cogitation of a single enunciation of the [phenomenon]. */
    private fun cogitationOf(phenomenon: Phenomenon) = Cogitation(
        constitution = Constitution("kept", "", "test-model"),
        enunciations = listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(phenomenon)))
    )

    @Test
    fun `should return nothing for intent evaluating to Unit or null`()= runTest(timeout = 5.minutes) {
        // when
        val unit = executor.execute("agency.perceive(\"output\")", TestMetacognition()).result
        val nothing = executor.execute("null", TestMetacognition()).result

        // then
        assert(unit.isEmpty())
        assert(nothing.isEmpty())
    }

    @Test
    fun `should not perceive the units of invocations which are the value of intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "listOf(\"first\", \"second\").map { agency.invoke(it, it) }",
            TestMetacognition()
        )

        // then
        assert(executed.invoked.map { it.prompt } == listOf("first", "second"))
        assert(executed.result.isEmpty())
    }

    @Test
    fun `should invoke under the current constitution in the current REPL when given as by default`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "agency.invoke(\"default\", \"default\")\nagency.invoke(\"given\", \"given\", agency.constitution, repl = agency.repl)",
            TestMetacognition()
        )

        // then
        assert(executed.invoked.map { it.prompt } == listOf("default", "given"))
        assert(executed.invoked.all { it.constitution == null && it.repl == null })
    }

    @Test
    fun `should invoke on a new computer in its default REPL and an independent cogitation in the current one`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "agency.invoke(\"computer\", \"computer\", computer = \"gpu\")\nagency.invoke(\"independent\", \"independent\", independent = true)",
            TestMetacognition(Cogitation(constitution = Constitution("kept", "", "test-model"), enunciations = emptyList(), repl = "own"))
        )

        // then
        assert(executed.invoked.map { it.repl } == listOf("default", null))
    }

    @Test
    fun `should start computer for invoked cogitation with its first REPL of the name given`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.invoke(\"sub\", \"sub\", computer = \"gpu\", repl = \"training\")", TestMetacognition())

        // then
        val invocation = executed.invoked.single()
        assert(invocation.computer?.type == "gpu" && invocation.repl == "training")
        assert(executed.result.isEmpty())
    }

    @Test
    fun `should invoke a cogitation with the skills it can load and the ones it uses`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "agency.invoke(\"sub\", \"sub\", skills = listOf(\"http\"), use = listOf(\"python\"))",
            TestMetacognition(),
            skills = listOf("http", "python")
        )

        // then
        val invocation = executed.invoked.single()
        assert(invocation.skills == listOf("http") && invocation.use == listOf("python"))
    }

    @Test
    fun `should invoke a cogitation with the skills of the invoking one using none by default`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.invoke(\"sub\", \"sub\")", TestMetacognition(), setOf("http"), listOf("http", "python"))

        // then
        val invocation = executed.invoked.single()
        assert(invocation.skills == listOf("http", "python") && invocation.use.isEmpty())
    }

    @Test
    fun `should refuse invoking a cogitation using a skill the invoking one cannot use`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.invoke(\"sub\", \"sub\", use = listOf(\"python\"))", TestMetacognition(), skills = listOf("http"))

        // then
        val reason = (executed.result.single() as Phenomenon.Impediment).reason
        assert("No skill python can be used by this cogitation, only: http" in reason)
        assert(executed.invoked.isEmpty())
    }

    @Test
    fun `should tell the skills the cogitation can use and the ones it uses, the ones of the intent included`() = runTest(timeout = 5.minutes) {
        // when
        val result = executor.execute(
            $$"agency.use(\"python\")\n\"${agency.skills} ${agency.usedSkills}\"",
            TestMetacognition(),
            setOf("http"),
            listOf("http", "python", "metacognition")
        ).output

        // then
        assert(result == listOf(text("[http, python, metacognition] [http, python]")))
    }

    @Test
    fun `should refuse using a skill the cogitation cannot use`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute("agency.use(\"python\")", TestMetacognition(), skills = listOf("http"))

        // then
        val reason = (executed.result.single() as Phenomenon.Impediment).reason
        assert("No skill python can be used by this cogitation, only: http" in reason)
        assert(executed.skills.isEmpty())
    }

    @Test
    fun `should impede intent failing to compile with a digest of the first errors`() = runTest(timeout = 5.minutes) {
        // given
        val python = (1..500).joinToString("\n") { "for i,o in enumerate(opts$it): print(i)" }

        // when
        val phenomena = executor.execute(python, TestMetacognition()).result

        // then
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert(reason.length <= 5000)
        assert(reason.contains(Regex("^snippet\\d+\\.kts:1:")))
        assert(reason.contains(Regex("\\d+ more errors omitted")))
    }

    @Test
    fun `should impede intent escaping a backslash of shell command in plain string, hinting at raw string`() = runTest(timeout = 5.minutes) {
        // given
        // the alternation of grep, escaped for the shell, not for Kotlin, as models write it again and again
        val script = "val command = \"grep -n 'deprecated\\|sunset' fastapi/routing.py\"\ncommand"

        // when
        val phenomena = executor.execute(script, TestMetacognition()).result

        // then
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert("error: Unsupported escape sequence." in reason)
        assert(reason.endsWith(UNSUPPORTED_ESCAPE_HINT))
    }

    @Test
    fun `should read numbered lines of a file through the agency`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempFile(suffix = ".py").apply { writeText("a\nb\nc\nd\n") }

        // when
        val result = executor.execute("agency.read(\"$file\", 2..3)", TestMetacognition()).output

        // then
        assert(result == listOf(text("     2\tb\n     3\tc")))
    }

    @Test
    fun `should execute process through the agency with text stdin`() = runTest(timeout = 5.minutes) {
        // when
        val result = executor.execute("agency.execute(listOf(\"cat\"), stdin = \"from stdin\").stdout", TestMetacognition()).output

        // then
        assert(result == listOf(text("from stdin")))
    }

    @Test
    fun `should execute process through the agency with binary stdin keeping its binary output`() = runTest(timeout = 5.minutes) {
        // when
        val result = executor.execute("agency.execute(listOf(\"cat\"), stdin = byteArrayOf(-1, 0, 2)).stdoutBytes", TestMetacognition()).output

        // then
        assert(result == listOf(data(byteArrayOf(-1, 0, 2), "application/octet-stream")))
    }

    @Test
    fun `should apply the edits of an intent, then execute its script`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempFile(suffix = ".ts").apply { writeText("a\n") }
        val intent = Phenomenon.Intent(edits = listOf(Edit(path = file.toString(), old = "a", new = "b")), script = "Path(\"$file\").readText()")

        // when
        val executed = executor.execute(intent, TestMetacognition())

        // then
        assert(executed.result == listOf(text("Edited $file at line 1, as:\n     1\tb", "text/plain")))
        assert(executed.output == listOf(text("b\n")))
    }

    @Test
    fun `should not execute the script of an intent whose edits failed, changing no file`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempFile(suffix = ".ts").apply { writeText("a\n") }
        val intent = Phenomenon.Intent(
            edits = listOf(Edit(path = file.toString(), old = "a", new = "b"), Edit(path = file.toString(), old = "x", new = "y")),
            script = "Path(\"$file\").writeText(\"script\")"
        )

        // when
        val phenomena = executor.execute(intent, TestMetacognition()).result

        // then
        assert(file.readText() == "a\n")
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert(reason.startsWith("Edit 2 of 2 failed:") && reason.endsWith("No file was changed, and the script was not executed."))
    }

    @Test
    fun `should not let the script of an intent apply edits, telling to give them as the edits of the call`() = runTest(timeout = 5.minutes) {
        // given
        // DeepSeek saw the harness, in its constitution, applying the edits of the intent, and applied its own from the script,
        // escaping the code it changed for a Kotlin string
        val file = createTempFile(suffix = ".ts").apply { writeText("a\n") }

        // when
        val phenomena = executor.execute(
            "applyEdits(listOf(Edit(path = \"$file\", old = \"a\", new = \"b\")))",
            TestMetacognition()
        ).result

        // then
        assert(file.readText() == "a\n")
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert(reason.endsWith(
            "Files are changed by the `edits` of your call, applied before its script, never from the script: " +
                    "give them as the `edits` of the call, their texts the code as it is, never escaped for a Kotlin string."
        ))
    }

    @Test
    fun `should return impediment of failing intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()

        // when
        val executed = executor.execute(
            """
            agency.perceive("before")
            agency.invoke("sub", "sub")
            error("boom")
            """.trimIndent(),
            metacognition
        )

        // then
        assert((executed.result.single() as Phenomenon.Impediment).reason.contains("boom"))
        assert(executed.invoked.single().prompt == "sub")
        // the failure impedes the intent, not the cogitation
        assert(executed.output == listOf(text("before")))
    }

    @Test
    fun `should keep declarations of intent visible to the next intents`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()
        executor.execute(
            $$"""
            import com.xemantic.annie.*
            val answer = 6 * 7
            fun describe(n: Int) = "answer is $n"
            """.trimIndent(),
            metacognition
        )

        // when
        val phenomena = executor.execute("Phenomenon.Impediment(describe(answer))", metacognition).output

        // then
        assert(phenomena == listOf(text("Impediment(reason=answer is 42)")))
    }

    @Test
    fun `should declare nothing of a skill to the scripts of a cogitation which did not load it`() = runTest(timeout = 5.minutes) {
        // when
        val result = executor.execute("http", TestMetacognition()).result

        // then
        assert((result.single() as Phenomenon.Impediment).reason.contains("Unresolved reference 'http'"))
    }

    @Test
    fun `should declare what a skill provides once the cogitation of the intent loaded it`() = runTest(timeout = 5.minutes) {
        // when
        val result = executor.execute("metacognition.cogitation().depth", TestMetacognition(), setOf("metacognition")).output

        // then
        assert(result == listOf(text("0")))
    }

    @Test
    fun `should keep the skills loaded by the script of an intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "agency.use(\"http\", \"python\")\nagency.use(\"metacognition\")",
            TestMetacognition(),
            skills = listOf("http", "python", "metacognition")
        )

        // then
        assert(executed.skills == listOf("http", "python", "metacognition"))
        assert(executed.result.isEmpty())
    }

    @Test
    fun `should refuse a skill declared to the session to a cogitation which did not load it`() = runTest(timeout = 5.minutes) {
        // given
        // e.g. an invoked cogitation sharing the REPL of its invoker, which loaded the skill
        executor.execute("metacognition.cogitation().depth", TestMetacognition(), setOf("metacognition"))

        // when
        val result = executor.execute("metacognition.cogitation().depth", TestMetacognition()).result

        // then
        val reason = (result.single() as Phenomenon.Impediment).reason
        assert("The skill metacognition is not used by this cogitation" in reason && "agency.use(\"metacognition\")" in reason)
    }

    @Test
    fun `should execute a Python script of a cogitation which did not use python keeping its state`() = runTest(timeout = 5.minutes) {
        // given
        executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "factor = 6"), TestMetacognition())

        // when
        val result = executor.execute(
            Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "factor * 7"),
            TestMetacognition()
        ).result

        // then
        assert(result == listOf(text("42", "text/plain")))
    }

    @Test
    fun `should refuse python of Kotlin script to a cogitation which did not use python after its Python script`() = runTest(timeout = 5.minutes) {
        // given
        executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "factor = 6"), TestMetacognition())

        // when
        val result = executor.execute("python(\"factor * 7\")", TestMetacognition()).result

        // then
        assert(result.single() is Phenomenon.Impediment)
    }

    @Test
    fun `should provide cogitation of intent through metacognition and agency of current execution`() = runTest(timeout = 5.minutes) {
        // given
        val first = TestMetacognition()
        val second = TestMetacognition(Cogitation(constitution = Constitution("kept", "", "test-model"), enunciations = emptyList(), depth = 7))
        val firstExecuted = executor.execute("agency.perceive(\"first\")\nagency.invoke(\"first\", \"first\")", first)

        // when
        val secondExecuted = executor.execute(
            "agency.perceive(\"second\")\nagency.invoke(\"second\", \"second\")\nmetacognition.cogitation().depth",
            second,
            setOf("metacognition")
        )

        // then
        assert(firstExecuted.invoked.single().prompt == "first" && secondExecuted.invoked.single().prompt == "second")
        assert(firstExecuted.output == listOf(text("first")))
        assert(secondExecuted.output == listOf(text("second"), text("7")))
    }

    @Test
    fun `should launch coroutine outliving intent`() = runTest(timeout = 5.minutes) {
        // given
        executor.execute(
            """
            val started = CompletableDeferred<String>()
            val job = launch { started.complete("launched") }
            """.trimIndent(),
            TestMetacognition()
        )

        // when
        val phenomena = executor.execute("job.join(); started.await()", TestMetacognition()).output

        // then
        assert(phenomena == listOf(text("launched")))
    }

    @Test
    fun `should call suspend function directly in intent`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            """
            delay(1)
            coroutineScope { async { 42 }.await() }
            """.trimIndent(),
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("42")))
    }

    // The thread of a session is not interrupted as its intent is cancelled, see ScriptSession of xemantic-kotlin-script,
    // so that a process the intent executes would run to its end, and the next intents of the session would wait for it.
    @Test
    fun `should destroy process of cancelled intent and execute the next one`() = runTest(timeout = 5.minutes) {
        // given
        val started = createTempDirectory().resolve("started")

        // when
        val next = withContext(Dispatchers.Default) {
            coroutineScope {
                val slow = async {
                    executor.execute("Path(\"$started\").writeText(\"\")\nagency.bash(\"sleep 600\", timeout = 20.minutes)", TestMetacognition())
                }
                while (!started.exists()) delay(10.milliseconds)
                slow.cancel()
            }
            // the intents of a session execute one after another, so this one waits until the slow one ends
            executor.execute("6 * 7", TestMetacognition()).output
        }

        // then
        assert(next == listOf(text("42")))
    }

    // The functions of the agency suspend, so a helper calling one, as models wrote them, e.g. `fun sh(cmd: String) = agency.bash(cmd)`,
    // has to be declared suspend, which the error tells.
    @Test
    fun `should impede function calling agency which does not suspend`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            """
            fun sh(command: String): String = agency.bash(command).stdout
            sh("echo 42")
            """.trimIndent(),
            TestMetacognition()
        ).result

        // then
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert("can only be called from a coroutine or another suspend function" in reason)
    }

    // A function or class of inferred types, used in the intent declaring it, can still refer to what an earlier intent
    // declared through a val of the same intent.
    @Test
    fun `should use function and class referring to declaration of earlier intent through val of same intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()
        executor.execute("val sequence = \"gattaca\"", metacognition)

        // when
        val phenomena = executor.execute(
            """
            val bases = sequence
            fun prefix(length: Int) = bases.take(length)
            class Suffix(val length: Int) { val text = bases.takeLast(length) }
            prefix(3) + "-" + Suffix(3).text
            """.trimIndent(),
            metacognition
        ).output

        // then
        assert(phenomena == listOf(text("gat-aca")))
    }

    // The constitution tells to declare the types of a function used in the intent declaring it,
    // as the compiler then resolves what an earlier intent declared within it.
    @Test
    fun `should use function of declared type referring to declaration of earlier intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()
        executor.execute("val genome = \"gattaca\"", metacognition)

        // when
        val phenomena = executor.execute(
            """
            fun prefix(length: Int): String = genome.take(length)
            prefix(3)
            """.trimIndent(),
            metacognition
        ).output

        // then
        assert(phenomena == listOf(text("gat")))
    }

    // The REPL compiler of xemantic-kotlin-script before 0.3.0 could not resolve the declarations of earlier snippets
    // from a function of inferred type used in the snippet declaring it.
    @Test
    fun `should use function of inferred type referring to declaration of earlier intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()
        executor.execute("val genome = \"gattaca\"", metacognition)

        // when
        val phenomena = executor.execute(
            """
            fun prefix(length: Int) = genome.take(length)
            prefix(3)
            """.trimIndent(),
            metacognition
        ).output

        // then
        assert(phenomena == listOf(text("gat")))
    }

    @Test
    fun `should use class with properties of declared types referring to declaration of earlier intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()
        executor.execute("val genome = \"gattaca\"", metacognition)

        // when
        val phenomena = executor.execute(
            """
            class Suffix(val length: Int) { val text: String = genome.takeLast(length) }
            Suffix(3).text
            """.trimIndent(),
            metacognition
        ).output

        // then
        assert(phenomena == listOf(text("aca")))
    }

    @Test
    fun `should use suspend function of declared type referring to agency in intent declaring it`() = runTest(timeout = 5.minutes) {
        // given
        val server = serve("/seq") { exchange ->
            val body = """{"seq": "${exchange.requestURI.path.substringAfterLast('/')}"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/seq"

        // when
        // as Claude wrote it, with the type declared
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.request.*
                import kotlinx.serialization.json.*

                suspend fun seq(id: String): String = http.get("$$url/$id").body<JsonElement>().node["seq"].string
                seq("MKSIY")
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("MKSIY")))
    }

    /** Serves the [handler] on a free port of the loopback address, until stopped. */
    private fun serve(path: String, handler: HttpHandler): HttpServer =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext(path, handler)
            // handles requests concurrently, like a real server
            executor = Executors.newCachedThreadPool()
            start()
        }

    @Test
    fun `should post and receive JSON with http client of scripts`() = runTest(timeout = 5.minutes) {
        // given
        // responds with the method and the question posted, and the answer, with a field to ignore
        val server = serve("/answer") { exchange ->
            val question = exchange.requestBody.readBytes().decodeToString().substringAfter("\"question\":\"").substringBefore('"')
            val body = """{"question": "${exchange.requestMethod} $question", "answer": 42, "unknown": true}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/answer"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.plugins.*
                import io.ktor.client.request.*
                import io.ktor.http.*
                import kotlinx.serialization.json.*

                val json = http.post("$$url") {
                    timeout { requestTimeoutMillis = 300_000 }
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject { put("question", "ultimate") })
                }.body<JsonObject>()
                "${json["question"]!!.jsonPrimitive.content}: ${json["answer"]!!.jsonPrimitive.int}"
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("POST ultimate: 42")))
    }

    @Test
    fun `should receive JSON as data class declared by intent with http client of scripts`() = runTest(timeout = 5.minutes) {
        // given
        // responds with the answer, and a field to ignore
        val server = serve("/answer") { exchange ->
            val body = """{"question": "ultimate", "answer": 42, "unknown": true}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/answer"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.request.*
                import kotlinx.serialization.Serializable

                @Serializable
                data class Answer(val question: String, val answer: Int)

                val answer = http.get("$$url").body<Answer>()
                "${answer.question}: ${answer.answer}"
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("ultimate: 42")))
    }

    @Test
    fun `should navigate JSON Lines of a file importing nothing`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempFile(suffix = ".jsonl")
        file.writeText("""{"type": "user"}""" + "\n" + """{"type": "assistant", "content": [{"text": "42"}]}""" + "\n")

        // when
        // a forgotten import of kotlinx.serialization.json failed a whole intent of the json skill
        val phenomena = executor.execute(
            $$"""
            val last = parseJsonLines(Path("$${file.invariantSeparatorsPathString}").readText()).last { it["type"].string == "assistant" }
            last["content"][0]["text"].string
            """.trimIndent(),
            TestMetacognition(), emptySet()
        ).output

        // then
        assert(phenomena == listOf(text("42")))
    }

    @Test
    fun `should navigate JSON received as JsonElement as a node by http client of scripts`() = runTest(timeout = 5.minutes) {
        // given
        val server = serve("/gene") { exchange ->
            val body = """{"id": "GCG", "Transcript": [{"id": "T1", "is_canonical": false}, {"id": "T2", "is_canonical": true, "Translation": {"id": "P2"}}]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/gene"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.request.*
                import kotlinx.serialization.json.*

                val gene = http.get("$$url").body<JsonElement>().node
                val canonical = gene["Transcript"].list.first { it["is_canonical"].boolean }
                "${gene["id"].string}: ${canonical["id"].string} ${canonical["Translation"]["id"].string}"
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("GCG: T2 P2")))
    }

    @Test
    fun `should send requests concurrently with http client of scripts`() = runTest(timeout = 5.minutes) {
        // given
        // each request waits for the other two to arrive, so requests sent one after another fail with 503
        val arrivals = CyclicBarrier(3)
        val server = serve("/item") { exchange ->
            val id = exchange.requestURI.path.substringAfterLast('/')
            val arrivedTogether = try {
                arrivals.await(30, TimeUnit.SECONDS)
                true
            } catch (_: Exception) {
                false
            }
            val body = """{"id": "$id"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (arrivedTogether) 200 else 503, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/item"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.request.*
                import kotlinx.coroutines.sync.*
                import kotlinx.serialization.json.*

                val ids = listOf("a", "b", "c")
                val permits = Semaphore(5)
                val items = coroutineScope {
                    ids.map { id ->
                        async { permits.withPermit { http.get("$$url/$id").body<JsonElement>().node } }
                    }.awaitAll()
                }
                items.joinToString { it["id"].string }
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("a, b, c")))
    }

    @Test
    fun `should append to string builder in its scope opened by intent`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            $$"""
            val report = StringBuilder()
            for ((name, length) in listOf("dog" to 180, "cow" to 180)) report {
                +"$name: $length aa\n"
            }
            report
            """.trimIndent(),
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("dog: 180 aa\ncow: 180 aa\n")))
    }

    @Test
    fun `should append with unary plus in buildString of intent`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            $$"""
            buildString {
                for ((name, length) in listOf("dog" to 180, "cow" to 180)) +"$name: $length aa\n"
            }
            """.trimIndent(),
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("dog: 180 aa\ncow: 180 aa\n")))
    }

    @Test
    fun `should append every part joined with plus after unary plus in intent`() = runTest(timeout = 5.minutes) {
        // when
        // as cognizers write it, e.g. deepseek
        val phenomena = executor.execute(
            $$"""
            fun digest(name: String) = "$name: present"
            buildString {
                +"DOG: " + digest("GCG") + "\n"
                +digest("GLP1R") + "\n"
            }
            """.trimIndent(),
            TestMetacognition()
        ).output

        // then
        assert(phenomena == listOf(text("DOG: GCG: present\nGLP1R: present\n")))
    }

    @Test
    fun `should use File without importing it`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempFile(suffix = ".txt")
        file.writeText("42")

        // when
        // a forgotten import of java.io.File failed whole intents, as models reach for it rather than for paths
        val result = executor.execute(
            $$"""File("$${file.invariantSeparatorsPathString}").readText()""",
            TestMetacognition()
        ).output

        // then
        assert(result == listOf(text("42")))
    }

    @Test
    fun `should not append with plus to an appendable outside the scope of a builder`() = runTest(timeout = 5.minutes) {
        // when
        // plus appends only after unary plus, never making + mutate any StringBuilder of a script
        val result = executor.execute(
            """
            val line = StringBuilder("dog")
            line + "\n"
            """.trimIndent(),
            TestMetacognition()
        ).result

        // then
        assert((result.single() as Phenomenon.Impediment).reason.contains("error: "))
    }

    @Test
    fun `should retry request limited by rate with http client of scripts`() = runTest(timeout = 5.minutes) {
        // given
        // limits the rate of the first request, telling to retry right away, and serves the second one
        val requests = AtomicInteger()
        val server = serve("/limited") { exchange ->
            if (requests.incrementAndGet() == 1) {
                exchange.responseHeaders.add("Retry-After", "0")
                exchange.sendResponseHeaders(429, -1)
                exchange.close()
            } else {
                val body = "served".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        val url = "http://localhost:${server.address.port}/limited"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.request.*
                import io.ktor.client.statement.*

                http.get("$$url").bodyAsText()
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("served")))
        assert(requests.get() == 2)
    }

    // The example of the HTTP section of the constitution, as it is written there.
    @Test
    fun `should run JSON example of constitution digesting with buildString`() = runTest(timeout = 5.minutes) {
        // given
        val server = serve("/items") { exchange ->
            val body = """{"name": "honest annie", "stock": {"count": 3}, "price": 4.2, "tags": [{"label": "kotlin", "active": true}, {"label": "old", "active": false}, {"label": "agent", "active": true}]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val url = "http://localhost:${server.address.port}/items"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.call.*
                import io.ktor.client.request.*
                import kotlinx.serialization.json.*

                val item = http.get("$$url/42").body<JsonElement>().node
                val tags = item["tags"].list.filter { it["active"].boolean }.map { it["label"].string }
                buildString {
                    +"${item["name"].string}: ${item["stock"]["count"].int} in stock, price ${item.getOrNull("price")?.double}\n"
                    for (tag in tags) +"- $tag\n"
                }
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).output
        } finally {
            server.stop(0)
        }

        // then
        assert(phenomena == listOf(text("honest annie: 3 in stock, price 4.2\n- kotlin\n- agent\n")))
    }

    @Test
    fun `should fail intent on error status received by http client of scripts`()= runTest(timeout = 5.minutes) {
        // given
        val server = serve("/missing") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        val url = "http://localhost:${server.address.port}/missing"

        // when
        val phenomena = try {
            executor.execute(
                $$"""
                import io.ktor.client.request.*
                import io.ktor.client.statement.*

                http.get("$$url").bodyAsText()
                """.trimIndent(),
                TestMetacognition(), usedSkills
            ).result
        } finally {
            server.stop(0)
        }

        // then
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert("404" in reason)
    }

    @Test
    fun `should impede intent using Python which cannot be prepared, telling to run Python as a process`() = runTest(timeout = 5.minutes) {
        // given
        val unprepared = SessionScriptExecutor(preparePython = { error("No jep in the Python of the host") })

        // when
        val phenomena = unprepared.use {
            it.execute("python(\"6 * 7\")", TestMetacognition(), usedSkills).result
        }

        // then
        val reason = (phenomena.single() as Phenomenon.Impediment).reason
        assert("python is unavailable" in reason)
        assert("No jep in the Python of the host" in reason)
        assert("agency.execute(listOf(\"python3\"" in reason)
    }

    @Test
    fun `should close executor again after Python was used`() = runTest(timeout = 5.minutes) {
        // given
        val used = SessionScriptExecutor()
        used.execute("python(\"6 * 7\")", TestMetacognition(), usedSkills)
        used.close()

        // when
        val closedAgain = runCatching { used.close() }

        // then
        assert(closedAgain.isSuccess)
    }

    @Test
    fun `should keep Python state across intents`() = runTest(timeout = 5.minutes) {
        // given
        executor.execute("python(\"import math\\nfactor = 6\")", TestMetacognition(), usedSkills)

        // when
        val phenomena = executor.execute("python(\"math.prod([factor, 7])\")", TestMetacognition(), usedSkills).output

        // then
        assert(phenomena == listOf(text("42")))
    }

    @Test
    fun `should exchange values between Kotlin and Python`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            """
            python["numbers"] = listOf(1, 2, 3)
            python("squares = [n * n for n in numbers]")
            (python("squares") as List<*>).joinToString()
            """.trimIndent(),
            TestMetacognition(), usedSkills
        ).output

        // then
        assert(phenomena == listOf(text("1, 4, 9")))
    }

    @Test
    fun `should call a Kotlin function from Python`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            """
            python["square"] = { n: Long -> n * n }
            (python("[square(n) for n in range(4)]") as List<*>).joinToString()
            """.trimIndent(),
            TestMetacognition(), usedSkills
        ).output

        // then
        assert(phenomena == listOf(text("0, 1, 4, 9")))
    }

    @Test
    fun `should perceive what Python printed before the value of intent`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "python(\"print('hello')\\nimport sys\\nprint('warning', file=sys.stderr)\\n6 * 7\")",
            TestMetacognition(), usedSkills
        )

        // then
        assert(executed.result == listOf(text("Printed by Python:\nhello\nwarning", "text/plain")))
        assert(executed.output == listOf(text("42")))
    }

    @Test
    fun `should perceive what Python printed before failing`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(
            "python(\"print('before')\\nraise ValueError('boom')\")",
            TestMetacognition(), usedSkills
        ).result

        // then
        assert(phenomena.size == 2)
        assert(phenomena.first() == text("Printed by Python:\nbefore", "text/plain"))
        assert((phenomena.last() as Phenomenon.Impediment).reason.contains("ValueError"))
        assert((phenomena.last() as Phenomenon.Impediment).reason.contains("boom"))
    }

    @Test
    fun `should not perceive what Python of another executor printed`() = runTest(timeout = 5.minutes) {
        // given
        SessionScriptExecutor().use { other ->
            other.execute("python(\"x = 1\")", TestMetacognition(), usedSkills)
            executor.execute("python(\"x = 2\")", TestMetacognition(), usedSkills)

            // when
            val printed = other.execute("python(\"print(x)\")", TestMetacognition(), usedSkills).result
            val nothing = executor.execute("python(\"x\")", TestMetacognition(), usedSkills).output

            // then
            assert(printed == listOf(text("Printed by Python:\n1", "text/plain")))
            assert(nothing == listOf(text("2")))
        }
    }

    @Test
    fun `should digest what Python printed`() = runTest(timeout = 5.minutes) {
        // when
        val executed = executor.execute(
            "python(\"for i in range(200000): print(i)\")",
            TestMetacognition(), usedSkills
        )

        // then
        val printed = executed.text(executed.result.single())
        assert(printed.length in 1_000_000..1_001_000)
        assert(printed.startsWith("Printed by Python:\n0\n1\n"))
        assert(printed.contains(Regex("\\d+ more characters omitted")))
        val file = Regex("the whole text being in (\\S+)$").find(printed)?.groupValues?.get(1)
        assert(file != null && Path(file).readText() == (0 until 200_000).joinToString("\n"))
    }

    @Test
    fun `should execute a process of the executor through the agency of the intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()

        // when
        val phenomena = executor.execute("agency.bash(\"echo hello\").stdout", metacognition).output

        // then
        assert(phenomena == listOf(text("hello\n")))
    }

    @Test
    fun `should resolve the declarations of the executor through the agency of the intent`() = runTest(timeout = 5.minutes) {
        // given
        val metacognition = TestMetacognition()

        // when
        val resolved = executor.execute("agency.resolveDeclaration(\"com.xemantic.annie.Agency\")", metacognition)
        val searched = executor.execute("agency.searchDeclarations(\"ScriptExecutor\")", metacognition)

        // then
        assert("interface Agency" in resolved.text(resolved.output.single()))
        assert("com.xemantic.annie.ScriptExecutor" in searched.text(searched.output.single()))
    }

    @Test
    fun `should refuse a process and a perception to the agency of an intent already executed`() = runTest(timeout = 5.minutes) {
        // given
        val released = "annie.test.released.${randomId()}"
        val stray = "annie.test.stray.${randomId()}"
        executor.execute(
            """
            Thread {
                while (System.getProperty("$released") == null) Thread.sleep(10)
                // the functions of the agency suspend, called from a thread of its own within runBlocking
                val executed = runCatching { runBlocking { agency.bash("echo late") } }
                val perceived = runCatching { runBlocking { agency.perceive("late") } }
                System.setProperty("$stray", listOf(executed, perceived).joinToString("\n") { it.exceptionOrNull()?.message ?: "done" })
            }.start()
            """.trimIndent(),
            TestMetacognition()
        )

        // when
        System.setProperty(released, "true")
        while (System.getProperty(stray) == null) Thread.sleep(10)

        // then
        val refusal = "The intent is executed, its agency cannot be used anymore"
        assert(System.getProperty(stray) == "$refusal\n$refusal")
    }

    @Test
    fun `should perceive what Python script of intent printed and the repr of its value`() = runTest(timeout = 5.minutes) {
        // given
        val intent = Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "print('hello')\nitems = [1, 'a', None]\n{'items': items, 'ok': True}")

        // when
        val phenomena = executor.execute(intent, TestMetacognition(), usedSkills).result

        // then
        assert(phenomena == listOf(
            text("hello", "text/plain"),
            text("{'items': [1, 'a', None], 'ok': True}", "text/plain")
        ))
    }

    @Test
    fun `should perceive nothing of Python script ending with statement or None`() = runTest(timeout = 5.minutes) {
        // when
        val statement = executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "x = 1"), TestMetacognition(), usedSkills).result
        val none = executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "None"), TestMetacognition(), usedSkills).result

        // then
        assert(statement.isEmpty())
        assert(none.isEmpty())
    }

    @Test
    fun `should share state between Python scripts and python of Kotlin scripts`() = runTest(timeout = 5.minutes) {
        // given
        executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "import math\nfactor = 6"), TestMetacognition(), usedSkills)

        // when
        val phenomena = executor.execute("python(\"math.prod([factor, 7])\")", TestMetacognition(), usedSkills).output

        // then
        assert(phenomena == listOf(text("42")))
    }

    @Test
    fun `should impede Python script failing`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "1 / 0"), TestMetacognition(), usedSkills).result

        // then
        assert("ZeroDivisionError" in (phenomena.single() as Phenomenon.Impediment).reason)
    }

    @Test
    fun `should perceive output error and exit code of bash script of intent`() = runTest(timeout = 5.minutes) {
        // given
        val intent = Phenomenon.Intent(language = Phenomenon.Intent.Language.BASH, script = "echo out\necho err >&2\nexit 3")

        // when
        val phenomena = executor.execute(intent, TestMetacognition()).result

        // then
        assert(phenomena == listOf(text("out\nstandard error:\nerr\nexit code: 3", "text/plain")))
    }

    @Test
    fun `should perceive only exit code of bash script printing nothing`() = runTest(timeout = 5.minutes) {
        // when
        val phenomena = executor.execute(Phenomenon.Intent(language = Phenomenon.Intent.Language.BASH, script = "true"), TestMetacognition()).result

        // then
        assert(phenomena == listOf(text("exit code: 0", "text/plain")))
    }

    @Test
    fun `should apply edits before bash script of intent`() = runTest(timeout = 5.minutes) {
        // given
        val file = createTempDirectory().resolve("notes.txt")
        val intent = Phenomenon.Intent(edits = listOf(Edit(path = file.toString(), new = "edited\n")), language = Phenomenon.Intent.Language.BASH, script = "cat $file")

        // when
        val executed = executor.execute(intent, TestMetacognition())
        val phenomena = executed.result

        // then
        assert(phenomena.size == 2)
        assert(executed.text(phenomena.first()).startsWith("Wrote $file"))
        assert(phenomena.last() == text("edited\nexit code: 0", "text/plain"))
    }

    @Test
    fun `should destroy bash script of intent once its timeout elapses`() = runTest(timeout = 5.minutes) {
        // given
        val intent = Phenomenon.Intent(language = Phenomenon.Intent.Language.BASH, script = "echo started\nsleep 600", timeout = 1.seconds)

        // when
        val phenomena = executor.execute(intent, TestMetacognition()).result

        // then
        assert(phenomena == listOf(text("started\ndestroyed as its timeout of 1s elapsed", "text/plain")))
    }

    @Test
    fun `should impede Kotlin script of intent suspended once its timeout elapses`() = runTest(timeout = 5.minutes) {
        // given
        val intent = Phenomenon.Intent(script = "delay(600_000)", timeout = 1.seconds)

        // when
        val phenomena = withContext(Dispatchers.Default) { executor.execute(intent, TestMetacognition()).result }

        // then
        assert("timeout of 1s" in (phenomena.single() as Phenomenon.Impediment).reason)
    }

    @Test
    fun `should impede Python script of intent once its timeout elapses`() = runTest(timeout = 5.minutes) {
        // given
        val intent = Phenomenon.Intent(language = Phenomenon.Intent.Language.PYTHON, script = "import time\ntime.sleep(3)", timeout = 1.seconds)

        // when
        val phenomena = withContext(Dispatchers.Default) { executor.execute(intent, TestMetacognition(), usedSkills).result }

        // then
        assert("timeout of 1s" in (phenomena.single() as Phenomenon.Impediment).reason)
    }

}
