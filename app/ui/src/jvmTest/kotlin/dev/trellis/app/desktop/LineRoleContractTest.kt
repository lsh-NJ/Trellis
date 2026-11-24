package dev.trellis.app.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「线的角色」契约：卡片边界必须看得见，装饰线必须安静。
 *
 * 背景（2026-11-22 R0 / A-01）：配色装配层把 `ColorScheme.outlineVariant` 抬到对
 * `surface` 与页面底都 ≥3:1，充当**卡片边界**；`TokenColors.rule` 由它压回，是
 * 约 1.4–1.5:1 的**装饰发丝线**。两者语义相反，读错一处就是回归：
 *
 * - 卡片/组卡描边读 `rule`（或再乘 alpha）→ 卡片重新溶进背景，A-01 白修；
 * - 分隔线/导航竖线读 `outlineVariant` → 满屏硬边，「线框感」回潮。
 *
 * 这类错误编译期完全看不出来，只能靠源码契约钉住。这里的做法和
 * [PhoneScreenContractTest] 一样：先剥注释（注释里提到 token 不算数），
 * 再按文件精确匹配「读写哪个角色」的那一行/那一段。
 *
 * 只钉本次收口的 5 个文件。以后新增卡片/分隔线请复用同样的两种写法，
 * 或者把新文件加进 [files] 的清单里。
 */
class LineRoleContractTest {

    private val sourceDir = File("src/jvmAndAndroidMain/kotlin/dev/trellis/app/desktop")

    private val files = listOf(
        "GoalScreen.kt",
        "PracticeScreen.kt",
        "SettingsScreen.kt",
        "AppScreen.kt",
        "MarkdownText.kt",
    )

    private fun source(name: String): String {
        val file = File(sourceDir, name)
        assertTrue(file.isFile, "找不到源码 $file（测试工作目录应位于 app/ui）")
        return stripComments(file.readText())
    }

    /** 源码里必须出现这段写法（连续空白归一化，避免缩进变化把契约弄红）。 */
    private fun assertUses(source: String, snippet: String, where: String) {
        assertTrue(
            normalize(source).contains(normalize(snippet)),
            "$where 应该读正确的色角色，但源码里找不到：\n$snippet",
        )
    }

    /** 源码里不许再出现这段写法（禁止的旧读法）。 */
    private fun assertDoesNotUse(source: String, snippet: String, where: String) {
        assertTrue(
            !normalize(source).contains(normalize(snippet)),
            "$where 仍在读错误的色角色：\n$snippet",
        )
    }

    private fun count(source: String, snippet: String): Int {
        val haystack = normalize(source)
        val needle = normalize(snippet)
        var index = haystack.indexOf(needle)
        var hits = 0
        while (index >= 0) {
            hits++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return hits
    }

    private fun normalize(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    // -----------------------------------------------------------------------
    // 卡片边界：GoalScreen / PracticeScreen / SettingsScreen
    // -----------------------------------------------------------------------

    @Test
    fun goalCardBorderReadsTheCardBoundaryRole() {
        val src = source("GoalScreen.kt")
        assertUses(
            src,
            ".border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(tokens.radius.card))",
            "GoalScreen.GoalCard 卡片描边",
        )
        assertDoesNotUse(
            src,
            ".border(1.dp, colors.rule, RoundedCornerShape(tokens.radius.card))",
            "GoalScreen.GoalCard 卡片描边",
        )
    }

    @Test
    fun exerciseCardBorderReadsTheCardBoundaryRole() {
        val src = source("PracticeScreen.kt")
        assertUses(
            src,
            ".border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(tokens.radius.card))",
            "PracticeScreen.ExerciseCard 卡片描边",
        )
        assertDoesNotUse(
            src,
            ".border(1.dp, colors.rule, RoundedCornerShape(tokens.radius.card))",
            "PracticeScreen.ExerciseCard 卡片描边",
        )
    }

    @Test
    fun appearanceGroupsUseThePageSectionLanguage() {
        // F-26：外观七组不再用「凹陷底 + 发丝边框」组卡，避免一页里两套容器语言；
        // 组卡底色/描边这两句写法都不该再出现在外观组里（区段语言只用标题 + 发丝线）。
        val src = source("SettingsScreen.kt")
        assertDoesNotUse(
            src,
            ".background(tokens.colors.sunken.copy(alpha = 0.35f))",
            "SettingsScreen.AppearanceGroup 组卡底色",
        )
        assertDoesNotUse(
            src,
            ".border(1.dp, tokens.colors.rule.copy(alpha = 0.55f), shape)",
            "SettingsScreen.AppearanceGroup 旧组卡描边",
        )
        assertUses(src, "private fun AppearanceGroup(", "外观组仍是同一个组件（只换容器语言）")
    }

    // -----------------------------------------------------------------------
    // 装饰线：AppScreen / MarkdownText / SettingsScreen 区段发丝线
    // -----------------------------------------------------------------------

    @Test
    fun appScreenDecorativeLinesReadTheHairlineRole() {
        val src = source("AppScreen.kt")
        // 左栏导航与内容之间的竖线。
        assertUses(src, "val divider = LocalTrellisTokens.current.colors.rule", "AppScreen.NavRail 导航竖线")
        assertDoesNotUse(
            src,
            "val divider = MaterialTheme.colorScheme.outlineVariant",
            "AppScreen.NavRail 导航竖线",
        )
        // 任务行的分隔线（未完成分组与已完成分组各一处）。
        val taskRows = "HorizontalDivider(thickness = 1.dp, color = LocalTrellisTokens.current.colors.rule)"
        assertTrue(count(src, taskRows) >= 2, "AppScreen 任务行分隔线应有两处读 rule，实际 ${count(src, taskRows)} 处")
        assertDoesNotUse(
            src,
            "HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)",
            "AppScreen 任务行分隔线",
        )
        // KPI 卡里的竖分隔。
        assertUses(
            src,
            ".height(42.dp) .background(LocalTrellisTokens.current.colors.rule)",
            "AppScreen.QuadDivider KPI 竖分隔",
        )
        // host 卡片外壳是唯一允许在本文件读 outlineVariant 的地方（卡片边界）。
        assertUses(
            src,
            ".border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)",
            "AppScreen.BentoCard 宿主卡片边界",
        )
    }

    @Test
    fun markdownDecorativeLinesReadTheHairlineRole() {
        val src = source("MarkdownText.kt")
        // 引用块左条。
        assertUses(
            src,
            ".width(2.dp) .fillMaxHeight() .background(LocalTrellisTokens.current.colors.rule)",
            "MarkdownText 引用块左条",
        )
        // Markdown 分割线（`---`）与表格行分隔线：两处都读 rule。
        val dividers = "color = LocalTrellisTokens.current.colors.rule,"
        assertTrue(count(src, dividers) >= 2, "MarkdownText 分割线应有两处读 rule，实际 ${count(src, dividers)} 处")
        assertDoesNotUse(
            src,
            ".background(MaterialTheme.colorScheme.outlineVariant)",
            "MarkdownText 引用块左条",
        )
        assertDoesNotUse(
            src,
            "color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)",
            "MarkdownText 表格行分隔线",
        )
    }

    @Test
    fun settingsSectionHairlineReadsTheHairlineRole() {
        val src = source("SettingsScreen.kt")
        assertUses(
            src,
            ".height(1.dp) .background(tokens.colors.rule)",
            "SettingsScreen.SettingsSection 区段发丝线",
        )
        assertDoesNotUse(
            src,
            "outlineVariant.copy(alpha = 0.55f)",
            "SettingsScreen 区段发丝线",
        )
    }

    /**
     * 去掉行注释与块注释，保留字符串与换行。和 [PhoneScreenContractTest] 同一套简化规则：
     * 不追求完整词法分析，只保证「注释里提到 token」不会被当成通过。
     */
    private fun stripComments(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    out.append("  ")
                    i += 2
                    while (i < text.length) {
                        if (text[i] == '*' && i + 1 < text.length && text[i + 1] == '/') {
                            out.append("  ")
                            i += 2
                            break
                        }
                        out.append(if (text[i] == '\n') '\n' else ' ')
                        i++
                    }
                }
                c == '"' && i + 2 < text.length && text[i + 1] == '"' && text[i + 2] == '"' -> {
                    out.append("\"\"\"")
                    i += 3
                    while (i < text.length) {
                        if (text[i] == '"' && i + 2 < text.length && text[i + 1] == '"' && text[i + 2] == '"') {
                            out.append("\"\"\"")
                            i += 3
                            break
                        }
                        out.append(text[i])
                        i++
                    }
                }
                c == '"' -> {
                    // 普通字符串：原样保留（内部可能含 //，不能当注释）。
                    out.append(c)
                    i++
                    while (i < text.length) {
                        val d = text[i]
                        out.append(d)
                        i++
                        if (d == '\\' && i < text.length) {
                            out.append(text[i])
                            i++
                        } else if (d == '"') {
                            break
                        }
                    }
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }
}
