package dev.trellis.sync

import java.io.File

/**
 * 面向宿主的同步入口：读 [SyncConfig]（传输方式 + 地址 + 启用的域），拼好
 * transport/时钟/域，跑一次 [sync]。
 *
 * 传输方式：
 * - folder：本地/挂载目录；
 * - http：自建 HTTP 服务（GET/PUT/LIST），可以放在 token 网关 + 隧道后面。
 *
 * 域：内置文件域（知识库笔记、计划文档）与打卡域；业务记录域（计划与待办、
 * 活动与专注、概念库、共享偏好）由宿主通过 [extraDomains] 注入，模块本身不依赖业务模块。
 */
class TrellisSyncService(
    private val home: File,
    config: SyncConfig,
    platform: String = "unknown",
    wallClock: () -> Long = System::currentTimeMillis,
    /** 登录后的用户会话 token；HTTP 服务用它做数据归属。 */
    bearerToken: String? = null,
    checkIns: CheckInSyncDomain? = null,
    /** 宿主按当前同步范围构造的业务数据域；已由宿主按配置筛选。 */
    extraDomains: List<SyncDomain> = emptyList(),
) {

    private val syncStore = SyncStore(home)

    private val engine: SyncEngine

    init {
        require(config.isValid()) { "同步配置不完整：检查远端目录或 HTTP 地址" }
        val transport: SyncTransport = when (config.transport) {
            SyncConfig.TRANSPORT_HTTP -> HttpSyncTransport(
                baseUrl = config.baseUrl,
                token = config.token,
                bearerToken = bearerToken,
            )
            else -> FolderTransport(File(config.remotePath))
        }
        val domains = buildList<SyncDomain> {
            if (SyncConfig.DOMAIN_CHECK_INS in config.domains) {
                add(requireNotNull(checkIns) { "打卡服务不可用" })
            }
            if (SyncConfig.DOMAIN_NOTES in config.domains) {
                add(
                    FileTreeDomain(
                        id = SyncConfig.DOMAIN_NOTES,
                        root = File(File(home, "knowledge"), "notes"),
                    ),
                )
            }
            if (SyncConfig.DOMAIN_PLAN_DOCS in config.domains) {
                add(
                    FileTreeDomain(
                        id = SyncConfig.DOMAIN_PLAN_DOCS,
                        root = File(File(home, "knowledge"), "plan-docs"),
                    ),
                )
            }
            addAll(extraDomains)
        }
        engine = SyncEngine(
            remote = transport,
            store = syncStore,
            clock = HlcClock(syncStore.deviceId(), wallClock),
            domains = domains,
            platform = platform,
        )
    }

    suspend fun sync(onProgress: (SyncProgress) -> Unit = {}): SyncReport = engine.sync(onProgress)

    fun deviceId(): String = syncStore.deviceId()
}
