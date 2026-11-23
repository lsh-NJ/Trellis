package dev.trellis.app.desktop

import dev.trellis.ai.LlmConfig

/** 桌面 JVM：共享实现 + `:net` 的 java.net.http 传输。 */
internal actual fun createWebResearch(
    config: LlmConfig,
    timeoutSeconds: Long,
): ResearchGateway? = DeepSeekWebResearch(config, timeoutSeconds)
