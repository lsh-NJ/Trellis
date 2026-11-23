package dev.trellis.app.desktop

import dev.trellis.ai.LlmConfig

/** Android：共享实现 + `:net` 的 HttpURLConnection 传输。 */
internal actual fun createWebResearch(
    config: LlmConfig,
    timeoutSeconds: Long,
): ResearchGateway? = DeepSeekWebResearch(config, timeoutSeconds)
