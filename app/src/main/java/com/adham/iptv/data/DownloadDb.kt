package com.adham.iptv.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

object DState {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
}

data class DownloadTask(
    val id: Long,
    val key: String,
    val title: String,
    val url: String,
    val ext: String,
    val image: String,
    val kind: String,
    val total: Long,
    val done: Long,
    val state: String,
    val error: String,
    val path: String,
    val createdAt: Long
)

class DownloadDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "downloads.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE downloads(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                key TEXT UNIQUE NOT NULL,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                ext TEXT NOT NULL,
                image TEXT NOT NULL DEFAULT '',
                kind TEXT NOT NULL,
                total INTEGER NOT NULL DEFAULT 0,
                done INTEGER NOT NULL DEFAULT 0,
                state TEXT NOT NULL,
                error TEXT NOT NULL DEFAULT '',
                path TEXT NOT NULL,
                created INTEGER NOT NULL
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun map(c: Cursor): DownloadTask = DownloadTask(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        key = c.getString(c.getColumnIndexOrThrow("key")),
        title = c.getString(c.getColumnIndexOrThrow("title")),
        url = c.getString(c.getColumnIndexOrThrow("url")),
        ext = c.getString(c.getColumnIndexOrThrow("ext")),
        image = c.getString(c.getColumnIndexOrThrow("image")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        total = c.getLong(c.getColumnIndexOrThrow("total")),
        done = c.getLong(c.getColumnIndexOrThrow("done")),
        state = c.getString(c.getColumnIndexOrThrow("state")),
        error = c.getString(c.getColumnIndexOrThrow("error")),
        path = c.getString(c.getColumnIndexOrThrow("path")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created"))
    )

    fun get(id: Long): DownloadTask? =
        readableDatabase.rawQuery("SELECT * FROM downloads WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) map(it) else null
        }

    fun findByKey(key: String): DownloadTask? =
        readableDatabase.rawQuery("SELECT * FROM downloads WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) map(it) else null
        }

    fun all(): List<DownloadTask> =
        readableDatabase.rawQuery("SELECT * FROM downloads ORDER BY created DESC", null).use { c ->
            val out = ArrayList<DownloadTask>(c.count)
            while (c.moveToNext()) out.add(map(c))
            out
        }

    fun queued(): List<DownloadTask> =
        readableDatabase.rawQuery(
            "SELECT * FROM downloads WHERE state=? ORDER BY created ASC",
            arrayOf(DState.QUEUED)
        ).use { c ->
            val out = ArrayList<DownloadTask>(c.count)
            while (c.moveToNext()) out.add(map(c))
            out
        }

    fun pending(): List<DownloadTask> =
        readableDatabase.rawQuery(
            "SELECT * FROM downloads WHERE state IN (?,?) ORDER BY created ASC",
            arrayOf(DState.QUEUED, DState.DOWNLOADING)
        ).use { c ->
            val out = ArrayList<DownloadTask>(c.count)
            while (c.moveToNext()) out.add(map(c))
            out
        }

    fun insert(
        key: String,
        title: String,
        url: String,
        ext: String,
        image: String,
        kind: String,
        path: String
    ): Long {
        val values = ContentValues().apply {
            put("key", key)
            put("title", title)
            put("url", url)
            put("ext", ext)
            put("image", image)
            put("kind", kind)
            put("total", 0)
            put("done", 0)
            put("state", DState.QUEUED)
            put("error", "")
            put("path", path)
            put("created", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("downloads", null, values)
    }

    fun updateProgress(id: Long, done: Long, total: Long) {
        val values = ContentValues().apply {
            put("done", done)
            put("total", total)
            put("error", "")
        }
        writableDatabase.update("downloads", values, "id=?", arrayOf(id.toString()))
    }

    fun setState(id: Long, state: String, error: String) {
        val values = ContentValues().apply {
            put("state", state)
            put("error", error)
        }
        writableDatabase.update("downloads", values, "id=?", arrayOf(id.toString()))
    }

    fun state(id: Long): String =
        readableDatabase.rawQuery("SELECT state FROM downloads WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) it.getString(0) else ""
        }

    fun delete(id: Long) {
        writableDatabase.delete("downloads", "id=?", arrayOf(id.toString()))
    }

    fun pauseAll() {
        val values = ContentValues().apply { put("state", DState.PAUSED) }
        writableDatabase.update(
            "downloads", values, "state IN (?,?)",
            arrayOf(DState.QUEUED, DState.DOWNLOADING)
        )
    }

    fun requeueInterrupted() {
        val values = ContentValues().apply { put("state", DState.QUEUED) }
        writableDatabase.update("downloads", values, "state=?", arrayOf(DState.DOWNLOADING))
    }
}
