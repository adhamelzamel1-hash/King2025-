package com.adham.iptv.data

import android.content.Context

object MovieGenres {

    @Volatile
    private var map: Map<Int, String>? = null

    private fun load(context: Context): Map<Int, String> {
        map?.let { return it }
        synchronized(this) {
            map?.let { return it }
            val loaded = runCatching {
                val out = HashMap<Int, String>(100_000)
                context.assets.open("movie_genres.tsv").bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val tab = line.indexOf('\t')
                        if (tab <= 0) continue
                        val id = line.substring(0, tab).toIntOrNull() ?: continue
                        out[id] = line.substring(tab + 1)
                    }
                }
                out
            }.getOrDefault(emptyMap())
            map = loaded
            return loaded
        }
    }

    fun merge(context: Context, items: List<Media>): List<Media> {
        val genres = load(context)
        if (genres.isEmpty()) return items
        return items.map { m ->
            if (m.genre.isEmpty()) genres[m.id]?.let { m.copy(genre = it) } ?: m else m
        }
    }
}
