package dev.trellis.ai

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 安卓上的 `/chat/completions` 客户端。
 *
 * 和桌面版**协议一致**：请求体拼装、SSE 分片、完整回复解析都走 [LlmProtocol]，
 * 这里只负责 `HttpURLConnection` 传输。
 *
 * 之前这里是一份完整拷贝，结果漏了 `completeText` / `thinking` / `JsonNull`，
 * 桌面上正常的会话摘要和 `plan_week` 周文档到了手机上就会被 JSON mode 或截断影响。
 * 现在线路格式只有一份，两份实现只允许在“怎么发字节”上不同。
 *
 * `HttpURLConnection` 的 `readTimeout` 天生是「两次读之间的最大间隔」，
 * 正好就是桌面版用看门狗线程要防的断流语义，所以不需要再养一个线程。
 */
class HttpLlmClient(
    private val config: LlmConfig,
    private val timeoutSeconds: Long = 90,
    private val temperature: Double = 0.2,
    private val maxTokens: Int = 8192,
    private val streamIdleSeconds: Long = 60,
    private val completeIdleSeconds: Long = 120,
) : LlmClient {

    private val thinkingEnabled: Boolean = LlmProtocol.thinkingFor(config)

    override suspend fun complete(messages: List<LlmMessage>): String =
        completeWithReasoning(messages).content

    override suspend fun completeText(messages: List<LlmMessage>): String =
        completeReply(messages, jsonMode = false).content

    override suspend fun completeWithReasoning(messages: List<LlmMessage>): LlmReply =
        completeReply(messages, jsonMode = true)

    private suspend fun completeReply(messages: List<LlmMessage>, jsonMode: Boolean): LlmReply {
        val body = requestBody(messages, stream = false, jsonMode = jsonMode)
        val (status, text) = withContext(Dispatchers.IO) { post(body, stream = false) }
        if (status !in 200..299) {
            throw LlmException("模型接口返回 " + status + "：" + text.take(500))
        }
        return LlmProtocol.extractReply(text)
    }

    override suspend fun stream(
        messages: List<LlmMessage>,
        onDelta: suspend (String) -> Unit,
        onReasoning: suspend (String) -> Unit,
        jsonMode: Boolean,
    ): String {
        val body = requestBody(messages, stream = true, jsonMode = jsonMode)
        val full = StringBuilder()

        withContext(Dispatchers.IO) {
            val connection = open(body, stream = true, readTimeoutSeconds = streamIdleSeconds)
            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    val text = runCatching {
                        connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull().orEmpty()
                    throw LlmException("模型接口返回 " + status + "：" + text.take(500))
                }
                val input = connection.inputStream
                // 用户点「停止生成」时把阻塞中的读踢醒：协程取消打断不了 InputStream，
                // 只能挂一个「取消时顺手 close」的兄弟协程。
                val closeOnCancel = launch {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { input.close() }
                    }
                }
                try {
                    input.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data.isEmpty()) continue
                            if (data == "[DONE]") break
                            val delta = runCatching { LlmProtocol.extractDelta(data) }.getOrNull() ?: continue
                            // 思考内容单独走 onReasoning；空白分片不送。
                            delta.reasoning?.takeIf { it.isNotBlank() }?.let { onReasoning(it) }
                            val chunk = delta.content
                            if (chunk.isNullOrEmpty()) continue
                            full.append(chunk)
                            onDelta(chunk)
                        }
                    }
                } catch (e: IOException) {
                    // 用户点了停止：这是取消，不是断流，不能报成「网络断了」。
                    ensureActive()
                    if (e is SocketTimeoutException) {
                        throw LlmException(
                            "模型响应超时：" + streamIdleSeconds + " 秒没有新内容，网络或代理可能断了。可以重试这一轮，或先点「停止生成」。",
                        )
                    }
                    throw e
                } finally {
                    closeOnCancel.cancel()
                    runCatching { input.close() }
                }
            } finally {
                runCatching { connection.disconnect() }
            }
        }
        return full.toString()
    }

    /** 非流式：读完整响应体。 */
    private fun post(body: String, stream: Boolean): Pair<Int, String> {
        val connection = open(body, stream = stream, readTimeoutSeconds = completeIdleSeconds)
        return try {
            val status = connection.responseCode
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                .orEmpty()
            status to text
        } catch (e: SocketTimeoutException) {
            throw LlmException(
                "模型响应超时：" + completeIdleSeconds + " 秒没有新内容，网络或代理可能断了。可以重试这一轮。",
            )
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun open(body: String, stream: Boolean, readTimeoutSeconds: Long): HttpURLConnection {
        val connection = (URL(config.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = (timeoutSeconds * 1000).toInt().coerceAtMost(Int.MAX_VALUE)
            // 关键：这是「两次读之间的最大间隔」，正好对应桌面版那个看门狗要防的断流。
            readTimeout = (readTimeoutSeconds * 1000).toInt().coerceAtMost(Int.MAX_VALUE)
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer " + config.apiKey)
            setRequestProperty("Accept", if (stream) "text/event-stream" else "application/json")
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return connection
    }

    /** 请求体；字段与桌面版逐字对齐，见 [LlmProtocol]。 */
    internal fun requestBody(
        messages: List<LlmMessage>,
        stream: Boolean,
        jsonMode: Boolean,
    ): String = LlmProtocol.requestBody(
        config = config,
        messages = messages,
        stream = stream,
        jsonMode = jsonMode,
        temperature = temperature,
        maxTokens = maxTokens,
        thinkingEnabled = thinkingEnabled,
    )
}
