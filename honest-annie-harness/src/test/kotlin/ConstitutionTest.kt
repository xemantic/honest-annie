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

import com.xemantic.annie.Agency
import com.xemantic.kotlin.test.assert
import kotlin.io.path.createTempFile
import kotlin.io.path.writeText
import kotlin.test.Test

class ConstitutionTest {

    @Test
    fun `should load the constitution filled with the API sources`() {
        // when
        val loaded = defaultConstitution

        // then
        assert(loaded.startsWith("# The constitution of honest-annie\n\n## Your identity\n"))
        assert("interface Agency" in loaded)
        assert("{{api}}" !in loaded)
        // the skills are documented by their documents, listed by the host for each cogitation
        assert("{{skills}}" in loaded && "interface Metacognition" !in loaded && "interface Python" !in loaded && "\n## HTTP\n" !in loaded)
        // the building of texts is appended to the agency, without a package of its own
        assert("const val TQ" in loaded && "package com.xemantic.annie\n\n/**\n * Triple quotes" !in loaded)
        // the source of the harness, compiled into honest-annie, is the document of the harness skill, not part of the constitution
        assert("internal suspend fun unfold(" !in loaded && "{{harness}}" !in loaded && "\n## Harness\n" !in loaded)
    }

    @Test
    fun `should load the constitution of its own for a model having one`() {
        // when
        val loaded = constitution(model = "deepseek-v4_1-flash")

        // then
        assert(loaded != defaultConstitution)
        assert(loaded.startsWith("# The constitution of honest-annie\n\n## Your identity\n"))
        assert("\n## Enacting intents\n" in loaded && "\n## Recursive cognition\n" in loaded && "\n## Being a DeepSeek\n" in loaded)
        assert("interface Agency" in loaded)
        assert("{{api}}" !in loaded)
        // the skills are documented by their documents, listed by the host for each cogitation
        assert("{{skills}}" in loaded && "interface Metacognition" !in loaded && "interface Python" !in loaded && "\n## HTTP\n" !in loaded)
        // the building of texts is appended to the agency, without a package of its own
        assert("const val TQ" in loaded && "package com.xemantic.annie\n\n/**\n * Triple quotes" !in loaded)
        // the source of the harness, compiled into honest-annie, is the document of the harness skill, not part of the constitution
        assert("internal suspend fun unfold(" !in loaded && "{{harness}}" !in loaded && "\n## Harness\n" !in loaded)
    }

    @Test
    fun `should load the constitution of the closest family of a model`() {
        // when
        val loaded = constitution(model = "accounts/provider/models/deepseek-v9")

        // then
        assert(loaded == constitution(model = "deepseek-v4_1-flash"))
    }

    @Test
    fun `should load the default constitution for a model of no family having its own, e g Claude Fable`() {
        // when
        val loaded = constitution(model = "claude-fable-5-2")

        // then
        assert(loaded == defaultConstitution)
        assert(loaded != constitution(model = "deepseek-v4_1-flash"))
        assert(loaded.startsWith("# The constitution of honest-annie\n\n## Your identity\n"))
        assert("\n## Judgment and computation\n" in loaded && "\n## Being a " !in loaded)
        assert("interface Agency" in loaded)
        assert("{{api}}" !in loaded)
        // the skills are documented by their documents, listed by the host for each cogitation
        assert("{{skills}}" in loaded && "interface Metacognition" !in loaded && "interface Python" !in loaded && "\n## HTTP\n" !in loaded)
        // the building of texts is appended to the agency, without a package of its own
        assert("const val TQ" in loaded && "package com.xemantic.annie\n\n/**\n * Triple quotes" !in loaded)
        // the source of the harness, compiled into honest-annie, is the document of the harness skill, not part of the constitution
        assert("internal suspend fun unfold(" !in loaded && "{{harness}}" !in loaded && "\n## Harness\n" !in loaded)
    }

    @Test
    fun `should load the constitution of Kimi for its model ids of every provider`() {
        // given
        val kimi = Agency::class.java.getResource("/constitutions/kimi.md")!!.readText().trim()

        // when
        val constitutions = listOf(
            "kimi-k3",
            "kimi-k3-2026-08-20",
            "moonshotai/kimi-k3",
            "accounts/fireworks/models/kimi-k3",
            "moonshotai/Kimi-K3"
        ).associateWith { constitution(model = it) }

        // then
        assert(constitutions.values.all { it == kimi })
        assert(kimi != defaultConstitution)
        assert(kimi.startsWith("# The constitution of honest-annie\n\n## Your identity\n"))
        assert("{{api}}" !in kimi)
        // the source of the harness, compiled into honest-annie, is the document of the harness skill, not part of the constitution
        assert("internal suspend fun unfold(" !in kimi && "{{harness}}" !in kimi && "\n## Harness\n" !in kimi && "\n## Being a Kimi\n\n" in kimi)
    }

    @Test
    fun `should show edits only as the record of intents, not as a function of scripts, which change files by the edits of the call`() {
        // when
        val constitutions = listOf("claude-opus-5-5", "claude-fable-5-2", "deepseek-v4_1-flash", "kimi-k3")
            .map { constitution(model = it) }

        // then
        // models seeing a function changing files called it from scripts, escaping the code they changed for Kotlin
        assert(constitutions.none { "fun edit(" in it || "fun applyEdits(" in it })
        // the edits of the intents of a cogitation are read when researching it, e.g. the one of the parent
        val metacognition = annieSkills.single { it.name == "metacognition" }.document
        assert("data class Edit(" in metacognition && "changes no file" in metacognition)
    }

    @Test
    fun `should show the declarations of the API, not their implementation`() {
        // when
        val constitutions = listOf("claude-opus-5-5", "claude-fable-5-2", "deepseek-v4_1-flash", "kimi-k3")
            .map { constitution(model = it) }

        // then
        // the implementation would only fill the context of a cognizer, which needs to know how to call the API
        val documents = annieSkills.map { it.document }
        // a delegation in a single line is shown as it is, telling what it does
        assert(constitutions.all { "operator fun CharSequence?.unaryPlus(): Appendable = appendable.append(this ?: \"null\")\n" in it })
        assert("fun parseJson(text: String): Node\n" in annieSkills.single { it.name == "json" }.document)
        assert((constitutions + documents).none {
            "class JsonNode" in it || Regex("^expect ", RegexOption.MULTILINE) in it
        })
    }


    @Test
    fun `should tell every model to name the file of every edit`() {
        // when
        val constitutions = listOf("claude-opus-5-5", "claude-fable-5-2", "deepseek-v4_1-flash", "kimi-k3")
            .map { constitution(model = it) }

        // then
        // DeepSeek left out the `path` of every edit of a call, meaning the file of an earlier call
        assert(constitutions.all { "Every edit names its `path`, even when it is the file of your previous call." in it })
    }

    @Test
    fun `should tell Kimi to write every file by an edit, a scratch file too, run in the same call`() {
        // when
        val kimi = constitution(model = "kimi-k3")

        // then
        // DeepSeek wrote probe tests by JSON-escaping them in the script, writing the JSON by `cat >`, and Python writing the file from it
        assert("Write every file you need by an edit, a scratch file too, e.g. a probe test" in kimi)
    }

    @Test
    fun `should load the default constitution for a model without one of its own`() {
        // when
        val loaded = constitution(model = "claude-opus-5-5")

        // then
        assert(loaded == defaultConstitution)
    }

    @Test
    fun `should load the constitution of a file in place of the one of the model`() {
        // given
        val file = createTempFile(suffix = ".md").apply { writeText("## Variant\n\nOf a generated constitution.\n") }

        // when
        val loaded = constitution(model = "deepseek-v4_1-flash", file = file)

        // then
        assert(loaded == "## Variant\n\nOf a generated constitution.")
    }

    @Test
    fun `should load the constitution of the model without a file`() {
        // when
        val loaded = constitution(model = "deepseek-v4_1-flash", file = null)

        // then
        assert(loaded == constitution(model = "deepseek-v4_1-flash"))
    }

}
