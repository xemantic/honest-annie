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

package com.xemantic.annie.evals

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.readText
import com.xemantic.annie.textOf
import com.xemantic.kotlin.test.assert
import kotlinx.serialization.json.Json
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test

class ReportTest {

    /**
     * Records the cogitation of the [enunciations] in the [dir], as the recorder of the harness does: as JSON,
     * the content of each of the [texts] in a file of its own, told by its ref.
     */
    private fun record(dir: Path, enunciations: List<Enunciation>, texts: List<Pair<Phenomenon.Text, ByteArray>>) {
        dir.createDirectories()
        dir.resolve(COGITATION_FILE).writeText(
            Json.encodeToString(Cogitation.serializer(), Cogitation(constitution = Constitution("", "test-model"), enunciations = enunciations))
        )
        texts.forEachIndexed { index, [_, content] -> dir.resolve("text-$index.md").writeBytes(content) }
        dir.resolve(CONTENTS_FILE).writeText(
            texts.mapIndexed { index, [text, _] -> "\"${text.ref}\": \"text-$index.md\"" }.joinToString(prefix = "{", postfix = "}")
        )
    }

    private fun intent(id: String) = Enunciation(actant = Actant.SELF, phenomena = listOf(Phenomenon.Intent(script = "…", id = id)))

    @Test
    fun `should load the recorded tree of a cogitation with the content of its texts`() {
        // given
        val dir = createTempDirectory("annie-evals-")
        val task = textOf("task")
        val prompt = textOf("judge")
        val judged = textOf("1: NUM")
        record(dir.resolve("root"), listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(task.first)), intent("i1")), listOf(task))
        record(
            dir.resolve("root/002-1-invoked"),
            listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(prompt.first)), intent("c1"), Enunciation(actant = Actant.SELF, phenomena = listOf(judged.first), rests = true)),
            listOf(prompt, judged)
        )

        // when
        val root = recordedRoots(dir).single()

        // then
        assert(root.dir == dir.resolve("root") && root.cogitation.enunciations.size == 2)
        assert(root.contents.readText(root.cogitation.enunciations[0].phenomena[0]) == "task")
        val invoked = root.invoked.single()
        assert(invoked.contents.readText(invoked.cogitation.enunciations[2].phenomena[0]) == "1: NUM")
        assert(root.tree.map { it.dir.fileName.toString() } == listOf("root", "002-1-invoked"))
    }

    @Test
    fun `should report the rate of each check over the runs recorded in a directory`() {
        // given
        val dir = createTempDirectory("annie-evals-")
        val task = textOf("task")
        val answer = textOf("Answer: 7")
        val note = textOf("Retained 2 instances as found")
        val found = textOf("a\nb").let { [text, content] -> text.copy(perceived = false, name = "found") to content }
        val start = listOf(Enunciation(actant = Actant.SELF, phenomena = listOf(task.first)), intent("i1"))
        record(dir.resolve("task-1/2026"), start + Enunciation(actant = Actant.SELF, phenomena = listOf(answer.first), rests = true), listOf(task, answer))
        record(dir.resolve("task-2/2026"), start + Enunciation(actant = Actant.SELF, phenomena = listOf(found.first, note.first), rests = true), listOf(task, found, note))

        // when
        val checked = report(dir, listOf(rootRestedRetaining))

        // then
        assert(checked.single().runs == 2 && checked.single().findings == mapOf("task-2" to listOf("2026#003 retained found")))
        assert(checked.described() == "  root-rested-retaining  1 of 2 runs, 1 finding(s): task-2\n")
        assert(checked.json() == """{"root-rested-retaining":{"description":"The intent resting the root retains nothing, as no script reads it","runs":2,"findings":{"task-2":["2026#003 retained found"]}}}""")
    }

}
