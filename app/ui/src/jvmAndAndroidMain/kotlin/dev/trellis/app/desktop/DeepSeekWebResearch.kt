package dev.trellis.app.desktop

import dev.trellis.ai.LlmConfig
import dev.trellis.net.httpPostJson
import kotlinx.serialization.json.Json

/**
 * DeepSeek 官方 Search / Fetch 的共享实现。
 *
 * 传输走 `:net` 的 `httpPostJson`：桌面是 `java.net.http`，Android 是
 * `HttpURLConnection`；协议、解析、降级逻辑只保留这一份。
 */
internal class DeepSeekWebResearch(
    private val config: LlmConfig,
    private val timeoutSeconds: Long = 20,
) : ResearchGateway {

    private val endpoint: String = config.endpoint
        .removeSuffix("/v1/chat/completions")
        .removeSuffix("/chat/completions")
        .trimEnd('/')

    override suspend fun gather(goal: String): ResearchSources? {
        if (config.apiKey.isBlank()) return null
        val queries = listOf(
            goal,
            goal + " 学习路径 阶段",
            goal + " 教程 项目实战",
        )
        val hits = linkedMapOf<String, ResearchHit>()
        queries.forEach { query ->
            search(query, count = 5).forEach { hit ->
                if (hit.url.isNotBlank()) hits.putIfAbsent(hit.url, hit)
            }
        }
        val ordered = hits.values.sortedByDescending { it.authority }.take(8)
        if (ordered.isEmpty()) return null
        val pages = ordered
            .filter { it.summary.length >= 80 && it.url.startsWith("http") }
            .take(2)
            .mapNotNull { hit ->
                fetch(hit.url)?.let { page ->
                    page.copy(
                        url = page.url.ifBlank { hit.url },
                        title = page.title.ifBlank { hit.title },
                    )
                }
            }
        return ResearchSources(hits = ordered, pages = pages)
    }

    override suspend fun search(query: String, count: Int): List<ResearchHit> {
        val body = """
            {"query":${quote(query)},"count":${count.coerceIn(1, 50)}}
        """.trim()
        val raw = post("/v1/tools/search", body) ?: return emptyList()
        return parseSearchResults(raw)
    }

    internal suspend fun fetch(url: String): ResearchPage? {
        val body = """{"url":${quote(url)}}"""
        val raw = post("/v1/tools/fetch", body) ?: return null
        return parseFetchedPage(raw)
    }

    private suspend fun post(path: String, body: String): String? {
        val result = runCatching {
            httpPostJson(
                url = endpoint + path,
                body = body,
                headers = mapOf(
                    "Authorization" to "Bearer " + config.apiKey,
                    "Content-Type" to "application/json",
                ),
                timeoutSeconds = timeoutSeconds.toInt().coerceAtLeast(1),
            )
        }.onFailure { error ->
            appendWebResearchLog("web research " + path + " 失败：" + (error.message ?: error::class.simpleName))
        }.getOrNull() ?: return null
        if (!result.ok) {
            appendWebResearchLog("web research " + path + " → HTTP " + result.status)
            return null
        }
        return result.body
    }

    private fun quote(text: String): String =
        Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(text))
}
