package com.nexusai.adaptive

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.nexusai.chat.ChatDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface AdaptiveRow {
    fun string(index: Int): String
    fun stringOrNull(index: Int): String?
    fun long(index: Int): Long
    fun int(index: Int): Int
    fun double(index: Int): Double
}

/** Small SQL seam used by the adaptive engines; Android and JVM tests share identical SQL behavior. */
interface AdaptiveDb {
    fun <T> query(sql: String, args: List<Any?> = emptyList(), mapper: (AdaptiveRow) -> T): List<T>
    fun execute(sql: String, args: List<Any?> = emptyList()): Int
    fun <T> transaction(block: () -> T): T
}

private class CursorRow(private val cursor: Cursor) : AdaptiveRow {
    override fun string(index: Int): String = cursor.getString(index) ?: ""
    override fun stringOrNull(index: Int): String? = if (cursor.isNull(index)) null else cursor.getString(index)
    override fun long(index: Int): Long = if (cursor.isNull(index)) 0L else cursor.getLong(index)
    override fun int(index: Int): Int = if (cursor.isNull(index)) 0 else cursor.getInt(index)
    override fun double(index: Int): Double = if (cursor.isNull(index)) 0.0 else cursor.getDouble(index)
}

class AndroidAdaptiveDb(private val chatDb: ChatDb) : AdaptiveDb {
    private val readable: SQLiteDatabase get() = chatDb.readable
    private val writable: SQLiteDatabase get() = chatDb.writable

    override fun <T> query(sql: String, args: List<Any?>, mapper: (AdaptiveRow) -> T): List<T> =
        readable.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(mapper(CursorRow(cursor)))
            }
        }

    override fun execute(sql: String, args: List<Any?>): Int {
        val statement = writable.compileStatement(sql)
        return try {
            args.forEachIndexed { index, value -> bind(statement, index + 1, value) }
            statement.executeUpdateDelete()
        } finally {
            statement.close()
        }
    }

    override fun <T> transaction(block: () -> T): T {
        writable.beginTransaction()
        return try {
            block().also { writable.setTransactionSuccessful() }
        } finally {
            writable.endTransaction()
        }
    }

    private fun bind(statement: android.database.sqlite.SQLiteStatement, index: Int, value: Any?) {
        when (value) {
            null -> statement.bindNull(index)
            is Int -> statement.bindLong(index, value.toLong())
            is Long -> statement.bindLong(index, value)
            is Double -> statement.bindDouble(index, value)
            is Float -> statement.bindDouble(index, value.toDouble())
            is Boolean -> statement.bindLong(index, if (value) 1L else 0L)
            else -> statement.bindString(index, value.toString())
        }
    }
}

suspend fun <T> adaptiveIo(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
