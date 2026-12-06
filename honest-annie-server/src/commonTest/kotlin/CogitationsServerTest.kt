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

package com.xemantic.annie.server

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Constitution
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import com.xemantic.kotlin.test.assert
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.uuid.Uuid

class CogitationsServerTest {

    private val dir = Path(SystemTemporaryDirectory, "cogitations-${Uuid.random()}")

    private val cogitation = Cogitation(
        constitution = Constitution(id = "kept", text = "Think.", model = "test-model"),
        enunciations = listOf(
            Enunciation(
                actant = Actant(type = Actant.Type.HUMAN, name = "human"),
                phenomena = listOf(Phenomenon.Text(ref = "sha256:01", length = 6, lines = 1))
            ),
            Enunciation(actant = Actant.SELF, phenomena = listOf(Phenomenon.Intent(script = "1 + 1")))
        )
    )

    @AfterTest
    fun deleteRecordings() {
        fun delete(path: Path) {
            if (SystemFileSystem.metadataOrNull(path)?.isDirectory == true) SystemFileSystem.list(path).forEach(::delete)
            SystemFileSystem.delete(path, mustExist = false)
        }
        delete(dir)
    }

    @Test
    fun `should list the recorded cogitations from the newest one`() = serving {
        // given
        record("2026-12-04T00-04-17.458092Z")
        record("2026-12-05T00-24-34.614953Z")
        // the constitutions the host keeps next to the recordings, no cogitation
        SystemFileSystem.createDirectories(Path(dir, "constitutions"))

        // when
        val ids: List<String> = client().get("/api/cogitations").body()

        // then
        assert(ids == listOf("2026-12-05T00-24-34.614953Z", "2026-12-04T00-04-17.458092Z"))
    }

    @Test
    fun `should list no cogitation when none is recorded yet`() = serving {
        // when
        val ids: List<String> = client().get("/api/cogitations").body()

        // then
        assert(ids.isEmpty())
    }

    @Test
    fun `should serve a recorded cogitation`() = serving {
        // given
        record("2026-12-05T00-24-34.614953Z")

        // when
        val served: Cogitation = client().get("/api/cogitations/2026-12-05T00-24-34.614953Z").body()

        // then
        assert(served == cogitation)
    }

    @Test
    fun `should serve a cogitation recorded by a later version telling more`() = serving {
        // given
        val json = Json.encodeToString(cogitation).replaceFirst("{", """{"mood":"curious",""")
        record("2026-12-05T00-24-34.614953Z", json)

        // when
        val served: Cogitation = client().get("/api/cogitations/2026-12-05T00-24-34.614953Z").body()

        // then
        assert(served == cogitation)
    }

    @Test
    fun `should not find a cogitation which is not recorded`() = serving {
        // given
        record("2026-12-05T00-24-34.614953Z")

        // when
        val statuses = listOf("2026-01-01T00-00-00Z", "..", "constitutions").map { client().get("/api/cogitations/$it").status }

        // then
        assert(statuses.all { it == HttpStatusCode.NotFound })
    }

    @Test
    fun `should tell why a recording cannot be read`() = serving {
        // given
        record("2026-12-05T00-24-34.614953Z", """{"enunciations":[]}""")

        // when
        val response = client().get("/api/cogitations/2026-12-05T00-24-34.614953Z")

        // then
        assert(response.status == HttpStatusCode.UnprocessableEntity)
        assert("constitution" in response.body<String>())
    }

    private fun serving(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            cogitations(Recordings(dir))
        }
        test()
    }

    private fun ApplicationTestBuilder.client() = createClient {
        install(ContentNegotiation) {
            json()
        }
    }

    private fun record(id: String, json: String = Json.encodeToString(cogitation)) {
        val recording = Path(dir, id)
        SystemFileSystem.createDirectories(recording)
        SystemFileSystem.sink(Path(recording, COGITATION_FILE)).buffered().use { it.writeString(json) }
    }

}
