package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 组件样张（P1 重做版的自检页）。
 *
 * 一屏之内看四样东西：卡片分组有没有边界、滑动胶囊长什么样、警告模块深浅两套是否和谐、
 * 按钮层级是否拉得开。截图在 `app/ui/build/ui-shot-kit-{light,dark}.png`。
 */
private fun Modifier.androidxClip(radiusDp: androidx.compose.ui.unit.Dp): Modifier =
    this.clip(androidx.compose.foundation.shape.RoundedCornerShape(radiusDp))

@Composable
internal fun TrellisKitGallery() {
    val t = LocalTrellisTokens.current
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(t.colors.bgTop, t.colors.bgBottom)))
            .padding(horizontal = 48.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("组件样张", style = t.type.page, color = t.colors.ink)
        Text(
            "1 卡片分组 · 2 滑动胶囊 · 3 警告模块 · 4 胶囊按钮",
            style = t.type.meta,
            color = t.colors.ink3,
        )

        Text("1 · 卡片分组（每组一块面，组内不画任何线）", style = t.type.title, color = t.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f)) {
                Text("账户", style = t.type.control, color = t.colors.ink2, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                TrellisCardGroup {
                    TrellisCardRow(
                        title = "breakM",
                        subtitle = "已登录 · 本地优先",
                        icon = KitIcon.Person,
                        iconTint = t.colors.info,
                        value = "管理",
                        showChevron = true,
                        onClick = {},
                    )
                    TrellisCardRow(
                        title = "AI 服务",
                        icon = KitIcon.Star,
                        iconTint = t.colors.info,
                        value = "DeepSeek v4",
                        showChevron = true,
                        onClick = {},
                    )
                    TrellisCardRow(
                        title = "文件访问",
                        icon = KitIcon.Lock,
                        iconTint = t.colors.ok,
                        value = "完全权限",
                        valueColor = t.colors.warn,
                        onClick = {},
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text("外观", style = t.type.control, color = t.colors.ink2, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                TrellisCardGroup {
                    TrellisCardRow(
                        title = "主题",
                        icon = KitIcon.Settings,
                        iconTint = t.colors.mark,
                        value = "书桌",
                        showChevron = true,
                        onClick = {},
                    )
                    TrellisCardRow(
                        title = "皮肤",
                        icon = KitIcon.Favorite,
                        iconTint = t.colors.mark,
                        value = "雾面玻璃",
                        showChevron = true,
                        onClick = {},
                    )
                    TrellisCardRow(
                        title = "桌面通知",
                        icon = KitIcon.Notifications,
                        iconTint = t.colors.mark,
                        trailing = {
                            TrellisSwitch(checked = true, onCheckedChange = {})
                        },
                    )
                }
            }
        }

        Text("1b · 阴影强度（同一张卡，三种档）", style = t.type.title, color = t.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val levels = listOf(
                Triple("无阴影（当前 · 同样张）", 0f, "只靠色阶，卡比底亮 9 级"),
                Triple("一丝", 0.07f, "约 2–4 级明暗"),
                Triple("偏重", 0.20f, "约 15–20 级"),
            )
            levels.forEach { (label, alpha, note) ->
                Column(Modifier.weight(1f)) {
                    Text(label, style = t.type.meta, color = t.colors.ink3, modifier = Modifier.padding(bottom = 8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (alpha <= 0f) {
                                    Modifier
                                } else {
                                    Modifier.trellisShadow(
                                        color = t.colors.ink.copy(alpha = alpha),
                                        blur = 6.dp,
                                        offsetY = 3.6.dp,
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(t.radius.overlay + 2.dp),
                                    )
                                },
                            )
                            .androidxClip(t.radius.overlay + 2.dp)
                            .background(t.colors.surface),
                    ) {
                        TrellisCardRow(title = "主题", value = "书桌", showChevron = true, icon = KitIcon.Settings, onClick = {})
                        TrellisCardRow(title = "桌面通知", icon = KitIcon.Notifications, iconTint = t.colors.ok, trailing = {
                            TrellisSwitch(checked = true, onCheckedChange = {})
                        })
                    }
                    Text(note, style = t.type.meta, color = t.colors.ink3, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        Text("2 · 滑动胶囊（低阻尼弹簧，落位回弹）", style = t.type.title, color = t.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TrellisSegmented(
                    options = listOf("小", "标准", "大", "特大"),
                    selectedIndex = 1,
                    onSelect = {},
                )
                TrellisSegmented(
                    options = listOf("紧凑", "标准", "宽松"),
                    selectedIndex = 2,
                    onSelect = {},
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TrellisSegmented(
                    options = listOf("跟随系统", "浅色", "深色"),
                    selectedIndex = 0,
                    onSelect = {},
                )
                TrellisSegmented(
                    options = listOf("日", "周", "月"),
                    selectedIndex = 0,
                    onSelect = {},
                )
            }
        }

        Text("3 · 警告模块（深浅换叠加比例，不换色相）", style = t.type.title, color = t.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TrellisNotice(
                level = TrellisNoticeLevel.Info,
                title = "同步会传什么",
                modifier = Modifier.weight(1f),
            ) {
                TrellisNoticeText("只上传知识库笔记与计划文档（Markdown 明文）。会话、活动、模型 key 不上传。")
            }
            TrellisNotice(
                level = TrellisNoticeLevel.Warn,
                title = "模型未配置",
                modifier = Modifier.weight(1f),
            ) {
                TrellisNoticeText("导入 API key 之后才能用 AI 管理员；本地笔记与计划不受影响。")
            }
            TrellisNotice(
                level = TrellisNoticeLevel.Danger,
                title = "删除不可恢复",
                modifier = Modifier.weight(1f),
            ) {
                TrellisNoticeText("这一步会清掉计划库与活动库，30 天内无法恢复。建议先导出备份。")
            }
        }

        Text("4 · 胶囊按钮（实心只给一个主操作）", style = t.type.title, color = t.colors.ink)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TrellisButton("开始校准", onClick = {}, kind = TrellisButtonKind.Primary)
            TrellisButton("导入配置", onClick = {}, kind = TrellisButtonKind.Tonal)
            TrellisButton("取消", onClick = {}, kind = TrellisButtonKind.Solid)
            TrellisButton("了解更多", onClick = {}, kind = TrellisButtonKind.Ghost)
            TrellisButton("删除", onClick = {}, kind = TrellisButtonKind.Danger)
            Spacer(Modifier.width(8.dp))
            TrellisButton("紧凑", onClick = {}, kind = TrellisButtonKind.Solid, height = 30.dp)
            TrellisButton("禁用", onClick = {}, kind = TrellisButtonKind.Primary, enabled = false)
        }
        Text(
            "悬停向内容色靠 5%，按下不改变尺寸；禁用态只降透明度、保留形状。",
            style = t.type.meta,
            color = t.colors.ink3,
        )
        Box(Modifier.height(0.dp))
    }
}
