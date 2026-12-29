package dev.trellis.app.checkin

import dev.trellis.app.desktop.AppRuntime
import dev.trellis.domain.checkin.CheckInCommand.*
import dev.trellis.sync.*
import dev.trellis.sync.server.SyncServer
import dev.trellis.sync.server.SyncServerConfig
import dev.trellis.user.HttpUserClient
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.test.*

class CheckInSyncTest {
    private val root = Files.createTempDirectory("checkin-sync").toFile()
    private val remote = root.resolve("remote")
    private val day = "2026-12-27"
    private val folder = SyncConfig(true, SyncConfig.TRANSPORT_FOLDER, remote.absolutePath)
    private val enabled = folder.copy(domains = folder.domains + SyncConfig.DOMAIN_CHECK_INS)

    @AfterTest fun cleanup() { root.deleteRecursively() }

    private suspend fun host(name: String): AppRuntime {
        val app = AppRuntime.create(root.resolve(name), planTreeEnabled = true)
        app.clock.setSimulatedDate(LocalDate.parse(day))
        app.checkIns.refresh()
        return app
    }

    @Test fun folderRoundTrip() = runBlocking { roundTrip(enabled, null) }

    @Test fun httpRoundTrip() = runBlocking {
        val server = SyncServer(SyncServerConfig(root = remote, port = 0, token = "gateway")).start()
        try {
            val url = "http://127.0.0.1:${server.port}"
            val user = HttpUserClient(url, "gateway").register("alice", "password123", "Alice")
            roundTrip(enabled.copy(transport = SyncConfig.TRANSPORT_HTTP, baseUrl = url, token = "gateway"), user.token)
        } finally { server.stop() }
    }

    private suspend fun roundTrip(config: SyncConfig, token: String?) {
        val a = host("a")
        val b = host("b")
        try {
            fun sync(app: AppRuntime) = TrellisSyncService(app.home, config, bearerToken = token, checkIns = app.checkIns.syncDomain)
            val x = a.checkIns
            val y = b.checkIns
            assertTrue(x.save(null, Create("读书", day), day))
            assertEquals(1, sync(a).sync().pushed)
            assertEquals(1, sync(b).sync().pulled)
            assertTrue(x.save(x.active.single(), Confirm(day), day))
            assertTrue(y.save(y.active.single(), Confirm(day), day))
            assertTrue(sync(a).sync().ok)
            assertTrue(sync(b).sync().ok)
            assertTrue(sync(a).sync().ok)
            assertEquals(1, x.active.single().total)
            val observed = x.active.single().today.confirmationIds
            assertEquals(2, observed.size)
            assertTrue(x.save(x.active.single(), Undo(day, observed), day))
            assertTrue(y.save(y.active.single(), Undo(day, observed), day))
            assertTrue(y.save(y.active.single(), Confirm(day), day))
            assertTrue(sync(b).sync().ok)
            assertTrue(sync(a).sync().ok)
            assertTrue(sync(b).sync().ok)
            assertEquals(1, x.active.single().total)
            assertEquals(x.active, y.active)
            assertEquals(SyncReport(), sync(a).sync())
            assertEquals(SyncReport(), sync(b).sync())
        } finally { a.shutdown(); b.shutdown() }
    }

    @Test fun optInAndRecovery() = runBlocking {
        val a = host("local")
        try {
            val m = a.checkIns
            assertTrue(m.save(null, Create("晨跑", day), day))
            assertTrue(TrellisSyncService(a.home, folder, checkIns = m.syncDomain).sync().ok)
            assertFalse(remote.resolve("heads/check-ins").exists())
            assertFailsWith<IllegalArgumentException> { TrellisSyncService(a.home, enabled) }
            a.applySyncConfig(true, remotePath = remote.absolutePath, includeCheckIns = true)
            assertTrue(a.syncNow()!!.ok)
            assertEquals(enabled.domains, SyncConfigStore.load(a.home).domains)
            a.applySyncConfig(false)
            assertEquals(enabled.domains, SyncConfigStore.load(a.home).domains)
            a.applySyncConfig(false, includeCheckIns = false)
            assertEquals(folder.domains, SyncConfigStore.load(a.home).domains)
        } finally { a.shutdown() }
    }

    @Test fun retryAndQuarantine() = runBlocking {
        val a = host("one")
        val b = host("two")
        try {
            val store = SyncStore(a.home)
            val transport = FolderTransport(remote)
            var fail = true
            val flaky = object : SyncTransport by transport {
                override suspend fun put(path: String, bytes: ByteArray) {
                    if (fail && path.startsWith("heads/")) error("offline")
                    transport.put(path, bytes)
                }
            }
            val engine = SyncEngine(flaky, store, HlcClock(store.deviceId()), listOf(a.checkIns.syncDomain))
            assertTrue(a.checkIns.save(null, Create("散步", day), day))
            assertFalse(engine.sync().ok)
            fail = false
            assertEquals(1, engine.sync().pushed)
            val id = a.checkIns.syncDomain.scanLocal().keys.single()
            val bad = UUID.randomUUID().toString()
            val bytes = "{}".toByteArray()
            val sha = sha256Hex(bytes)
            transport.put("blobs/check-ins/$sha", bytes)
            val path = "heads/check-ins/peer.json"
            suspend fun inject(key: String, deleted: Boolean) {
                transport.put(path, encodeDeviceHeads(DeviceHeads(deviceId = "peer", objects =
                    mapOf(key to ObjectHead(Hlc(10, 0, "peer"), sha, 2, deleted)))))
            }
            inject(bad, false)
            val client = TrellisSyncService(b.home, enabled, checkIns = b.checkIns.syncDomain)
            val report = client.sync()
            assertEquals(1, report.pulled)
            assertEquals(1, report.conflicts)
            assertEquals("散步", b.checkIns.active.single().settings.name)
            inject(id, true)
            assertFalse(client.sync().ok)
            inject(id, false)
            assertFalse(client.sync().ok)
            assertEquals(a.checkIns.active, b.checkIns.active)
            remote.resolve(path).delete()
            assertEquals(SyncReport(), client.sync())
            b.checkIns.close()
            b.home.resolve("check-ins").deleteRecursively()
            assertEquals(1, client.sync().pulled)
            assertEquals(a.checkIns.active, b.checkIns.active)
        } finally { a.shutdown(); b.shutdown() }
    }
}
