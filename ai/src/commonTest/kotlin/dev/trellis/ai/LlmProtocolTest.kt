package dev.trellis.ai

import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 协议层的对等测试：桌面和 Android 都走 [LlmProtocol]，这里钉住真正容易漂移的字段。
 */
class LlmProtocolTest {

    private val deepseek = LlmConfig(
        endpoint = "https://api.deepseek.com/v1/chat/completions",
        apiKey = "k",
        model = "deepseek-chat",
    )

    private fun body(
        config: LlmConfig = deepseek,
        stream: Boolean = false,
        jsonMode: Boolean = false,
        messages: List<LlmMessage> = listOf(LlmMessage(LlmRole.User, "hi")),
        maxTokens: Int = 8192,
    ): String = LlmProtocol.requestBody(
        config = config,
        messages = messages,
        stream = stream,
        jsonMode = jsonMode,
        temperature = 0.2,
        maxTokens = maxTokens,
    )

    @Test
    fun deepseekDefaultsToThinkingAndCanBeTurnedOff() {
        assertTrue(body().contains("\"thinking\":{\"type\":\"enabled\"}"), body())
        val off = deepseek.copy(thinking = false)
        assertTrue(!body(config = off).contains("\"thinking\""), body(config = off))
    }

    @Test
    fun jsonModeOnlyAppearsWhenEnabled() {
        assertTrue(body(jsonMode = true).contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertTrue(!body(jsonMode = false).contains("response_format"))
    }

    @Test
    fun imagesUseOpenAiContentArrayWhileTextStaysString() {
        val text = body()
        assertTrue(text.contains("\"content\":\"hi\""), text)

        val vision = body(
            messages = listOf(
                LlmMessage(
                    role = LlmRole.User,
                    content = "看图",
                    images = listOf("data:image/png;base64,xx"),
                ),
            ),
        )
        assertTrue(vision.contains("\"type\":\"image_url\""), vision)
        assertTrue(vision.contains("\"type\":\"text\""), vision)
        assertTrue(vision.contains("data:image/png;base64,xx"), vision)
    }

    @Test
    fun maxTokensDefaultsTo8192() {
        assertTrue(body(maxTokens = 8192).contains("\"max_tokens\":8192"))
        assertTrue(!body(maxTokens = 8192).contains("\"max_tokens\":2048"))
    }

    @Test
    fun jsonNullContentDoesNotBecomeLiteralNull() {
        assertNull(LlmProtocol.flattenText(JsonNull))
        assertNull(LlmProtocol.flattenText(null))

        val delta = LlmProtocol.extractDelta(
            "{\"choices\":[{\"delta\":{\"content\":null,\"reasoning_content\":\"先想一下\"}}]}",
        )
        assertNull(delta?.content)
        assertEquals("先想一下", delta?.reasoning)
    }

    @Test
    fun fullReplyCarriesContentAndReasoning() {
        val reply = LlmProtocol.extractReply(
            "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"答案\"}],\"reasoning_content\":\"推理\"}}]}",
        )
        assertEquals("答案", reply.content)
        assertEquals("推理", reply.reasoning)
    }
}
