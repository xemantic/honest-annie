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

import com.xemantic.kotlin.js.dom.html.div
import com.xemantic.kotlin.js.dom.nodes
import com.xemantic.kotlin.test.assert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class MarkdownTest {

    @Test
    fun `should render Markdown as HTML`() = runTest {
        // when
        val html = rendered("text/markdown", "# Hello\n\nA *fine* [link](https://example.com/a?b=c:d).")

        // then
        assert(html == """<div class="markdown"><h1>Hello</h1><p>A <em>fine</em> <a href="https://example.com/a?b=c:d">link</a>.</p></div>""")
    }

    @Test
    fun `should render a text of another content type as it is written`() = runTest {
        // when
        val html = rendered("text/plain", "# Hello <b>")

        // then
        assert(html == "<pre># Hello &lt;b&gt;</pre>")
    }

    @Test
    fun `should not render an element embedding a document`() = runTest {
        // when
        val html = rendered("text/markdown", "before\n\n<iframe src=\"https://example.com\"><p>inside</p></iframe>\n\nafter")

        // then
        assert(html == """<div class="markdown"><p>before</p><p>after</p></div>""")
    }

    @Test
    fun `should not render an attribute handling an event`() = runTest {
        // when
        val html = rendered("text/markdown", "<img src=\"https://example.com/x.png\" onerror=\"alert(1)\">")

        // then
        assert("<img " in html)
        assert("onerror" !in html)
        assert("alert" !in html)
    }

    @Test
    fun `should not render a link running a script`() = runTest {
        // when
        val html = rendered("text/markdown", "[click](javascript:alert(1)) <a href=\" Java\tScript:alert(2)\">me</a>")

        // then
        assert("click" in html)
        assert("href" !in html)
        assert("alert" !in html)
    }

    private fun TestScope.rendered(contentType: String, text: String): String {
        val container = nodes.div {
            content(text, contentType, CoroutineScope(eagerDispatcher))
        }
        testScheduler.advanceUntilIdle()
        return container.innerHTML
    }

}
