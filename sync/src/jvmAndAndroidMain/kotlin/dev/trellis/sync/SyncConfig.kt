package dev.trellis.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * `<home>/sync/config.json`：同步的开关、传输方式、远端地址、启用的域。
 *
 * 传输方式：
 * - `folder`：本地/挂载目录（WebDAV 客户端、iCloud/Dropbox/Syncthing 或测试目录）；
 * - `http`：自建 HTTP 服务（可放在 token 网关 + 隧道后面）。
 *
 * token 目前和配置放同一个文件（桌面 600 / Android 应用私有目录）；如果以后要更严，
 * 再接系统安全存储。
 */
data class SyncConfig(
    val enabled: Boolean = false,
    val transport: String = TRANSPORT_HTTP,
    // 试用服务器：地址与网关口令内置成默认值，两端不用手填。
    // 直连（不走 Cloudflare Tunnel）：域名 A 记录直接指 VPS，8443 由 Caddy
    // 终结 TLS 后转给 127.0.0.1:8000；443 留给同一台机器上的代理。
    val remotePath: String = "",
    val baseUrl: String = DEFAULT_BASE_URL,
    val token: String = DEFAULT_TOKEN,
    /**
     * 同步范围分组。
     *
     * 旧版本（schema=1）只有 notes / plan-docs / check-ins。新增的计划与待办、活动与专注、
     * 概念与知识网络、共享偏好默认开启；旧配置文件读取时按 schema 迁移补上这些新域，
     * 已有用户的打卡选择保持不变。
     */
    val domains: Set<String> = DEFAULT_DOMAINS,
) {
    fun isValid(): Boolean = enabled && when (transport) {
        TRANSPORT_HTTP -> baseUrl.isNotBlank()
        else -> remotePath.isNotBlank()
    }

    companion object {
        const val DEFAULT_BASE_URL: String = "https://sync.br3akm.top:8443"
        const val DEFAULT_TOKEN: String = "yaUx5ZQkgbGdUpdQfPowpLxMcbRIBGQ6"

        const val TRANSPORT_FOLDER: String = "folder"
        const val TRANSPORT_HTTP: String = "http"
        val SUPPORTED_TRANSPORTS: Set<String> = setOf(TRANSPORT_FOLDER, TRANSPORT_HTTP)

        const val DOMAIN_NOTES: String = "notes"
        const val DOMAIN_PLAN_DOCS: String = "plan-docs"
        const val DOMAIN_CHECK_INS = "check-ins"
        const val DOMAIN_PLANS: String = "plans"
        const val DOMAIN_ACTIVITY: String = "activity"
        const val DOMAIN_CONCEPTS: String = "concepts"
        const val DOMAIN_PREFS: String = "prefs"
        const val DOMAIN_PRACTICE: String = "practice"
        val DEFAULT_DOMAINS: Set<String> = setOf(
            DOMAIN_NOTES,
            DOMAIN_PLAN_DOCS,
            DOMAIN_PLANS,
            DOMAIN_ACTIVITY,
            DOMAIN_CONCEPTS,
            DOMAIN_PREFS,
            DOMAIN_PRACTICE,
        )
        val SUPPORTED_DOMAINS: Set<String> = DEFAULT_DOMAINS + DOMAIN_CHECK_INS

        /** 配置结构版本：2 起带扩展域；1 的旧文件读取时自动补默认新域。 */
        const val SCHEMA: Int = 2
    }
}

object SyncConfigStore {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun file(home: File): File = File(File(home, "sync"), "config.json")

    fun load(home: File): SyncConfig {
        val file = file(home)
        if (!file.isFile) return SyncConfig()
        val root = runCatching {
            json.parseToJsonElement(file.readText(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject
        }.getOrNull() ?: return SyncConfig()
        val rawDomains = (root["domains"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.filter { it in SyncConfig.SUPPORTED_DOMAINS }
            ?.toSet()
            .orEmpty()
        val schema = root["schema"]?.jsonPrimitive?.intOrNull ?: 1
        val domains = when {
            schema < SyncConfig.SCHEMA -> rawDomains + SyncConfig.DEFAULT_DOMAINS
            rawDomains.isEmpty() -> SyncConfig().domains
            else -> rawDomains
        }
        val transport = root["transport"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it in SyncConfig.SUPPORTED_TRANSPORTS }
            ?: SyncConfig().transport
        return SyncConfig(
            enabled = root["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            transport = transport,
            remotePath = root["remotePath"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            // 地址与口令是内置的固定值：不读旧配置，避免残留的临时隧道地址继续生效。
            baseUrl = SyncConfig.DEFAULT_BASE_URL,
            token = SyncConfig.DEFAULT_TOKEN,
            domains = domains,
        )
    }

    fun save(home: File, config: SyncConfig) {
        val file = file(home)
        file.parentFile?.mkdirs()
        val root = buildJsonObject {
            put("schema", SyncConfig.SCHEMA)
            put("enabled", config.enabled)
            put("transport", config.transport)
            put("remotePath", config.remotePath)
            put("baseUrl", config.baseUrl)
            put("token", config.token)
            put("domains", buildJsonArray { config.domains.sorted().forEach { add(it) } })
        }
        val tmp = File(file.parentFile, file.name + ".tmp-" + System.nanoTime())
        try {
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
