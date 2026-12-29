package dev.trellis.app.checkin

import dev.trellis.domain.checkin.*
import dev.trellis.feature.checkin.openSqliteCheckInService
import dev.trellis.sync.*
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.system.measureTimeMillis
import kotlin.test.*
import kotlinx.coroutines.runBlocking

/** TRELLIS_VOLUME=1 runs the full year. The in-memory transport isolates local CPU and heap costs. */
class CheckInVolumeTest {
    @Test fun yearOfEvents() = runBlocking {
        val count = if (System.getenv("TRELLIS_VOLUME") == "1") 100 else 2
        val root = Files.createTempDirectory("checkin-volume").toFile()
        val start = LocalDate.of(2025, 1, 1)
        val today = start.plusDays(365)
        fun open(name: String) = openSqliteCheckInService(root.resolve("$name.db").toPath(), { today }, { 1L })
        val objects = mutableMapOf<String, ByteArray>()
        val transport = object : SyncTransport {
            override suspend fun get(path: String) = objects[path]
            override suspend fun put(path: String, bytes: ByteArray) { objects[path] = bytes }
            override suspend fun list(prefix: String) = objects.filterKeys { it.startsWith(prefix) }
                .map { RemoteFile(it.key, it.value.size.toLong()) }
        }
        try {
            val seed = openSqliteCheckInService(root.resolve("seed.db").toPath(), { start }, { 1L }).use { db ->
                for (cmd in listOf(CheckInCommand.Create("阅读", start.toString()), CheckInCommand.Confirm(start.toString()))) {
                    assertEquals(CheckInResult.SAVED, db.submit(CheckInRequest(UUID.randomUUID().toString(), "seed-card", cmd, start.toString())))
                }
                db.exportEvents().entries.toList()
            }
            val store = SyncStore(root)
            val clock = HlcClock(store.deviceId())
            open("a").use { db ->
                val engine = SyncEngine(transport, store, clock, listOf(CheckInSyncDomain(db::exportEvents, db::importEvents, db::unresolvedEventIds)))
                repeat(count) { card ->
                    val batch = (-1..364).associate { i ->
                        val (old, bytes) = seed[if (i < 0) 0 else 1]
                        val id = UUID.randomUUID().toString()
                        id to bytes.decodeToString().replace(old, id).replace("seed-card", "card-$card")
                            .replace(start.toString(), start.plusDays(i.coerceAtLeast(0).toLong()).toString()).toByteArray()
                    }
                    assertEquals(366, db.importEvents(batch))
                }
                assertEquals(366 * count, engine.sync().pushed)
            }
            val cold = measureTimeMillis {
                open("a").use { db -> assertEquals(count, db.cards().count { it.total == 365 }) }
            }
            open("b").use { db ->
                val second = SyncStore(root.resolve("b"))
                val engine = SyncEngine(transport, second, HlcClock(second.deviceId()), listOf(CheckInSyncDomain(db::exportEvents, db::importEvents, db::unresolvedEventIds)))
                val replay = measureTimeMillis { assertEquals(366 * count, engine.sync().pulled) }
                assertEquals(count, db.cards().count { it.total == 365 })
                val write = measureTimeMillis {
                    val req = CheckInRequest(UUID.randomUUID().toString(), "card-0", CheckInCommand.Confirm(today.toString()), today.toString())
                    assertEquals(CheckInResult.SAVED, db.submit(req))
                }
                val incremental = measureTimeMillis { assertEquals(SyncReport(pushed = 1), engine.sync()) }
                val peak = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == java.lang.management.MemoryType.HEAP }
                    .sumOf { it.peakUsage.used } / 1048576
                println("CHECKIN_VOLUME count=$count coldMs=$cold replayMs=$replay writeMs=$write incrementalMs=$incremental heapPoolPeakSumMiB=$peak")
            }
        } finally { root.deleteRecursively() }
    }
}
