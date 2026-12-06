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

package com.xemantic.annie.harness.cognizer.claude

import com.anthropic.client.AnthropicClient
import com.anthropic.core.JsonValue
import com.anthropic.core.jsonMapper
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.Base64PdfSource
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.DocumentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.RedactedThinkingBlockParam
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.ThinkingBlockParam
import com.anthropic.models.messages.ThinkingConfigAdaptive
import com.anthropic.models.messages.Tool
import com.anthropic.models.messages.ToolChoiceAuto
import com.anthropic.models.messages.ToolResultBlockParam
import com.anthropic.models.messages.ToolUseBlockParam
import com.xemantic.annie.Cogitation
import com.xemantic.annie.Contents
import com.xemantic.annie.monologue
import com.xemantic.annie.text
import com.xemantic.annie.Inference
import com.xemantic.annie.Phenomenon
import com.xemantic.annie.Phenomenon.Monologue
import com.xemantic.annie.harness.cognizer.Cognized
import com.xemantic.annie.harness.cognizer.Cognizer
import com.xemantic.annie.harness.cognizer.Effort
import com.xemantic.annie.harness.cognizer.Exchanges
import com.xemantic.annie.harness.cognizer.InMemoryMonologueStore
import com.xemantic.annie.harness.cognizer.EnactTool
import com.xemantic.annie.harness.cognizer.MonologueStore
import com.xemantic.annie.harness.cognizer.MonologueTrace
import com.xemantic.annie.harness.cognizer.MonologueVisibility
import com.xemantic.annie.harness.cognizer.Perceived
import com.xemantic.annie.harness.cognizer.Turn
import com.xemantic.annie.harness.cognizer.systemPrompt
import com.xemantic.annie.harness.cognizer.toTurns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.future.await
import kotlinx.coroutines.runInterruptible

/**
 * A [Cognizer] speaking to Claude through the Messages API of the official Anthropic SDK,
 * the [client] deciding where the model is served, e.g. by a Bedrock backend.
 *
 * Claude always thinks adaptively, and its monologue (thinking blocks, redacted ones included)
 * is returned as [Monologue] phenomena, their exact form kept in the [monologues],
 * to be replayed on subsequent inferences only when it was produced
 * by the very same [modelId], whatever endpoint served it, as other models cannot verify it.
 * It expresses its intent by calling the only tool offered, see [EnactTool], one call at a time,
 * the text it writes being a [Phenomenon.Text], replayed to any model: its answer when it calls no tool.
 *
 * The constitution is cached by a breakpoint of its own, shared by every cogitation of the tree,
 * while the growing cogitation is cached by the automatic (top-level) breakpoint, both for the [cache] lifetime.
 *
 * The body of each request, and the one of its response, exactly as received, are told to the [Exchanges] of the coroutine cognizing, if any.
 *
 * @param model the model id as known to the endpoint, e.g. a Bedrock one.
 * @param contents keeping the content of the texts and data of the cogitations, the ones it infers too, see [Contents].
 * @param modelId the canonical id of the [model], the same at every endpoint serving it.
 * @param provider who serves the [model] through the [client], reported in the [Inference].
 * @param maxTokens the maximal number of tokens of a single inference, the monologue included,
 * the maximum of Claude Opus 5.5 by default.
 * @param effort how much effort is put into the monologue and the response, the default of the model when `null`.
 * @param visibility how much of the monologue is returned.
 * @param cache how long the cache lives, 5 minutes by default, each read renewing it:
 * as long as the inferences of a tree start less than 5 minutes apart, which they did in every recorded eval run,
 * a 1-hour cache only doubles the price of writing it, instead of 1.25 times the input,
 * paying off when the same constitution is inferred again 5 to 60 minutes later, e.g. by the next task of a batch.
 * @param fallback the canonical id of the model inferring after a refused inference, e.g. one of a safety classifier,
 * which might be a false positive, see [com.xemantic.annie.Inference.Stop.Kind.REFUSED],
 * the same id at the endpoint, the [model] inferring again when `null`;
 * only the inference right after the refused one is made by it, its monologue replayed only to it.
 * @param monologues keeping the exact form of the monologues, see [MonologueStore].
 */
class ClaudeInference(
    private val client: AnthropicClient,
    private val model: String,
    private val contents: Contents,
    private val modelId: String = model,
    private val provider: String = "anthropic",
    private val maxTokens: Long = 128_000,
    private val effort: Effort? = null,
    private val visibility: MonologueVisibility = MonologueVisibility.HIDDEN,
    private val cache: CacheControlEphemeral.Ttl = CacheControlEphemeral.Ttl.TTL_5M,
    private val fallback: String? = null,
    private val monologues: MonologueStore = InMemoryMonologueStore()
) : Cognizer {

    override suspend fun cognize(cogitation: Cogitation): Cognized {
        val request = request(cogitation)
        val exchanges = currentCoroutineContext()[Exchanges]
        // the body as the SDK serializes it, before a backend of the client, e.g. the one of Bedrock, adapts it to its endpoint
        val respond = exchanges?.request(jsonMapper().writeValueAsString(request._body()))
        val json = try {
            client.async().messages().withRawResponse().create(request).await().use { response ->
                runInterruptible(Dispatchers.IO) { response.body().readBytes().decodeToString() }
            }
        } catch (e: AnthropicServiceException) {
            // the response of an error is parsed by the SDK, so it is told as serialized again
            respond?.invoke(jsonMapper().writeValueAsString(e.body()))
            throw e
        }
        respond?.invoke(json)
        val message = jsonMapper().readValue(json, Message::class.java)
        return Cognized(phenomena(message, cogitation), inference(message, cogitation))
    }

    /** The model id at the endpoint, and its canonical id, inferring from the [cogitation], see [fallback]. */
    private fun inferring(cogitation: Cogitation?): Pair<String, String> =
        if (fallback != null && cogitation?.enunciations?.lastOrNull()?.inference?.stop?.kind == Inference.Stop.Kind.REFUSED) {
            fallback to fallback
        } else model to modelId

    internal fun request(cogitation: Cogitation): MessageCreateParams = MessageCreateParams.builder()
        .model(inferring(cogitation).first)
        .maxTokens(maxTokens)
        .apply {
            cogitation.systemPrompt?.let {
                systemOfTextBlockParams(listOf(
                    TextBlockParam.builder()
                        .text(it)
                        .cacheControl(CacheControlEphemeral.builder().ttl(cache).build())
                        .build()
                ))
            }
        }
        .cacheControl(CacheControlEphemeral.builder().ttl(cache).build())
        .thinking(ThinkingConfigAdaptive.builder().display(visibility.claudeDisplay).build())
        .addTool(Tool.builder()
            .name(EnactTool.NAME)
            .description(EnactTool.DESCRIPTION)
            .inputSchema(Tool.InputSchema.builder()
                .properties(Tool.InputSchema.Properties.builder()
                    .putAllAdditionalProperties(EnactTool.properties.mapValues { JsonValue.from(it.value) })
                    .build())
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                .build())
            // the arguments of a call always fit the schema
            .strict(true)
            .build())
        // a single intent per inference, never forced: a response calling no tool answers with its text
        .toolChoice(ToolChoiceAuto.builder().disableParallelToolUse(true).build())
        .apply {
            effort?.let { outputConfig(OutputConfig.builder().effort(it.claudeEffort).build()) }
            if (visibility == MonologueVisibility.UPDATES) {
                putAdditionalHeader("anthropic-beta", "thinking-display-updates-2026-08-18")
            }
        }
        .messages(messages(cogitation))
        .build()

    /**
     * The turns of the [cogitation] as messages, cached up to the last shared text, see [Perceived.Text.shared],
     * besides the constitution and the whole cogitation, three of the four breakpoints a request may have.
     */
    private fun messages(cogitation: Cogitation): List<MessageParam> {
        val turns = cogitation.toTurns(
            contents = contents,
            intent = { intent ->
                ContentBlockParam.ofToolUse(ToolUseBlockParam.builder()
                    .id(intent.id)
                    .name(EnactTool.NAME)
                    .input(ToolUseBlockParam.Input.builder()
                        .putAllAdditionalProperties(EnactTool.input(intent).mapValues { JsonValue.from(it.value) })
                        .build())
                    .build())
            },
            monologue = { it.toBlock(inferring(cogitation).second) },
            text = { text ->
                text.takeIf { it.isNotBlank() }?.let {
                    ContentBlockParam.ofText(TextBlockParam.builder().text(it).build())
                }
            }
        )
        val shared = turns.flatMap { (it as? Turn.User)?.parts.orEmpty() }.lastOrNull { it is Perceived.Text && it.shared }
        return turns.map { turn ->
            when (turn) {
                // text only as a string, as before images were perceived, so that the cached prefix stays the same
                is Turn.User -> turn.parts.singleOrNull().let { part ->
                    if (part is Perceived.Text && !part.shared) MessageParam.ofUser(part.text)
                    else MessageParam.ofUserOfContentBlockParams(turn.parts.map { part ->
                        part.toBlock(cache = if (part === shared) CacheControlEphemeral.builder().ttl(cache).build() else null)
                    })
                }
                is Turn.Assistant -> MessageParam.ofAssistantOfContentBlockParams(turn.parts)
            }
        }
    }

    /** The monologue is replayed only to the model which produced it, others cannot verify it, in the exact form it had. */
    private fun Monologue.toBlock(modelId: String): ContentBlockParam? = when (val trace = monologues[id]) {
        is MonologueTrace.ClaudeThinking -> if (trace.producedBy == modelId) {
            ContentBlockParam.ofThinking(ThinkingBlockParam.builder()
                .thinking(trace.thinking)
                .signature(trace.signature)
                .build())
        } else null
        is MonologueTrace.ClaudeRedacted -> if (trace.producedBy == modelId) {
            ContentBlockParam.ofRedactedThinking(RedactedThinkingBlockParam.builder()
                .data(trace.data)
                .build())
        } else null
        is MonologueTrace.OpenAIReasoning, null -> null
    }

    /** The input tokens of Claude exclude the cached ones, while its output tokens include the thinking ones. */
    internal fun inference(message: Message, cogitation: Cogitation? = null): Inference {
        val modelId = inferring(cogitation).second
        val usage = message.usage()
        val cacheCreation = usage.cacheCreation().orElse(null)
        val thinking = usage.outputTokensDetails().map { it.thinkingTokens() }.orElse(0L)
        return Inference(
            model = modelId,
            provider = provider,
            tokens = buildMap {
                put("input", usage.inputTokens())
                put("cacheRead", usage.cacheReadInputTokens().orElse(0L))
                if (cacheCreation != null) {
                    put("cacheWrite5m", cacheCreation.ephemeral5mInputTokens())
                    put("cacheWrite1h", cacheCreation.ephemeral1hInputTokens())
                } else {
                    put("cacheWrite", usage.cacheCreationInputTokens().orElse(0L))
                }
                put("reasoning", thinking)
                put("output", usage.outputTokens() - thinking)
            }.filter { [category, count] -> count > 0 || category == "input" || category == "output" },
            stop = message.stopReason().map { it.asString() }.orElse(null)?.let { reason ->
                Inference.Stop(
                    kind = when (reason) {
                        // no stop sequences are requested, but they would complete the response as intended
                        "end_turn", "stop_sequence", "tool_use" -> Inference.Stop.Kind.COMPLETED
                        "max_tokens", "model_context_window_exceeded" -> Inference.Stop.Kind.TRUNCATED
                        "refusal" -> Inference.Stop.Kind.REFUSED
                        else -> Inference.Stop.Kind.OTHER
                    },
                    reason = reason,
                    category = message.stopDetails().flatMap { it.category() }.map { it.asString() }.orElse(null)
                )
            }
        )
    }

    /**
     * Thinking blocks become monologues, text blocks texts, and the call of the tool the intent.
     * Whatever follows the tool call is not perceived:
     * the model continues as if it perceived the result of the intent, which is not executed yet.
     */
    internal fun phenomena(message: Message, cogitation: Cogitation? = null): List<Phenomenon> {
        val modelId = inferring(cogitation).second
        val phenomena = mutableListOf<Phenomenon>()
        for (block in message.content()) {
            when {
                block.isThinking() -> block.asThinking().let {
                    val monologue = contents.monologue(it.thinking())
                    monologues[monologue.id] = MonologueTrace.ClaudeThinking(
                        producedBy = modelId, thinking = it.thinking(), signature = it.signature()
                    )
                    phenomena += monologue
                }
                block.isRedactedThinking() -> {
                    val monologue = contents.monologue("")
                    monologues[monologue.id] = MonologueTrace.ClaudeRedacted(
                        producedBy = modelId, data = block.asRedactedThinking().data()
                    )
                    phenomena += monologue
                }
                block.isText() -> block.asText().text().takeIf { it.isNotBlank() }?.let {
                    phenomena += contents.text(it)
                }
                block.isToolUse() -> {
                    val use = block.asToolUse()
                    phenomena += EnactTool.intent(use.name(), jsonMapper().writeValueAsString(use._input()))
                    break
                }
                else -> {}
            }
        }
        return phenomena
    }

}

private fun Perceived.toBlock(cache: CacheControlEphemeral? = null): ContentBlockParam = when (this) {
    is Perceived.Result -> ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
        .toolUseId(intent)
        .contentOfBlocks(parts.map { it.toResultBlock() })
        .build())
    is Perceived.Text -> if (cache == null) ContentBlockParam.ofText(text) else {
        ContentBlockParam.ofText(TextBlockParam.builder().text(text).cacheControl(cache).build())
    }
    is Perceived.Image -> ContentBlockParam.ofImage(ImageBlockParam.builder()
        .source(Base64ImageSource.builder()
            .data(base64)
            .mediaType(Base64ImageSource.MediaType.of(mediaType))
            .build())
        .build())
    is Perceived.Document -> ContentBlockParam.ofDocument(DocumentBlockParam.builder()
        .source(Base64PdfSource.builder().data(base64).build())
        .build())
}

private fun Perceived.toResultBlock(): ToolResultBlockParam.Content.Block = when (this) {
    is Perceived.Text -> ToolResultBlockParam.Content.Block.ofText(text)
    is Perceived.Image -> ToolResultBlockParam.Content.Block.ofImage(Base64ImageSource.builder()
        .data(base64)
        .mediaType(Base64ImageSource.MediaType.of(mediaType))
        .build())
    is Perceived.Document -> ToolResultBlockParam.Content.Block.ofDocument(Base64PdfSource.builder().data(base64).build())
    is Perceived.Result -> error("A tool result never nests another one")
}

private val MonologueVisibility.claudeDisplay: ThinkingConfigAdaptive.Display get() = when (this) {
    HIDDEN -> ThinkingConfigAdaptive.Display.OMITTED
    SUMMARY -> ThinkingConfigAdaptive.Display.SUMMARIZED
    // requires the thinking-display-updates-2026-08-18 beta header
    UPDATES -> ThinkingConfigAdaptive.Display.of("updates")
}

/** Claude's lowest effort is `low`. */
private val Effort.claudeEffort: OutputConfig.Effort get() = when (this) {
    NONE, MINIMAL, LOW -> OutputConfig.Effort.LOW
    MEDIUM -> OutputConfig.Effort.MEDIUM
    HIGH -> OutputConfig.Effort.HIGH
    XHIGH -> OutputConfig.Effort.XHIGH
    MAX -> OutputConfig.Effort.MAX
}
