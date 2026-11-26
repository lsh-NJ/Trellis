package dev.trellis.feature.plan.tree

import java.sql.Connection
import java.sql.DriverManager

/**
 * 计划模块自己的 JDBC 入口。
 *
 * 和 learning-process 采用同一套平台策略：桌面用 sqlite-jdbc，安卓用 SQLDroid；
 * 驱动由运行时提供，领域层不认识 JDBC。
 */
internal object PlanTreeSqlite {

    private val isAndroid: Boolean =
        System.getProperty("java.vm.vendor").orEmpty().contains("Android", ignoreCase = true) ||
            System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true)

    fun open(path: String): Connection {
        val url = if (isAndroid) {
            Class.forName("org.sqldroid.SQLDroidDriver")
            "jdbc:sqldroid:$path"
        } else {
            "jdbc:sqlite:$path"
        }
        return DriverManager.getConnection(url)
    }

    fun openInMemory(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:")
}
