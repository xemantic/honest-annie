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

package com.xemantic.annie.harness

import com.xemantic.kotlin.test.assert
import kotlin.test.Test
import kotlin.test.assertFailsWith

class SkillsTest {

    private fun skill(name: String) = annieSkills.single { it.name == name }

    @Test
    fun `should load the skills of honest-annie in the order of their names`() {
        // when
        val names = annieSkills.map { it.name }

        // then
        assert(names == listOf("harness", "http", "json", "metacognition", "python"))
        assert(annieSkills.all { it.description.isNotBlank() && it.document.startsWith("# The ${it.name} skill\n") })
    }

    @Test
    fun `should parse a skill from its document headed by its front matter`() {
        // when
        val skill = skillOf("---\nname: browser\ndescription: Browsing: the web, by sessions\n---\n# The browser skill\n\nIt browses.\n")

        // then
        assert(skill == Skill(name = "browser", description = "Browsing: the web, by sessions", document = "# The browser skill\n\nIt browses."))
    }

    @Test
    fun `should parse the skills a skill uses from its front matter`() {
        // when
        val skill = skillOf("---\nname: browser\ndescription: Browsing\nuses: json, http\n---\n# The browser skill\n")

        // then
        assert(skill.uses == listOf("json", "http"))
    }

    @Test
    fun `should use the skills a skill uses before it`() {
        // given
        val skills = listOf(
            Skill("browser", "Browsing.", "", uses = listOf("http")),
            Skill("http", "Requests.", "", uses = listOf("json")),
            Skill("json", "JSON.", "")
        )

        // when
        val used = skills.using(listOf("browser", "json"))

        // then
        assert(used == listOf("json", "http", "browser"))
    }

    @Test
    fun `should describe each skill only by when to use it, telling how in its document`() {
        // when
        val [json, http] = skill("json") to skill("http")

        // then
        // a description telling how to do the work gives the cognizer a reason never to use the skill
        assert(annieSkills.all { it.description.startsWith("When ") })
        assert("@file:DependsOn" !in json.description && "@file:DependsOn" in json.document)
        // http also downloads XML, HTML or PDF, so it uses no json, a cognizer using both when it needs both
        assert(http.uses.isEmpty())
    }

    @Test
    fun `should refuse a skill without front matter`() {
        // when
        val failure = assertFailsWith<IllegalArgumentException> { skillOf("# The browser skill\n") }

        // then
        assert(failure.message!!.startsWith("No front matter heads the skill"))
    }

    @Test
    fun `should list the skills of these names by their descriptions or none`() {
        // given
        val skills = listOf(Skill("http", "Requests.", ""), Skill("python", "Python.", ""))

        // when
        val listed = skills.listed(listOf("python"))
        val none = skills.listed(emptyList())

        // then
        assert(listed == "- `python`: Python.")
        assert(none == "none")
    }

    @Test
    fun `should show the cogitation in the metacognition skill without the annotations of its serialization`() {
        // when
        val metacognition = skill("metacognition").document

        // then
        // the serialization is the protocol between the harness and the executor, not what a cognizer acts through
        assert("interface Metacognition {" in metacognition && "\ndata class Cogitation(" in metacognition && "\nsealed interface Phenomenon {" in metacognition)
        assert("@Serializable" !in metacognition && "{{metacognition}}" !in metacognition)
    }

    @Test
    fun `should show the source of the harness in the harness skill only`() {
        // when
        val harness = skill("harness").document
        val others = listOf("claude-opus-5-5", "claude-fable-5-2", "deepseek-v4_1-flash", "kimi-k3").map { constitution(model = it) } +
                annieSkills.filter { it.name != "harness" }.map { it.document }

        // then
        assert("internal suspend fun unfold(" in harness && "{{harness}}" !in harness)
        assert(others.none { "internal suspend fun unfold(" in it })
    }

    @Test
    fun `should show the functions navigating JSON in the json skill only`() {
        // when
        val json = skill("json").document
        val others = listOf("claude-opus-5-5", "claude-fable-5-2", "deepseek-v4_1-flash", "kimi-k3").map { constitution(model = it) } +
                annieSkills.filter { it.name != "json" }.map { it.document }

        // then
        assert("interface Node {" in json && "fun parseJson(text: String): Node" in json && "{{json}}" !in json)
        // every line of them costs the context of a cognizer which never uses the skill
        assert(others.none { "interface Node" in it })
    }

    @Test
    fun `should tell in the python skill that its Python cannot import the packages of the task`() {
        // when
        val python = skill("python").document

        // then
        // a model ran the tests of the task through it, failing on `No module named 'fastapi'`
        assert("interface Python {" in python && "cannot import the packages of the task" in python && "{{python}}" !in python)
    }

}
