package dev.trellis.sync

/**
 * 一次同步的阶段进度：把「同步中」拆成按数据域推进的阶段。
 *
 * [total] 是本轮参与同步的数据域总数；[completed] 是已经完成的域数。
 * [domainId] 非空表示正在同步这个域（UI 可以显示当前阶段名），为空表示两个阶段之间/收尾。
 */
data class SyncProgress(
    val completed: Int,
    val total: Int,
    val domainId: String? = null,
)
