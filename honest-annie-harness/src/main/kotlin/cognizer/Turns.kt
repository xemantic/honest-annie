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

import com.xemantic.annie.Actant
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Contents
import com.xemantic.annie.Enunciation
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.Phenomenon.Monologue
import com.xemantic.annie.readBytes
import com.xemantic.annie.readText
import com.xemantic.ai.file.magic.MediaType
import com.xemantic.ai.file.magic.detectMediaType
import com.xemantic.annie.plus
import com.xemantic.annie.unaryPlus
import kotlin.io.encoding.Base64
import kotlin.time.Instant

/** The constitution told as the system prompt, `null` when it is blank, since some APIs reject an empty one. */
val Cogitation.systemPrompt: String? get() = constitution.text.ifBlank { null }

/** A turn of the conversation with a model, the assistant [P]arts being specific to the API. */
sealed interface Turn<out P> {
    /** Text perceived by the model, consecutive text merged into a single part, and the attachments in between. */
    class User(val parts: List<Perceived>) : Turn<Nothing>
    class Assistant<P>(val parts: List<P>) : Turn<P>
}

/** What the model perceives in a [Turn.User]. */
sealed interface Perceived {
    /**
     * @property shared whether the text ends a prefix shared by other cogitations, never merged with the text following it,
     * e.g. the document of a skill leading the task of a cogitation invoked using it, cached up to the last one by a cognizer caching explicitly.
     */
    data class Text(val text: String, val shared: Boolean = false) : Perceived
    /**
     * The [bytes] of a [Phenomenon.Data] passed to the model as is, of the [mediaType] detected from them, not the declared one:
     * the cogitation is replayed at every inference, so data which an API rejects would impede all of them.
     */
    sealed interface Attachment : Perceived {
        val bytes: ByteArray
        val mediaType: String
        val base64: String get() = Base64.encode(bytes)
        val dataUrl: String get() = "data:$mediaType;base64,$base64"
    }
    class Image(override val bytes: ByteArray, override val mediaType: String) : Attachment {
        override fun equals(other: Any?): Boolean = other is Image && mediaType == other.mediaType && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = 31 * bytes.contentHashCode() + mediaType.hashCode()
        override fun toString(): String = "Image(mediaType=$mediaType, size=${bytes.size})"
    }
    /** A PDF document, which a model not accepting one, e.g. served by vLLM, rejects. */
    class Document(override val bytes: ByteArray) : Attachment {
        override val mediaType: String get() = MediaType.PDF.mime
        override fun equals(other: Any?): Boolean = other is Document && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
        override fun toString(): String = "Document(size=${bytes.size})"
    }
    /**
     * The result of the tool call expressing the [intent], see [EnactTool]: what its execution enunciated,
     * always starting the user turn which follows it.
     */
    data class Result(val intent: String, val parts: List<Perceived>) : Perceived
}

/** The result of the tool call of an intent never executed, e.g. interrupted, as an API rejects a tool call without one. */
const val NOT_EXECUTED: String = "<annie:impediment>\nThe intent was not executed.\n</annie:impediment>"

/**
 * How many characters of each text of the result of an intent the model perceives, see [Perceived.Result]:
 * the cogitation keeps the whole text, perceived again at every later step, so that a single result would flood the context,
 * while a script can still read the rest of it by `metacognition.readText`, of the `metacognition` skill, as the cut tells.
 *
 * The limit is the one of Claude Code for the output of a command, which its models are used to:
 * cut at 10,000 characters, a model reading source files in ranges spent a step on every cut file.
 */
const val MAX_RESULT_TEXT_LENGTH: Int = 30_000

/** The maximal size of an image accepted by every API, the one of Claude, a larger one is perceived only as markup. */
const val MAX_IMAGE_SIZE: Int = 5 * 1024 * 1024

/** The maximal size of a PDF document fitting Claude's 32 MB request once encoded in Base64, a larger one is perceived only as markup. */
const val MAX_DOCUMENT_SIZE: Int = 24 * 1024 * 1024

/** The media types of images accepted by every API. */
private val imageMediaTypes = setOf(MediaType.JPEG, MediaType.PNG, MediaType.GIF, MediaType.WEBP)

/**
 * What the cognizer expressed in an inference, see [isExpressed], becomes assistant turns: its intents, monologues and texts.
 * Everything else is perceived in user turns, each enunciation wrapped in an `annie:enunciation` element telling its actant,
 * and the name of its invocation, when it is an outcome, see [Enunciation.isOutcome], the first one headed by the depth of the cogitation too,
 * the documents of the skills leading the task each perceived apart before it, see [Perceived.Text.shared].
 * Each text, impediment and document of a skill is wrapped in an element of its own, so that the model tells where it ends,
 * while data is only marked, an image or a PDF document following its markup as an attachment, in the order of the phenomena:
 * the element of the enunciation is closed by the text following the attachment.
 * The role follows the expression, not the actant:
 * what an intent perceives and retains, and the output of an invoked cogitation, are enunciated by [Actant.Type.SELF], yet perceived.
 * The execution of an intent, expressed as a tool call, is perceived as its [Perceived.Result]:
 * what the intent perceived and retained, and the response of the computer to it, see [isExecutionOf],
 * followed by the outcomes of the cogitations it invoked, which the cogitation awaits before its next inference,
 * each text of them cut beyond [MAX_RESULT_TEXT_LENGTH] characters, telling how a script reads the rest of it:
 * an outcome perceived after the result, as a text of the user turn, is taken by the model for the words of the user.
 * A text or data retained, see [Phenomenon.Text.perceived], is perceived only by its markup, as it is stored, its name included,
 * so that the rendering stays the same, cached, once a later intent reads its content.
 *
 * @param contents keeping the content of the texts and data of the cogitation.
 * @param intent the assistant part of the intent.
 * @param monologue the assistant part of the monologue, `null` when it cannot be replayed to the model.
 * @param text the assistant part of the text the cognizer expressed, `null` when there is nothing to replay, e.g. a blank one.
 */
fun <P> Cogitation.toTurns(
    contents: Contents,
    intent: (Phenomenon.Intent) -> P,
    monologue: (Monologue) -> P?,
    text: (String) -> P?
): List<Turn<P>> {
    val turns = mutableListOf<Turn<P>>()
    // the intent whose tool call awaits its result, and the result perceived so far
    var called: Phenomenon.Intent? = null
    var result: MutableList<Perceived>? = null
    fun conclude() {
        val intent = called ?: return
        turns += Turn.User(listOf(Perceived.Result(intent.id, result ?: listOf(Perceived.Text(NOT_EXECUTED)))))
        called = null
        result = null
    }
    enunciations.forEachIndexed { enunciationIndex, enunciation ->
        val calling = called
        val expressed = enunciation.isExpressed
        if (calling != null && !expressed) {
            if (enunciation.isExecutionOf(calling) || enunciation.isOutcome) {
                if (result == null) result = mutableListOf()
            } else {
                conclude()
            }
        } else {
            conclude()
        }
        var headed = false
        // the documents of the skills leading the task, a prefix shared by the cogitations invoked using the same skills
        var leading = enunciationIndex == 0
        enunciation.phenomena.forEachIndexed { phenomenonIndex, phenomenon ->
            leading = leading && phenomenon is Skill
            when (phenomenon) {
                is Skill if leading -> turns.replaceUserParts(
                    turns.userParts() + Perceived.Text(phenomenon.toText(contents, cut = false, enunciationIndex, phenomenonIndex), shared = true)
                )
                is Intent -> {
                    turns.appendAssistant(intent(phenomenon))
                    called = phenomenon
                }
                is Monologue -> monologue(phenomenon)?.let { turns.appendAssistant(it) }
                is Text if expressed -> text(contents.readText(phenomenon))?.let { turns.appendAssistant(it) }
                // a tool call which could not be executed, perceived in the response of the computer to it
                is Impediment if expressed -> {}
                else -> {
                    val text = phenomenon.toText(contents, cut = result != null, enunciationIndex, phenomenonIndex, enunciation.retainedPath(phenomenon))
                    val perceived = result ?: turns.userParts()
                    perceived.appendText(if (headed) text else "${enunciation.openingTag()}\n$text")
                    headed = true
                    if (phenomenon is Data && phenomenon.perceived) contents.readBytes(phenomenon).toAttachment()?.let { perceived += it }
                    if (result == null) turns.replaceUserParts(perceived)
                }
            }
        }
        if (headed) {
            val perceived = result ?: turns.userParts()
            perceived.appendText("</annie:enunciation>")
            if (result == null) turns.replaceUserParts(perceived)
        }
    }
    // an intent awaiting its execution is the last enunciation, followed by nothing to perceive yet
    if (result != null) conclude()
    val first = turns.indexOfFirst { it is Turn.User }
    if (first >= 0) {
        // the first user turn always starts with the depth of the cogitation, followed by the documents of the skills leading its task,
        // or the text heading the enunciation of the task
        val parts = (turns[first] as Turn.User).parts
        val heading = parts.first()
        if (heading is Perceived.Text) {
            turns[first] = Turn.User(listOf(heading.copy(text = "<annie:cogitation depth=\"$depth\"/>\n${heading.text}")) + parts.drop(1))
        }
    }
    return turns
}

/**
 * Whether the cognizer expressed this enunciation in an inference, rather than a script enunciating it as output:
 * it carries its inference, or an intent or a monologue, which only an inference expresses.
 */
private val Enunciation.isExpressed: Boolean get() = actant == Actant.SELF && respondsTo == null
        && (inference != null || phenomena.any { it is Intent || it is Monologue })

/**
 * Whether this enunciation is part of executing the [intent]: the response of the computer to it,
 * or the output it enunciated, by self, responding to nothing, and not inferred.
 */
private fun Enunciation.isExecutionOf(intent: Phenomenon.Intent): Boolean =
    respondsTo == intent.id || (actant == Actant.SELF && respondsTo == null && inference == null)

private fun ByteArray.toAttachment(): Perceived.Attachment? {
    val mediaType = detectMediaType() ?: return null
    return when (mediaType) {
        in imageMediaTypes if size <= MAX_IMAGE_SIZE -> Perceived.Image(this, mediaType.mime)
        MediaType.PDF if size <= MAX_DOCUMENT_SIZE -> Perceived.Document(this)
        else -> null
    }
}

/** The parts of the last user turn, to perceive more, empty when the last turn is not a user one. */
private fun <P> List<Turn<P>>.userParts(): MutableList<Perceived> =
    (lastOrNull() as? Turn.User)?.parts?.toMutableList() ?: mutableListOf()

/** The [parts] as the last user turn, replacing it, or following the last assistant turn. */
private fun <P> MutableList<Turn<P>>.replaceUserParts(parts: List<Perceived>) {
    if (lastOrNull() is Turn.User) this[lastIndex] = Turn.User(parts) else this += Turn.User(parts)
}

/** Consecutive text is merged into a single part, never into a shared one, see [Perceived.Text.shared], an attachment always following its markup. */
private fun MutableList<Perceived>.appendText(text: String) {
    val lastPart = lastOrNull()
    if (lastPart is Perceived.Text && !lastPart.shared) this[lastIndex] = Perceived.Text("${lastPart.text}\n$text") else this += Perceived.Text(text)
}

private fun <P> MutableList<Turn<P>>.appendAssistant(part: P) {
    val last = lastOrNull()
    if (last is Turn.Assistant) {
        this[lastIndex] = Turn.Assistant(last.parts + part)
    } else {
        this += Turn.Assistant(listOf(part))
    }
}

/**
 * Opens the element of this enunciation, its metadata rendered as in-band markup, the only channel every provider shows to the model:
 * its actant, the name of the actant, unless it is self, and the name of its invocation, when it is an outcome, see `Agency.readText`.
 * Only stored values are used, so the rendering of past turns never changes and stays cached.
 * What an enunciation responds to is never rendered: an id the model never saw, as the ids of intents and of invoked cogitations
 * are never perceived, the result of an intent following its tool call, and the outcomes of invoked cogitations the response to it,
 * in the order of their invocations.
 */
private fun Enunciation.openingTag(): String = buildString {
    +"<annie:enunciation"
    +" actant=\"" + actant.type.name.lowercase() + '"'
    if (actant != Actant.SELF) appendName(actant.name)
    invocation?.let { +" invocation=\"" + it.xmlEscaped() + '"' }
    appendTimes(this@openingTag)
    +">"
}

/** The [name] of a text, data, or invocation, which a script reads it by, see `Agency.readText`, if it has one. */
private fun StringBuilder.appendName(name: String?) {
    if (name != null) +" name=\"" + name.xmlEscaped() + '"'
}

private fun StringBuilder.appendTimes(enunciation: Enunciation) {
    +" initiated=\"" + enunciation.initiated.toMillisecondsString() + '"'
    if (enunciation.finalized != enunciation.initiated) {
        +" finalized=\"" + enunciation.finalized.toMillisecondsString() + '"'
    }
}

/** Sub-millisecond precision only costs tokens. */
private fun Instant.toMillisecondsString(): String =
    Instant.fromEpochMilliseconds(toEpochMilliseconds()).toString()

private fun String.xmlEscaped(): String = this
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

/**
 * The [text] of this phenomenon of the result of an intent, the one of the [phenomenonIndex] in the enunciation of the [enunciationIndex],
 * cut beyond [MAX_RESULT_TEXT_LENGTH] characters, telling how many more are omitted, and how a Kotlin script reads the rest,
 * by lines, as a cut line is read whole, the ids of intents never being rendered to the model:
 * by the [retainedPath], when the same text is also retained, see [retainedPath], which needs no skill.
 */
private fun Phenomenon.Text.cut(text: String, enunciationIndex: Int, phenomenonIndex: Int, retainedPath: String?): String {
    if (text.length <= MAX_RESULT_TEXT_LENGTH) return text
    // never between the two code units of a character, e.g. of an emoji: half of it is refused by the model APIs as invalid JSON
    val kept = text.take(if (text[MAX_RESULT_TEXT_LENGTH - 1].isHighSurrogate()) MAX_RESULT_TEXT_LENGTH - 1 else MAX_RESULT_TEXT_LENGTH)
    val line = kept.count { it == '\n' } + 1
    return kept + "\n… ${text.length - kept.length} more characters omitted, of $lines lines, " + if (retainedPath != null) {
        "read by `agency.readText(\"$retainedPath\", $line..$lines)` in a Kotlin script"
    } else {
        "read by `metacognition.readText(metacognition.cogitation().enunciations[$enunciationIndex].phenomena[$phenomenonIndex], $line..$lines)` in a Kotlin script, " +
                "once you use the `metacognition` skill"
    }
}

/**
 * The path by which `Agency.readText` reads the content of the [phenomenon] of this enunciation, a text perceived whole,
 * when a text of the same content is retained in it too, e.g. by a cogitation enunciating what it retained: its name,
 * after the name of the invocation this enunciation is the outcome of, `null` when there is none.
 */
private fun Enunciation.retainedPath(phenomenon: Phenomenon): String? {
    if (phenomenon !is Text || !phenomenon.perceived) return null
    val retained = phenomena.filterIsInstance<Phenomenon.Text>().firstOrNull { !it.perceived && it.name != null && it.ref == phenomenon.ref } ?: return null
    return listOfNotNull(invocation, retained.name).joinToString("/")
}

/** The text of this phenomenon, of a [Text] of the result of an intent [cut], see [Phenomenon.Text.cut]. */
private fun Phenomenon.toText(contents: Contents, cut: Boolean, enunciationIndex: Int, phenomenonIndex: Int, retainedPath: String? = null): String = when (this) {
    is Intent -> script
    // only its markup, its content read by a script, see Phenomenon.Text.perceived
    is Text if !perceived -> buildString {
        +"<annie:text"
        appendName(name)
        +" content-type=\"" + contentType.xmlEscaped() + '"'
        +" length=\"" + this@toText.length + '"'
        +" lines=\"" + this@toText.lines + '"'
        +" perceived=\"false\"/>"
    }
    is Text -> contents.readText(this).let { if (cut) cut(it, enunciationIndex, phenomenonIndex, retainedPath) else it }.let { text ->
        buildString {
            +"<annie:text"
            appendName(name)
            if (contentType != "text/markdown") +" content-type=\"" + contentType.xmlEscaped() + '"'
            +">\n" + text + "\n</annie:text>"
        }
    }
    // an image or a PDF document is perceived after this markup, see `toAttachment`
    is Data -> buildString {
        +"<annie:data"
        appendName(name)
        +" content-type=\"" + contentType.xmlEscaped() + '"'
        +" size=\"" + size + '"'
        +(if (perceived) "/>" else " perceived=\"false\"/>")
    }
    is Impediment -> "<annie:impediment>\n$reason\n</annie:impediment>"
    is Monologue -> contents.readText(this)
    is Skill -> "<annie:skill name=\"${name.xmlEscaped()}\">\n${contents.readText(this)}\n</annie:skill>"
}
