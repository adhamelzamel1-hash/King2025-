package com.adham.iptv.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class FavoritesDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "favorites.db", null, 1) {

    companion object {
        fun key(media: Media) = "${media.kind.name}:${media.id}"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE favorites(
                key TEXT PRIMARY KEY,
                media_id INTEGER NOT NULL,
                kind TEXT NOT NULL,
                name TEXT NOT NULL,
                image TEXT NOT NULL DEFAULT '',
                ext TEXT NOT NULL DEFAULT '',
                category_id TEXT NOT NULL DEFAULT '',
                rating TEXT NOT NULL DEFAULT '',
                plot TEXT NOT NULL DEFAULT '',
                created INTEGER NOT NULL
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun map(c: Cursor): Media = Media(
        id = c.getInt(c.getColumnIndexOrThrow("media_id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        image = c.getString(c.getColumnIndexOrThrow("image")),
        categoryId = c.getString(c.getColumnIndexOrThrow("category_id")),
        ext = c.getString(c.getColumnIndexOrThrow("ext")),
        kind = runCatching { Kind.valueOf(c.getString(c.getColumnIndexOrThrow("kind"))) }
            .getOrDefault(Kind.MOVIE),
        rating = c.getString(c.getColumnIndexOrThrow("rating")),
        plot = c.getString(c.getColumnIndexOrThrow("plot"))
    )

    fun all(): List<Media> =
        readableDatabase.rawQuery("SELECT * FROM favorites ORDER BY created DESC", null).use { c ->
            val out = ArrayList<Media>(c.count)
            while (c.moveToNext()) out.add(map(c))
            out
        }

    fun allKeys(): Set<String> =
        readableDatabase.rawQuery("SELECT key FROM favorites", null).use { c ->
            val out = HashSet<String>(c.count)
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }

    fun isFavorite(key: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM favorites WHERE key=?", arrayOf(key)).use {
            it.moveToFirst()
        }

    fun toggle(media: Media): Boolean {
        val key = key(media)
        if (isFavorite(key)) {
            writableDatabase.delete("favorites", "key=?", arrayOf(key))
            return false
        }
        val values = ContentValues().apply {
            put("key", key)
            put("media_id", media.id)
            put("kind", media.kind.name)
            put("name", media.name)
            put("image", media.image)
            put("ext", media.ext)
            put("category_id", media.categoryId)
            put("rating", media.rating)
            put("plot", media.plot)
            put("created", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        return true
    }
}
