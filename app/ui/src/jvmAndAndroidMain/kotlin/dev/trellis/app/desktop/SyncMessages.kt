package dev.trellis.app.desktop

import dev.trellis.sync.SyncReport
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 同步状态的**展示文案**：把错误原文翻成「人话 + 下一步」，把成功结果收敛成一行。
 *
 * 背景（R0 评审 F-03）：设置页以前把同一句 `HTTP 530: error code: 1033; notes: …`
 * 原样渲染了四遍——账号区一次、多端同步区「上次同步」一次、错误行一次、标题状态一次。
 * 用户既不知道发生了什么，也不知道该点哪。这里只放纯函数，界面只负责摆位置：
 * 账号区不再渲染错误，多端同步区只留一个错误块（[SyncErrorHint]），成功只留一行。
 *
 * 已知错误类型（401 / 403 / 5xx / 超时 / 网络不通）不把服务端正文糊到界面上；
 * **未知错误保留原文**，否则用户和我们都无从排查。
 */
internal data class SyncErrorHint(
    /** 一句话说清楚发生了什么。 */
    val headline: String,
    /** 一句话说清楚下一步点哪里。 */
    val nextStep: String,
    /** 只有未知错误才带上原文；已知错误不倾倒服务端正文。 */
    val rawDetail: String? = null,
)

/** `HTTP 530`、`HTTP：530`、`HTTP 401 Unauthorized` 都认。 */
private val httpStatusPattern = Regex("""HTTP\s*[:：]?\s*(\d{3})\b""", RegexOption.IGNORE_CASE)

private val timeoutTokens = listOf(
    "超时",
    "timeout",
    "timed out",
    "sockettimeout",
)

private val networkTokens = listOf(
    "unknownhost",
    "connectexception",
    "connection refused",
    "connection reset",
    "noroutetohost",
    "network is unreachable",
    "failed to connect",
    "connect timed out",
    "网络不可用",
    "网络异常",
    "网络错误",
    "无法连接",
    "连接失败",
    "连接被拒绝",
    "离线",
)

private val loginExpiredTokens = listOf(
    "登录已过期",
    "请重新登录",
    "未登录",
    "unauthorized",
)

/**
 * 「账号服务器和同步配置对不上」——AppRuntime.restartSync 的既有错误原文。
 *
 * F-09：这句原文里写着「或改同步地址」，但同步地址是内置的、界面上没有输入框；
 * 界面上改成「用此账号重新开启同步」这个真能做的动作。
 */
private val accountMismatchTokens = listOf(
    "账号服务器与同步地址不一致",
    "账号和同步服务对不上",
)

/** 这条同步错误是不是「账号与同步配置对不上」（据此给「重新绑定」入口）。 */
internal fun isSyncAccountMismatch(raw: String?): Boolean {
    val lower = raw?.lowercase().orEmpty()
    return lower.isNotBlank() && accountMismatchTokens.any { lower.contains(it) }
}

/**
 * 错误原文 → 人话 + 下一步。空白返回 null（界面据此不画错误块）。
 *
 * 判定顺序按「越具体越先」：HTTP 状态码 → 超时 → 网络异常 → 未知。
 * 注意 5xx 必须在「网络」之前判：`HTTP 530: error code: 1033` 这类网关错误
 * 正文里经常夹着网络字样，但问题在服务端，不该让用户去查自己的网线。
 */
internal fun syncErrorHint(raw: String?): SyncErrorHint? {
    val text = raw?.trim()?.removePrefix("\uFEFF").orEmpty()
    if (text.isBlank()) return null
    val lower = text.lowercase()
    val status = httpStatusPattern.find(text)?.groupValues?.get(1)?.toIntOrNull()

    // F-09：同步服务器地址是应用内置的，用户在界面上改不了——错误文案不能再指路
    // 「去改地址」（评审实测：指引指向的输入框根本不存在）。这里只按真实原因给下一步。
    if (accountMismatchTokens.any { lower.contains(it) }) {
        return SyncErrorHint(
            headline = "账号和当前的同步服务对不上（多半是换过登录服务器）。",
            nextStep = "点「用此账号重新开启同步」，让同步配置重新跟着账号走即可。",
        )
    }
    if (status == 401 || (status == null && loginExpiredTokens.any { lower.contains(it) })) {
        return SyncErrorHint(
            headline = "登录状态已过期，服务器拒绝了这次同步。",
            nextStep = "点「多端同步」里的「登录」重新登录，再点「重试」。",
        )
    }
    if (status == 403) {
        return SyncErrorHint(
            headline = "服务器拒绝了这次同步（403）。",
            nextStep = "确认当前账号有同步权限，再点「重试」。",
        )
    }
    if (status != null && status in 500..599) {
        return SyncErrorHint(
            headline = "同步服务器暂时不可用（HTTP $status）。",
            nextStep = "稍等片刻点「重试」；一直失败说明服务器在维护或网关不通。",
        )
    }
    if (status != null && status in 400..499) {
        // 401/403 之外的 4xx（404 资源不对、429 太频繁等）：不说服务端术语，但保留原文。
        return SyncErrorHint(
            headline = "同步请求被服务器退回了（HTTP $status）。",
            nextStep = "稍后点「重试」；仍然失败可以到「诊断」里看同步日志。",
            rawDetail = text,
        )
    }
    if (timeoutTokens.any { lower.contains(it) }) {
        return SyncErrorHint(
            headline = "连接同步服务器超时。",
            nextStep = "检查网络是否可用、服务器是否正忙，再点「重试」。",
        )
    }
    if (networkTokens.any { lower.contains(it) }) {
        return SyncErrorHint(
            headline = "连不上同步服务器。",
            nextStep = "检查网络是否可用，再点「重试」。",
        )
    }
    return SyncErrorHint(
        headline = "同步失败。",
        nextStep = "点「重试」；仍然失败可以复制下面的原文排查。",
        rawDetail = text,
    )
}

private val syncClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 同步完成时间 → `HH:mm`（本地时区，跟对话页/活动页的时间格式一致）。 */
internal fun formatSyncClock(epochMs: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epochMs).atZone(zone).format(syncClockFormatter)

/**
 * 成功状态的唯一一行：`上次同步 14:32 · 拉取 3，推送 1`。
 *
 * 没有时间戳（例如刚启动还没读到 `sync/state.json`）时退化成 `拉取 x，推送 y`，
 * 不编一个假时间。
 */
internal fun syncSuccessLine(report: SyncReport, lastSyncAtMs: Long?, zone: ZoneId): String {
    val noChange = report.pulled == 0 && report.pushed == 0 && report.conflicts == 0 && report.errors.isEmpty()
    val body = if (noChange) "已是最新" else "拉取 ${report.pulled}，推送 ${report.pushed}"
    return if (lastSyncAtMs == null) body else "上次同步 ${formatSyncClock(lastSyncAtMs, zone)} · $body"
}
