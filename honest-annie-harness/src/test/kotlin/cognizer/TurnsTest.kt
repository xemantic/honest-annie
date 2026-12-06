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

package com.xemantic.annie.harness.cognizer

import com.xemantic.annie.harness.content
import com.xemantic.annie.readBytes
import com.xemantic.annie.harness.data
import com.xemantic.annie.harness.monologue
import com.xemantic.annie.harness.output
import com.xemantic.annie.harness.testContents
import com.xemantic.annie.harness.text
import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.harness.host.newConstitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Inference
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.skill
import com.xemantic.kotlin.test.assert
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.time.Instant

class TurnsTest {

    private val initiated = Instant.parse("2026-10-24T10:15:30Z")

    private val computer = Actant(type = Actant.Type.COMPUTER, name = "user's computer")

    @Test
    fun `should head first turn with depth of cogitation and each enunciation with its actant`() {
        // given
        val intent = Phenomenon.Intent(script = "6 * 7", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("judge"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(
                    actant = computer,
                    initiated = initiated,
                    respondsTo = intent.id,
                    phenomena = listOf(Phenomenon.Impediment("boom"))
                )
            ),
            depth = 2
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(turns.size == 3)
        assert((turns[0] as Turn.User).parts == listOf(Perceived.Text("""
            <annie:cogitation depth="2"/>
            <annie:enunciation actant="self" initiated="2026-10-24T10:15:30Z">
            <annie:text>
            judge
            </annie:text>
            </annie:enunciation>
        """.trimIndent())))
        assert((turns[1] as Turn.Assistant).parts == listOf("6 * 7"))
        assert((turns[2] as Turn.User).parts == listOf(Perceived.Result("call_1", listOf(Perceived.Text("""
            <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
            <annie:impediment>
            boom
            </annie:impediment>
            </annie:enunciation>
        """.trimIndent())))))
    }

    @Test
    fun `should perceive document of skill tagged by its name`() {
        // given
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(Enunciation(
                actant = Actant.SELF,
                initiated = initiated,
                phenomena = listOf(text("judge"), testContents.skill("python", "# The python skill"))
            )),
            depth = 1
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts == listOf(Perceived.Text("""
            <annie:cogitation depth="1"/>
            <annie:enunciation actant="self" initiated="2026-10-24T10:15:30Z">
            <annie:text>
            judge
            </annie:text>
            <annie:skill name="python">
            # The python skill
            </annie:skill>
            </annie:enunciation>
        """.trimIndent())))
    }

    @Test
    fun `should perceive documents of skills leading the task apart before its heading as a shared prefix`() {
        // given
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(Enunciation(
                actant = Actant.SELF,
                initiated = initiated,
                phenomena = listOf(
                    testContents.skill("http", "# The http skill"),
                    testContents.skill("json", "# The json skill"),
                    text("judge")
                )
            )),
            depth = 1
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts == listOf(
            Perceived.Text("<annie:cogitation depth=\"1\"/>\n<annie:skill name=\"http\">\n# The http skill\n</annie:skill>", shared = true),
            Perceived.Text("<annie:skill name=\"json\">\n# The json skill\n</annie:skill>", shared = true),
            Perceived.Text("<annie:enunciation actant=\"self\" initiated=\"2026-10-24T10:15:30Z\">\n<annie:text>\njudge\n</annie:text>\n</annie:enunciation>")
        ))
    }

    @Test
    fun `should perceive impediment of a tool call it could not execute only as the response of the computer`() {
        // given
        val inference = Inference(model = "m", provider = "p", tokens = emptyMap())
        val impediment = Phenomenon.Impediment("Your call carried no script")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    phenomena = listOf(text("Found it."), impediment),
                    inference = inference
                ),
                Enunciation(actant = computer, initiated = initiated, phenomena = listOf(impediment))
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(turns.size == 3)
        assert((turns[1] as Turn.Assistant).parts == listOf("Found it."))
        assert((turns[2] as Turn.User).parts == listOf(Perceived.Text("""
            <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
            <annie:impediment>
            Your call carried no script
            </annie:impediment>
            </annie:enunciation>
        """.trimIndent())))
        // nor is the text along the call the output of the cogitation
        assert(cogitation.output.isEmpty())
    }

    @Test
    fun `should perceive output of intent, response to it, and outcomes of cogitations it invoked as result of its tool call`() {
        // given
        val intent = Phenomenon.Intent(script = "agency.invoke(\"judge\", \"judge\")", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("so far"))),
                Enunciation(
                    actant = computer,
                    initiated = initiated,
                    respondsTo = intent.id,
                    phenomena = listOf(text("Spent", "text/plain"))
                ),
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    respondsTo = "c1",
                    phenomena = listOf(text("judged"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(turns.size == 3)
        // the id of the invoked cogitation is never rendered, its outcome perceived in the order of the invocations,
        // within the result of the intent invoking it, headed as an outcome:
        // as an actant of self the model takes it for its own words, and after the result for the words of the user
        assert((turns[2] as Turn.User).parts == listOf(
            Perceived.Result("call_1", listOf(Perceived.Text("""
                <annie:enunciation actant="self" initiated="2026-10-24T10:15:30Z">
                <annie:text>
                so far
                </annie:text>
                </annie:enunciation>
                <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
                <annie:text content-type="text/plain">
                Spent
                </annie:text>
                </annie:enunciation>
                <annie:enunciation actant="self" initiated="2026-10-24T10:15:30Z">
                <annie:text>
                judged
                </annie:text>
                </annie:enunciation>
            """.trimIndent())))
        ))
    }

    @Test
    fun `should perceive an outcome headed by the name of its invocation and only the named markup of a text and of an image not perceived`() {
        // given
        val intent = Phenomenon.Intent(script = "agency.invoke(\"judge\", \"judge\")", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(actant = computer, initiated = initiated, respondsTo = intent.id, phenomena = listOf(text("Spent", "text/plain"))),
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    respondsTo = "c1",
                    invocation = "judge",
                    phenomena = listOf(
                        text("3 judged").copy(name = "summary"),
                        text("1: NUM\n2: LOC\n3: NUM", "text/plain").copy(perceived = false, name = "judgments"),
                        data(redPixelPng, "image/png").copy(perceived = false, name = "pixel")
                    )
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns[2] as Turn.User).parts == listOf(
            Perceived.Result("call_1", listOf(Perceived.Text("""
                <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
                <annie:text content-type="text/plain">
                Spent
                </annie:text>
                </annie:enunciation>
                <annie:enunciation actant="self" invocation="judge" initiated="2026-10-24T10:15:30Z">
                <annie:text name="summary">
                3 judged
                </annie:text>
                <annie:text name="judgments" content-type="text/plain" length="20" lines="3" perceived="false"/>
                <annie:data name="pixel" content-type="image/png" size="70" perceived="false"/>
                </annie:enunciation>
            """.trimIndent())))
        ))
    }

    @Test
    fun `should keep perceiving only the markup of a text not perceived once a later intent read it`() {
        // given
        val invoking = Phenomenon.Intent(script = "agency.invoke(\"judge\", \"judge\")", id = "call_1")
        val reading = Phenomenon.Intent(script = "agency.readText(\"judge/judgments\")", id = "call_2")
        val judgments = text("1: NUM", "text/plain").copy(perceived = false, name = "judgments")
        val invoked = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(invoking)),
                Enunciation(actant = computer, initiated = initiated, respondsTo = invoking.id, phenomena = listOf(text("Spent", "text/plain"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, respondsTo = "c1", invocation = "judge", phenomena = listOf(judgments))
            )
        )
        val read = invoked.copy(enunciations = invoked.enunciations + listOf(
            Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(reading)),
            Enunciation(actant = computer, initiated = initiated, respondsTo = reading.id, phenomena = listOf(text("1: NUM", "text/plain")))
        ))

        // when
        val before = invoked.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })
        val after = read.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(after.take(before.size).map { it.parts() } == before.map { it.parts() })
        assert("perceived=\"false\"" in ((before.last() as Turn.User).parts.single() as Perceived.Result).parts.toString())
        assert((after.last() as Turn.User).parts == listOf(Perceived.Result("call_2", listOf(Perceived.Text("""
            <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
            <annie:text content-type="text/plain">
            1: NUM
            </annie:text>
            </annie:enunciation>
        """.trimIndent())))))
    }

    @Test
    fun `should perceive image responding to intent within result of its tool call`() {
        // given
        val intent = Phenomenon.Intent(script = "render()", id = "call_1")
        val image = data(redPixelPng, "image/png")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("draw"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(actant = computer, initiated = initiated, respondsTo = intent.id, phenomena = listOf(image))
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns[2] as Turn.User).parts == listOf(Perceived.Result("call_1", listOf(
            Perceived.Text("""
                <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
                <annie:data content-type="image/png" size="70"/>
            """.trimIndent()),
            Perceived.Image(testContents.readBytes(image), "image/png"),
            // the element of the enunciation closed after the attachment
            Perceived.Text("</annie:enunciation>")
        ))))
    }

    @Test
    fun `should tell tool call of intent never executed as such, since every tool call needs its result`() {
        // given
        val intent = Phenomenon.Intent(script = "6 * 7", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(
                    actant = Actant(type = Actant.Type.HUMAN, name = "user"),
                    initiated = initiated,
                    phenomena = listOf(text("stop"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns[2] as Turn.User).parts == listOf(
            Perceived.Result("call_1", listOf(Perceived.Text(NOT_EXECUTED))),
            Perceived.Text("""
                <annie:enunciation actant="human" name="user" initiated="2026-10-24T10:15:30Z">
                <annie:text>
                stop
                </annie:text>
                </annie:enunciation>
            """.trimIndent())
        ))
    }

    @Test
    fun `should perceive image after its markup, and data which is not an image only as markup`() {
        // given
        val image = data(redPixelPng, "image/png")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(
                    actant = Actant(type = Actant.Type.HUMAN, name = "user"),
                    initiated = initiated,
                    phenomena = listOf(
                        text("what is it?"),
                        image,
                        // an error page mislabelled as an image, which an API would reject as one
                        data("<html>".encodeToByteArray(), "image/jpeg"),
                        text("and this?")
                    )
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(turns.size == 1)
        assert((turns[0] as Turn.User).parts == listOf(
            Perceived.Text("""
                <annie:cogitation depth="0"/>
                <annie:enunciation actant="human" name="user" initiated="2026-10-24T10:15:30Z">
                <annie:text>
                what is it?
                </annie:text>
                <annie:data content-type="image/png" size="70"/>
            """.trimIndent()),
            Perceived.Image(testContents.readBytes(image), "image/png"),
            Perceived.Text("""
                <annie:data content-type="image/jpeg" size="6"/>
                <annie:text>
                and this?
                </annie:text>
                </annie:enunciation>
            """.trimIndent())
        ))
    }

    @Test
    fun `should perceive image of generic content type by its detected media type`() {
        // given
        val image = data(redPixelPng, "application/octet-stream")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(
                    actant = Actant(type = Actant.Type.COMPUTER, name = "user's computer"),
                    initiated = initiated,
                    phenomena = listOf(image)
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts.takeLast(2) == listOf(Perceived.Image(testContents.readBytes(image), "image/png"), Perceived.Text("</annie:enunciation>")))
    }

    @Test
    fun `should perceive PDF document after its markup`() {
        // given
        val document = data(minimalPdf, "application/pdf")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(
                    actant = Actant(type = Actant.Type.COMPUTER, name = "user's computer"),
                    initiated = initiated,
                    phenomena = listOf(document)
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts == listOf(
            Perceived.Text("""
                <annie:cogitation depth="0"/>
                <annie:enunciation actant="computer" name="user's computer" initiated="2026-10-24T10:15:30Z">
                <annie:data content-type="application/pdf" size="${minimalPdf.size}"/>
            """.trimIndent()),
            Perceived.Document(testContents.readBytes(document)),
            Perceived.Text("</annie:enunciation>")
        ))
    }

    @Test
    fun `should perceive PDF document larger than any API accepts only as markup`() {
        // given
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(
                    actant = Actant(type = Actant.Type.COMPUTER, name = "user's computer"),
                    initiated = initiated,
                    phenomena = listOf(data(minimalPdf + ByteArray(MAX_DOCUMENT_SIZE), "application/pdf"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts.single() is Perceived.Text)
    }

    @Test
    fun `should perceive image larger than any API accepts only as markup`() {
        // given
        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(
                    actant = Actant(type = Actant.Type.COMPUTER, name = "user's computer"),
                    initiated = initiated,
                    phenomena = listOf(data(jpegHeader + ByteArray(MAX_IMAGE_SIZE), "image/jpeg"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert((turns.single() as Turn.User).parts.single() is Perceived.Text)
    }

    @Test
    fun `should replay text expressed by the cognizer in assistant turns, as commentary of an intent and as an answer`() {
        // given
        val inference = Inference(model = "scripted", provider = "test")
        val intent = Phenomenon.Intent(script = "6 * 7", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("compute"))),
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    phenomena = listOf(monologue("thought"), text("Computing it."), intent),
                    inference = inference
                ),
                Enunciation(actant = computer, initiated = initiated, respondsTo = intent.id, phenomena = listOf(text("42"))),
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    phenomena = listOf(text("The answer is 42.")),
                    inference = inference
                ),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("and twice that?")))
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { "<${it.content}>" }, text = { it })

        // then
        assert(turns.size == 5)
        assert((turns[1] as Turn.Assistant).parts == listOf("<thought>", "Computing it.", "6 * 7"))
        assert(turns[2] is Turn.User)
        assert((turns[3] as Turn.Assistant).parts == listOf("The answer is 42."))
        assert(((turns[4] as Turn.User).parts.single() as Perceived.Text).text.endsWith("\nand twice that?\n</annie:text>\n</annie:enunciation>"))
    }

    @Test
    fun `should perceive what an intent perceived in the result of its tool call, not as assistant text`() {
        // given
        val intent = Phenomenon.Intent(script = "agency.perceive(\"42\")", id = "call_1")
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("compute"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("42")))
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(turns.size == 3)
        assert((turns[1] as Turn.Assistant).parts == listOf("agency.perceive(\"42\")"))
        val result = (turns[2] as Turn.User).parts.single() as Perceived.Result
        assert((result.parts.single() as Perceived.Text).text.endsWith("\n42\n</annie:text>\n</annie:enunciation>"))
    }


    @Test
    fun `should cut text of tool result beyond 30000 characters telling how a script reads the rest`() {
        // given
        val intent = Phenomenon.Intent(script = "lines", id = "call_1")
        // 3,001 lines of 9 characters and a line break, the cut falling within the line 3,001
        val long = (1..3_001).joinToString("\n") { "line %04d".format(it) }
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(
                    actant = computer,
                    initiated = initiated,
                    respondsTo = intent.id,
                    phenomena = listOf(text("short", "text/plain"), text(long, "text/plain"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        val result = (turns[2] as Turn.User).parts.single() as Perceived.Result
        assert(result.parts == listOf(Perceived.Text(
            "<annie:enunciation actant=\"computer\" name=\"user's computer\" initiated=\"2026-10-24T10:15:30Z\">\n" +
                "<annie:text content-type=\"text/plain\">\nshort\n</annie:text>\n" +
                "<annie:text content-type=\"text/plain\">\n" + long.take(30_000) +
                "\n… 9 more characters omitted, of 3001 lines, read by " +
                "`metacognition.readText(metacognition.cogitation().enunciations[2].phenomena[1], 3001..3001)` in a Kotlin script, " +
                "once you use the `metacognition` skill\n</annie:text>\n</annie:enunciation>"
        )))
    }

    @Test
    fun `should tell to read the rest of a cut text of an outcome by the name it is also retained by`() {
        // given
        val intent = Phenomenon.Intent(script = "agency.invoke(\"judge\", \"judge\")", id = "call_1")
        // 3,001 lines of 9 characters and a line break, the cut falling within the line 3,001
        val long = (1..3_001).joinToString("\n") { "line %04d".format(it) }
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                // the outcome of a cogitation which enunciated what it retained too
                Enunciation(
                    actant = Actant.SELF,
                    initiated = initiated,
                    respondsTo = "invoked",
                    invocation = "judge",
                    phenomena = listOf(text(long, "text/plain").copy(perceived = false, name = "records"), text(long, "text/plain"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        val result = (turns[2] as Turn.User).parts.single() as Perceived.Result
        val perceived = (result.parts.single() as Perceived.Text).text
        assert("\n… 9 more characters omitted, of 3001 lines, read by `agency.readText(\"judge/records\", 3001..3001)` in a Kotlin script\n</annie:text>" in perceived)
        assert("metacognition" !in perceived)
    }

    @Test
    fun `should cut text of tool result before a character of two code units the cut falls within`() {
        // given
        val intent = Phenomenon.Intent(script = "reviews", id = "call_1")
        // the surrogate pair of the emoji taking the code units 29,999 and 30,000, the cut falling between them
        val long = "a".repeat(29_999) + "😁" + "b".repeat(10)
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text("task"))),
                Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(intent)),
                Enunciation(
                    actant = computer,
                    initiated = initiated,
                    respondsTo = intent.id,
                    phenomena = listOf(text(long, "text/plain"))
                )
            )
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        val result = (turns[2] as Turn.User).parts.single() as Perceived.Result
        val perceived = (result.parts.single() as Perceived.Text).text
        assert(perceived.none { it.isSurrogate() })
        assert("\n" + "a".repeat(29_999) + "\n… 12 more characters omitted, of 1 lines, " in perceived)
    }

    @Test
    fun `should perceive whole text of task beyond 30000 characters`() {
        // given
        val task = "a".repeat(40_000)
        val cogitation = Cogitation(
            constitution = newConstitution("", "test-model"),
            enunciations = listOf(Enunciation(actant = Actant.SELF, initiated = initiated, phenomena = listOf(text(task))))
        )

        // when
        val turns = cogitation.toTurns(testContents, intent = { it.script }, monologue = { null }, text = { it })

        // then
        assert(((turns.single() as Turn.User).parts.single() as Perceived.Text).text.endsWith("$task\n</annie:text>\n</annie:enunciation>"))
    }

}

/** A PNG of a single red pixel, encoded in Base64. */
const val redPixelPngBase64 =
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg=="

/** A PNG of a single red pixel. */
val redPixelPng: ByteArray = Base64.decode(redPixelPngBase64)

/** Bytes detected as a PDF, never parsed by the harness. */
val minimalPdf: ByteArray = "%PDF-1.7\n%%EOF\n".encodeToByteArray()

/** The parts of this turn, as turns are not compared by their parts. */
private fun Turn<*>.parts(): List<Any?> = when (this) {
    is Turn.User -> parts
    is Turn.Assistant<*> -> parts
}
