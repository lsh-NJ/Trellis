package dev.trellis.app.desktop

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 组件库用的图标词汇。
 *
 * 为什么不继续用 [ChromeIcon]：那是 8×8 像素块，作为**导航**的品牌语言很好，
 * 但放进彩色圆片里就变成一坨噪点。真实样张用的是统一粗细的线性图标，
 * 所以这里映射到 material-icons-core 的 outlined 集（随 material3 传递，无需新依赖）。
 *
 * 只收核心集里真有的那批；缺的语义就用最接近的，不引 material-icons-extended（约 40MB）。
 */
internal enum class KitIcon {
    Sparkle, Star, Lock, Person, Phone, Search, Settings, Favorite, List, Notifications, Info, Play, Home, Done, Menu,
}

/**
 * 星芒：四角主星 + 两颗小星。
 *
 * 为什么自己画：material-icons-core 里只有规规矩矩的五角星，放在「模型」这一行像收藏按钮。
 * 四角星是 AI 领域已经固化的符号，两条斜切曲线也比五角星更「亮」，配 18% 的圆片底色刚好。
 */
private val SparkleVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "Sparkle",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            // 主星：上下左右四个尖，腰部收窄
            moveTo(10.5f, 2.5f)
            curveTo(10.9f, 8.1f, 12.4f, 9.6f, 18f, 10f)
            curveTo(12.4f, 10.4f, 10.9f, 11.9f, 10.5f, 17.5f)
            curveTo(10.1f, 11.9f, 8.6f, 10.4f, 3f, 10f)
            curveTo(8.6f, 9.6f, 10.1f, 8.1f, 10.5f, 2.5f)
            close()
            // 右上小星
            moveTo(18f, 13.5f)
            curveTo(18.2f, 15.9f, 18.9f, 16.6f, 21.3f, 16.8f)
            curveTo(18.9f, 17f, 18.2f, 17.7f, 18f, 20.1f)
            curveTo(17.8f, 17.7f, 17.1f, 17f, 14.7f, 16.8f)
            curveTo(17.1f, 16.6f, 17.8f, 15.9f, 18f, 13.5f)
            close()
        }
    }.build()
}

/**
 * 过程区「思考」图标：一个灯泡（圆形灯罩 + 底座两横）。
 *
 * 为什么手绘：material-icons-core 里的灯泡是 filled 大图标，缩到 13dp 就糊成一团；
 * 这里只用两笔——一个圆和两道底座横线，缩到 12dp 仍然认得出。
 */
internal val ProcessThinkingIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ProcessThinking",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // 思考气泡：一个大圆 + 两个顺着左下角冒出来的小圆点。
        // 试过灯泡：13dp 下灯罩和灯座糊成一个"气球"，气泡的轮廓反而更清楚。
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.2f,
        ) {
            // 大气泡：圆心 (13.2, 9.4)、半径 6.2（四段三次贝塞尔近似圆）
            moveTo(13.2f, 3.2f)
            curveTo(16.624f, 3.2f, 19.4f, 5.976f, 19.4f, 9.4f)
            curveTo(19.4f, 12.824f, 16.624f, 15.6f, 13.2f, 15.6f)
            curveTo(9.776f, 15.6f, 7f, 12.824f, 7f, 9.4f)
            curveTo(7f, 5.976f, 9.776f, 3.2f, 13.2f, 3.2f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            // 第一个点：圆心 (5.6, 17.4)、半径 1.7
            moveTo(5.6f, 15.7f)
            curveTo(6.539f, 15.7f, 7.3f, 16.461f, 7.3f, 17.4f)
            curveTo(7.3f, 18.339f, 6.539f, 19.1f, 5.6f, 19.1f)
            curveTo(4.661f, 19.1f, 3.9f, 18.339f, 3.9f, 17.4f)
            curveTo(3.9f, 16.461f, 4.661f, 15.7f, 5.6f, 15.7f)
            close()
            // 第二个点：圆心 (8.6, 20.9)、半径 1.05
            moveTo(8.6f, 19.85f)
            curveTo(9.18f, 19.85f, 9.65f, 20.32f, 9.65f, 20.9f)
            curveTo(9.65f, 21.48f, 9.18f, 21.95f, 8.6f, 21.95f)
            curveTo(8.02f, 21.95f, 7.55f, 21.48f, 7.55f, 20.9f)
            curveTo(7.55f, 20.32f, 8.02f, 19.85f, 8.6f, 19.85f)
            close()
        }
    }.build()
}

/**
 * 过程区「工具调用」图标：扳手。
 *
 * 同样手绘：一个开口的 C 形头 + 一根斜柄，13dp 下轮廓清楚。
 */
internal val ProcessToolIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ProcessTool",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.4f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
        ) {
            // 扳手：C 形头（开口朝右上）+ 粗柄斜向左下。小尺寸只画中心线，靠线宽撑实体。
            moveTo(15.6f, 3.6f)
            curveTo(13.6f, 3.9f, 12f, 5.6f, 12f, 7.7f)
            curveTo(12f, 8.4f, 12.2f, 9f, 12.5f, 9.6f)
            lineTo(5.1f, 17f)
            curveTo(4.3f, 17.8f, 4.3f, 19.1f, 5.1f, 19.9f)
            curveTo(5.9f, 20.7f, 7.2f, 20.7f, 8f, 19.9f)
            lineTo(15.4f, 12.5f)
            curveTo(16f, 12.8f, 16.6f, 13f, 17.3f, 13f)
            curveTo(19.3f, 13f, 20.9f, 11.4f, 20.9f, 9.4f)
            curveTo(20.9f, 8.9f, 20.8f, 8.5f, 20.7f, 8.1f)
            lineTo(18f, 10.8f)
            lineTo(15.2f, 8f)
            lineTo(17.9f, 5.3f)
            curveTo(17.2f, 3.9f, 16.6f, 3.5f, 15.6f, 3.6f)
            close()
        }
    }.build()
}

internal fun KitIcon.vector(): ImageVector = when (this) {
    KitIcon.Sparkle -> SparkleVector
    KitIcon.Star -> Icons.Outlined.Star
    KitIcon.Lock -> Icons.Outlined.Lock
    KitIcon.Person -> Icons.Outlined.Person
    KitIcon.Phone -> Icons.Outlined.Phone
    KitIcon.Search -> Icons.Outlined.Search
    KitIcon.Settings -> Icons.Outlined.Settings
    KitIcon.Favorite -> Icons.Outlined.Favorite
    KitIcon.List -> Icons.Outlined.List
    KitIcon.Notifications -> Icons.Outlined.Notifications
    KitIcon.Info -> Icons.Outlined.Info
    KitIcon.Play -> Icons.Outlined.PlayArrow
    KitIcon.Home -> Icons.Outlined.Home
    KitIcon.Done -> Icons.Outlined.Done
    KitIcon.Menu -> Icons.Outlined.Menu
}
