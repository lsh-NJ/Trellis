package dev.trellis.feature.checkin

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class Stored(val event: Event, val wire: String = Json.encodeToString(event)) {
    init {
        require(wire.toByteArray().size <= 65536)
        event.validate()
    }

    companion object {
        fun decode(id: String, wire: String): Stored {
            require(wire.toByteArray().size <= 65536)
            return Stored(Json.decodeFromString<Event>(wire), wire).also { require(it.event.id == id) }
        }
    }
}

internal class CheckInDatabase(private val db: Connection) : AutoCloseable {
    val actor: String

    init {
        val version = db.createStatement().use { s ->
            s.executeQuery("PRAGMA user_version").use { r -> check(r.next()); r.getInt(1) }
        }
        check(version in 0..1) { "不支持的打卡数据库版本 $version" }
        if (version == 0) transaction {
            db.createStatement().use { s ->
                // 全部幂等：Android 上 SQLDroid 的 Statement.execute 会把 PRAGMA 开头当查询走
                // rawQuery，游标不读就写不进版本号——于是可能出现「表已经建好，但
                // user_version 还是 0」的库。再打开时不能直接 CREATE TABLE 撞 already exists。
                s.execute("CREATE TABLE IF NOT EXISTS checkin_meta(key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
                s.execute("""CREATE TABLE IF NOT EXISTS checkin_event(
                    event_id TEXT PRIMARY KEY NOT NULL, card_id TEXT NOT NULL,
                    logical_seq INTEGER NOT NULL, actor_id TEXT NOT NULL, kind TEXT NOT NULL,
                    business_date TEXT NOT NULL, occurred_ms INTEGER NOT NULL, wire_json TEXT NOT NULL)""")
                s.execute("CREATE INDEX IF NOT EXISTS checkin_by_card ON checkin_event(card_id,logical_seq,actor_id,event_id)")
                s.execute("INSERT OR IGNORE INTO checkin_meta VALUES('actor','" + UUID.randomUUID() + "')")
                // 写版本号必须走 executeUpdate（SQLDroid 会直接 execSQL）；execute 只会拿到一个没推进的游标。
                s.executeUpdate("PRAGMA user_version=1")
            }
        }
        actor = db.createStatement().use { s ->
            s.executeQuery("SELECT value FROM checkin_meta WHERE key='actor'").use { r ->
                check(r.next())
                r.getString(1)
            }
        }
    }

    fun read() = db.createStatement().use { s ->
        s.executeQuery("SELECT event_id,wire_json FROM checkin_event").use { r ->
            buildList { while (r.next()) add(Stored.decode(r.getString(1), r.getString(2))) }
        }
    }

    private fun transaction(block: () -> Unit) {
        db.autoCommit = false
        try {
            block()
            db.commit()
        } catch (failure: Throwable) {
            db.rollback()
            throw failure
        } finally {
            db.autoCommit = true
        }
    }

    fun append(batch: List<Stored>) = transaction {
        db.prepareStatement("INSERT INTO checkin_event VALUES(?,?,?,?,?,?,?,?)").use { p ->
            for ((e, wire) in batch) {
                p.setString(1, e.id)
                p.setString(2, e.card)
                p.setLong(3, e.seq)
                p.setString(4, e.actor)
                p.setString(5, e.request.command.javaClass.simpleName)
                p.setString(6, e.request.expectedDate)
                p.setLong(7, e.occurredMs)
                p.setString(8, wire)
                p.executeUpdate()
            }
        }
    }

    override fun close() = db.close()
}

internal fun connect(path: Path): Connection {
    Files.createDirectories(path.toAbsolutePath().parent)
    val android = System.getProperty("java.vm.name", "").orEmpty().contains("Dalvik", ignoreCase = true) ||
        System.getProperty("java.vm.vendor", "").orEmpty().contains("Android", ignoreCase = true)
    Class.forName(if (android) "org.sqldroid.SQLDroidDriver" else "org.sqlite.JDBC")
    return DriverManager.getConnection((if (android) "jdbc:sqldroid:" else "jdbc:sqlite:") + path.toAbsolutePath())
}
