package dev.trellis.feature.plan.tree

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection

/**
 * 新计划模块的本地 SQLite 连接与建表。
 *
 * 数据库是独立文件（默认 plans/plan-tree.db），和旧学习计划的 plans/plan.db 完全隔离；
 * 旧数据直接丢弃，因此这里没有迁移，只有幂等建表。
 */
internal class TreePlanDatabase private constructor(val connection: Connection) : AutoCloseable {

    companion object {
        fun open(path: Path): TreePlanDatabase {
            Files.createDirectories(path.toAbsolutePath().parent)
            val db = TreePlanDatabase(PlanTreeSqlite.open(path.toAbsolutePath().toString()))
            db.applySchema()
            return db
        }

        fun inMemory(): TreePlanDatabase {
            val db = TreePlanDatabase(PlanTreeSqlite.openInMemory())
            db.applySchema()
            return db
        }
    }

    private fun applySchema() {
        connection.createStatement().use { s ->
            s.execute("PRAGMA foreign_keys = ON")
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_tree_meta (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    goal TEXT NOT NULL DEFAULT '',
                    created_at INTEGER NOT NULL,
                    archived_at INTEGER
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_theme (
                    id TEXT PRIMARY KEY,
                    plan_id TEXT NOT NULL REFERENCES plan(id) ON DELETE CASCADE,
                    parent_id TEXT REFERENCES plan_theme(id) ON DELETE CASCADE,
                    title TEXT NOT NULL,
                    sort_order INTEGER NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_action (
                    id TEXT PRIMARY KEY,
                    plan_id TEXT NOT NULL REFERENCES plan(id) ON DELETE CASCADE,
                    theme_id TEXT REFERENCES plan_theme(id) ON DELETE CASCADE,
                    title TEXT NOT NULL,
                    done INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    done_at INTEGER,
                    sort_order INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_milestone (
                    id TEXT PRIMARY KEY,
                    plan_id TEXT NOT NULL REFERENCES plan(id) ON DELETE CASCADE,
                    target_kind TEXT,
                    target_id TEXT,
                    title TEXT NOT NULL,
                    done INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    done_at INTEGER,
                    sort_order INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_work_log (
                    id TEXT PRIMARY KEY,
                    plan_id TEXT NOT NULL REFERENCES plan(id) ON DELETE CASCADE,
                    target_kind TEXT,
                    target_id TEXT,
                    minutes INTEGER NOT NULL,
                    logged_at INTEGER NOT NULL,
                    source TEXT NOT NULL,
                    note TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent(),
            )
            s.execute(
                """
                CREATE TABLE IF NOT EXISTS plan_check_in (
                    id TEXT PRIMARY KEY,
                    plan_id TEXT NOT NULL REFERENCES plan(id) ON DELETE CASCADE,
                    node_kind TEXT NOT NULL,
                    node_id TEXT NOT NULL,
                    day INTEGER NOT NULL,
                    source TEXT NOT NULL,
                    note TEXT NOT NULL DEFAULT '',
                    created_at INTEGER NOT NULL,
                    UNIQUE(plan_id, node_kind, node_id, day)
                )
                """.trimIndent(),
            )
            s.execute("CREATE INDEX IF NOT EXISTS idx_theme_plan_parent ON plan_theme(plan_id, parent_id, sort_order)")
            s.execute("CREATE INDEX IF NOT EXISTS idx_action_plan_theme ON plan_action(plan_id, theme_id, sort_order)")
            s.execute("CREATE INDEX IF NOT EXISTS idx_action_done ON plan_action(plan_id, done)")
            s.execute("CREATE INDEX IF NOT EXISTS idx_milestone_plan ON plan_milestone(plan_id, sort_order)")
            s.execute("CREATE INDEX IF NOT EXISTS idx_work_log_plan ON plan_work_log(plan_id, logged_at)")
            s.execute("CREATE INDEX IF NOT EXISTS idx_check_in_plan_day ON plan_check_in(plan_id, day)")
            s.execute("INSERT OR IGNORE INTO plan_tree_meta(key, value) VALUES ('schema_version', '1')")
            s.execute("UPDATE plan_tree_meta SET value = '2' WHERE key = 'schema_version' AND value = '1'")
        }
    }

    override fun close() {
        connection.close()
    }
}
