package dev.trellis.app.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import dev.trellis.domain.checkin.*
import dev.trellis.feature.checkin.openSqliteCheckInService
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun sampleCards(): List<CheckInCard> = runBlocking {
    val dir = Files.createTempDirectory("trellis-pool")
    val end = LocalDate.parse("2026-12-27")
    var today = end
    try {
        openSqliteCheckInService(dir.resolve("sample.db"), { today }, { today.toEpochDay() * 86400000 }).use { db ->
            val names = listOf("每日阅读", "英语听力", "晨跑", "早睡", "戒糖", "算法练习", "写日记", "冥想", "练琴")
            val icons = listOf("book", "headphones", "sneaker", "moon", "leaf", "laptop", "pencil", "lotus", "music-notes")
            names.forEachIndexed { i, name ->
                val days = listOf(34, 12, 6, 28, 9, 16, 21, 8, 7)[i]
                today = end.minusDays(90)
                suspend fun save(command: CheckInCommand) {
                    val req = CheckInRequest(UUID.randomUUID().toString(), name, command, today.toString())
                    check(db.submit(req) == CheckInResult.SAVED)
                }
                save(CheckInCommand.Create(name, today.toString(), icon = icons[i], color = checkInColors.keys.elementAt(i % 8)))
                repeat(90) { index ->
                    val left = 90 - index
                    if (left <= days || left > days + 1 && (index + i * 3) % (9 + i) != 0) {
                        save(CheckInCommand.Confirm(today.toString()))
                    }
                    today = today.plusDays(1)
                }
            }
            db.cards()
        }
    } finally { dir.toFile().deleteRecursively() }
}

internal fun sampleConfirm(card: CheckInCard): CheckInCard {
    if (!card.canConfirm()) return card
    val count = card.streak + 1
    val done = card.today.copy(state = DayState.DONE, level = listOf(1, 3, 7, 14, 30).count { count >= it },
        confirmationIds = setOf("preview"))
    return card.copy(streak = count, total = card.total + 1, monthTotal = card.monthTotal + 1,
        longest = maxOf(count, card.longest), today = done, heatmap = card.heatmap.map { if (it.date == done.date) done else it })
}

fun main() {
    val initial = sampleCards()
    application {
        Window(onCloseRequest = ::exitApplication, title = "Trellis · 打卡交互预览",
            state = rememberWindowState(width = 856.dp, height = 800.dp)) {
            var cards by remember { mutableStateOf(initial) }
            var vertical by remember { mutableStateOf(true) }
            var count by remember { mutableIntStateOf(3) }
            var generation by remember { mutableIntStateOf(0) }
            MaterialTheme {
                Column(Modifier.fillMaxSize().background(Color(0xffedf4f1)), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ vertical = !vertical }) { Text(if (vertical) "切换桌面" else "切换手机") }
                        for (n in listOf(1, 3, 8)) {
                            TextButton({ count = n }) { Text(if (count == n) "● $n 张" else "$n 张") }
                        }
                        TextButton({ cards = initial; generation++ }) { Text("重置") }
                    }
                    Text((if (vertical) "横滑浏览，向上抽卡" else "滚轮浏览，向右抽卡") + " · 单击抽取 · 长按打卡",
                        color = Color(0xff426459))
                    key(generation) {
                        CheckInPool(cards.take(count + 1), vertical, { item ->
                            cards = cards.map { if (it.id == item.id) sampleConfirm(it) else it }
                        }, if (vertical) Modifier.size(410.dp, 654.dp) else Modifier.size(736.dp, 490.dp))
                    }
                }
            }
        }
    }
}
