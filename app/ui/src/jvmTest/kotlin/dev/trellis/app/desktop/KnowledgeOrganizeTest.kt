package dev.trellis.app.desktop

import dev.trellis.ai.LlmClient
import dev.trellis.ai.LlmMessage
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * 共享整理实现的最小闭环：概念、别名、图建议都必须真的落盘。
 *
 * 桌面和手机页面现在都调用 [organizeKnowledgeNote]；这个用例保证“只改页面、
 * 把后处理漏掉”的回归不会再出现。
 */
class KnowledgeOrganizeTest {

    private class FakeLlm(private val raw: String) : LlmClient {
        override suspend fun complete(messages: List<LlmMessage>): String = raw
    }

    @Test
    fun organizerWritesConceptsAliasesAndGraphSuggestions() = runTest {
        val home = Files.createTempDirectory("trellis-knowledge-organize").toFile()
        val runtime = AppRuntime.create(home)
        try {
            val store = runtime.knowledgeStore
            val note = store.create("TCP 笔记")
            val body = "# 传输层\n\nTCP 三次握手是建立连接的过程。第一次握手客户端发送 SYN，" +
                "第二次服务端返回 SYN+ACK，第三次客户端再回 ACK。"
            store.save(note.copy(body = body))

            val metaStore = ConceptMetaStore(runtime.home)
            val raw = """
                {"concepts":[
                  {"name":"TCP 三次握手","definition":"建立连接的三步过程",
                   "mention":"TCP 三次握手","aliases":["三次握手"]}
                ],"fills":[],"categories":[],"relations":[]}
            """.trimIndent()

            val result = organizeKnowledgeNote(
                runtime = runtime,
                store = store,
                metaStore = metaStore,
                id = note.id,
                client = FakeLlm(raw),
            )

            assertTrue(result.changed, result.message)
            val saved = store.read(note.id)!!
            assertTrue(saved.concepts.any { it.contains("TCP 三次握手") }, saved.concepts.toString())
            assertTrue(
                metaStore.identities().any { identity ->
                    identity.name.contains("TCP 三次握手") && identity.aliases.contains("三次握手")
                },
                metaStore.identities().toString(),
            )
            val cache = KnowledgeGraphStore(runtime.home, runtime.clock).loadCache()
            assertTrue(cache.noteSuggestions.containsKey(note.id), "整理完必须写图建议缓存")
            assertEquals(1, cache.noteSuggestions.size)
        } finally {
            runtime.shutdown()
        }
    }
}
