package dev.trellis.app.mobile

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.trellis.app.desktop.AppFonts
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.app.desktop.AppTheme
import dev.trellis.app.desktop.LocalTrellisTokens

internal val LocalPhoneDark = staticCompositionLocalOf { false }
val LocalCardColor = staticCompositionLocalOf { Color.Unspecified }

/** 等宽字体：数字、状态、栏目标签。 */
val PhoneMono: FontFamily get() = AppFonts.mono

/** 窄体：大标题、大数字。桌面的「编辑感」一半来自它。 */
val PhoneCondensed: FontFamily get() = AppFonts.condensed

private val base = Typography()

private val PhoneTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = PhoneMono,
        fontWeight = FontWeight.Medium,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.8).sp,
    ),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 26.sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = PhoneMono, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = PhoneMono, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = PhoneMono, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp),
)

@Composable
internal fun PhoneTheme(runtime: AppRuntime, content: @Composable () -> Unit) {
    val prefs = runtime.uiPrefs
    val dark = when (prefs.appearance) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val forest = !dark && prefs.theme == dev.trellis.app.desktop.DEFAULT_THEME && prefs.palette == "default"
    AppTheme(
        prefs = prefs,
        themeScheme = if (forest) Forest.scheme else runtime.themeScheme(dark),
        dark = dark,
        chrome = runtime.chromeStyle(),
        extra = runtime.extraColors(dark),
    ) {
        val tokens = LocalTrellisTokens.current
        CompositionLocalProvider(
            LocalPhoneDark provides dark,
            LocalForest provides forest,
            LocalTrellisTokens provides if (forest) Forest.tokens(tokens) else tokens,
            LocalCardColor provides tokens.colors.surface,
        ) {
            MaterialTheme(typography = if (forest) PhoneTypography.copy(
                headlineMedium = PhoneTypography.headlineMedium.copy(fontSize = 26.sp),
                titleMedium = PhoneTypography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                labelSmall = PhoneTypography.bodySmall,
            ) else PhoneTypography, content = content)
        }
    }
}

/** 间距刻度：只用这几档，散着写必然不一致。 */
object Gap {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
}

/** 拇指能稳定点到的下限。 */
val Touch = 48.dp
