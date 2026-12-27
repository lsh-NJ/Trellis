package dev.trellis.app.checkin

import androidx.compose.runtime.*
import dev.trellis.app.desktop.AppRuntime
import dev.trellis.domain.checkin.*
import dev.trellis.feature.checkin.SqliteCheckInService
import dev.trellis.feature.checkin.openSqliteCheckInService
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Owned by one app home. Open only when the user visits the check-in workspace. */
internal class CheckInRuntime(private val app: AppRuntime) {
    private val mutex = Mutex()
    private var db: SqliteCheckInService? = null
    var visible by mutableStateOf(false)
    var active by mutableStateOf<List<CheckInCard>>(emptyList())
        private set
    var archived by mutableStateOf<List<CheckInCard>>(emptyList())
        private set
    var stamp by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
        private set

    private suspend fun service(): SqliteCheckInService {
        db?.let { return it }
        return withContext(Dispatchers.IO) {
            openSqliteCheckInService(app.home.resolve("check-ins/check-in.db").toPath(),
                app.clock::today, app.clock::nowMs).also { db = it }
        }
    }

    private suspend fun readCards() {
        val day = app.clock.today().toString()
        val store = service()
        val current = store.cards()
        val closed = store.cards(archived = true)
        active = current
        archived = closed
        stamp = day
    }

    private suspend fun <T> guarded(block: suspend () -> T): T? = mutex.withLock {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "打卡数据读写失败，" + (e.message ?: "请稍后重试")
            null
        }
    }

    suspend fun refresh() = guarded { error = null; readCards() }

    suspend fun month(id: String, month: YearMonth) = guarded { service().month(id, month.toString()) }

    suspend fun save(card: CheckInCard?, cmd: CheckInCommand, expectedDate: String): Boolean {
        if (saving) return false
        saving = true
        try {
            return guarded {
                val request = CheckInRequest(UUID.randomUUID().toString(), card?.id ?: UUID.randomUUID().toString(),
                    cmd, expectedDate, card?.version)
                val result = service().submit(request)
                readCards()
                error = when (result) {
                    CheckInResult.SAVED, CheckInResult.ALREADY_CONFIRMED -> null
                    CheckInResult.STALE -> "日期或卡片状态已变化，请重新打开后再试"
                    CheckInResult.REJECTED -> "当前日期或状态不允许此操作，请检查后重试"
                    CheckInResult.STORAGE_ERROR -> "保存失败，请检查磁盘后重试"
                }
                error == null
            } ?: false
        } finally {
            saving = false
        }
    }

    suspend fun close() = mutex.withLock {
        withContext(Dispatchers.IO) { db?.close() }
        db = null
        stamp = ""
        visible = false
        active = emptyList()
        archived = emptyList()
        error = null
    }
}
