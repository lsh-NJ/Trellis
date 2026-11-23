package dev.trellis.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * OpenAI 兼容协议的“线路格式”只在这里定义一次。
 *
 * 桌面（java.net.http）和 Android（HttpURLConnection）的差别应该只在**怎么发字节**；
 * 请求体字段、SSE 分片解析、JSON null 的处理必须逐字一致。以前两份
 * `HttpLlmClient` 各自实现，结果 Android 漏了 `completeText` / `thinking` /
 * `JsonNull`，这类漂移编译器和普通聊天都发现不了。
 */
internal object LlmProtocol {

    private val json = Json { ignoreUnknownKeys = true }

    /** 是否在请求体里带 `thinking={"type":"enabled"}`。规则与桌面旧实现一致。 */
    fun thinkingFor(config: LlmConfig): Boolean =
        config.thinking ?: config.endpoint.contains("deepseek", ignoreCase = true)

    fun requestBody(
        config: LlmConfig,
        messages: List<LlmMessage>,
        stream: Boolean,
        jsonMode: Boolean,
        temperature: Double,
        maxTokens: Int,
        thinkingEnabled: Boolean = thinkingFor(config),
    ): String = buildJsonObject {
        put("model", config.model)
        put("temperature", temperature)
        put("stream", stream)
        if (jsonMode) {
            // 让接口保证输出是合法 JSON。
            // 注意：开了它还必须 (a) prompt 里出现 json 这个词，
            // (b) 给足 max_tokens，否则会被截断成半截 JSON。
            put("response_format", buildJsonObject { put("type", "json_object") })
        }
        put("max_tokens", maxTokens)
        if (thinkingEnabled) {
            put("thinking", buildJsonObject { put("type", "enabled") })
        }
        putJsonArray("messages") {
            for (message in messages) {
                addJsonObject {
                    put("role", message.role.name.lowercase())
                    if (message.images.isEmpty()) {
                        // 没有图片时保持老样子（纯字符串），别为视觉把文本链路也改了。
                        put("content", message.content)
                    } else {
                        putJsonArray("content") {
                            if (message.content.isNotBlank()) {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", message.content)
                                }
                            }
                            for (url in message.images) {
                                addJsonObject {
                                    put("type", "image_url")
                                    putJsonObject("image_url") { put("url", url) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }.toString()

    /**
     * 从 `choices[0].message` 里取正文与思考。
     *
     * 正文在 `content`；开了思考的模型（DeepSeek）另给 `reasoning_content`。
     * 有些服务会在 content 里再套一层 JSON（比如强制 JSON 模式），
     * 那也不影响这里 —— 外层解析出来是字符串，交给 [JsonExtraction] 就行。
     */
    fun extractReply(raw: String): LlmReply {
        val root = json.parseToJsonElement(raw).jsonObject
        val choices = root["choices"] as? JsonArray
        if (choices.isNullOrEmpty()) {
            throw LlmException("模型返回里没有 choices：" + raw.take(300))
        }
        val message = choices[0].jsonObject["message"] as? JsonObject
            ?: throw LlmException("模型返回里没有 message：" + raw.take(300))
        val contentElement = message["content"]
            ?: throw LlmException("模型返回里没有 content：" + raw.take(300))
        // 视觉模型有时把 content 回成 [{type:"text", text:"..."}]，这里摊平。
        // DeepSeek 的 JSON 模式偶尔会返回空内容（官方文档承认了这一点），
        // 返回空串而不是抛异常：让重试循环把它当成“没给出 JSON”再问一次。
        val content = flattenText(contentElement) ?: ""
        val reasoning = message["reasoning_content"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
        return LlmReply(content = content, reasoning = reasoning)
    }

    /** SSE 分片：正文 `choices[0].delta.content` 与思考 `delta.reasoning_content`。 */
    data class SseDelta(val content: String?, val reasoning: String?)

    /** 首包/尾包可能只有其中一种，缺的那个给 null 让调用方跳过。 */
    fun extractDelta(raw: String): SseDelta? {
        val root = json.parseToJsonElement(raw).jsonObject
        val choices = root["choices"] as? JsonArray ?: return null
        val first = choices.firstOrNull()?.jsonObject ?: return null
        val delta = first["delta"] as? JsonObject ?: return null
        return SseDelta(
            content = flattenText(delta["content"]),
            reasoning = flattenText(delta["reasoning_content"]),
        )
    }

    /**
     * content 可能是字符串，也可能是 `[{type:"text", text:"..."}]` 数组；空数组算没有。
     *
     * **JSON null 必须显式挡掉**：`JsonNull` 也是 JsonPrimitive，`.content` 会返回
     * 字符串 `"null"`；开思考后首批分片的 content 就是 null，不挡的话会把字面量
     * `null` 拼进正文。
     */
    fun flattenText(element: JsonElement?): String? = when (element) {
        null, is JsonNull -> null
        is JsonArray -> element.mapNotNull { part ->
            (part as? JsonObject)?.get("text")?.let(::flattenText)
        }.joinToString("").ifEmpty { null }
        is JsonPrimitive -> element.contentOrNull
        else -> null
    }
}
