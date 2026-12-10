package com.nexusai.adaptive

import java.sql.Connection
import java.sql.ResultSet

class JdbcAdaptiveDb(private val connection: Connection) : AdaptiveDb {
    private class Row(private val rs: ResultSet) : AdaptiveRow {
        override fun string(index: Int): String = rs.getString(index + 1) ?: ""
        override fun stringOrNull(index: Int): String? = rs.getString(index + 1)
        override fun long(index: Int): Long = rs.getLong(index + 1)
        override fun int(index: Int): Int = rs.getInt(index + 1)
        override fun double(index: Int): Double = rs.getDouble(index + 1)
    }

    override fun <T> query(sql: String, args: List<Any?>, mapper: (AdaptiveRow) -> T): List<T> =
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.executeQuery().use { rs ->
                buildList { while (rs.next()) add(mapper(Row(rs))) }
            }
        }

    override fun execute(sql: String, args: List<Any?>): Int =
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.executeUpdate()
        }

    override fun <T> transaction(block: () -> T): T {
        val old = connection.autoCommit
        connection.autoCommit = false
        return try {
            block().also { connection.commit() }
        } catch (t: Throwable) {
            connection.rollback()
            throw t
        } finally {
            connection.autoCommit = old
        }
    }
}
