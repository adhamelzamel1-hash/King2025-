package com.adham.iptv.data

import android.content.Context
import java.io.File

object CatalogCache {

    private const val TTL_MS = 24L * 60 * 60 * 1000

    // v2 adds the genre field; old files are ignored so they get rebuilt with it
    private fun file(context: Context, kind: Kind) = File(context.cacheDir, "catalog_v2_${kind.name}.tsv")

    fun isFresh(context: Context, kind: Kind): Boolean {
        val f = file(context, kind)
        return f.exists() && System.currentTimeMillis() - f.lastModified() < TTL_MS
    }

    fun read(context: Context, kind: Kind): List<Media>? {
        val f = file(context, kind)
        if (!f.exists()) return null
        return try {
            val out = ArrayList<Media>(20000)
            f.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val parts = line.split('\t').toMutableList()
                    while (parts.size < 8) parts.add("")
                    val id = parts[0].toIntOrNull() ?: continue
                    out.add(
                        Media(
                            id = id,
                            name = parts[4],
                            image = parts[5],
                            categoryId = parts[1],
                            ext = parts[2],
                            kind = kind,
                            rating = parts[3],
                            plot = parts[6],
                            genre = parts[7]
                        )
                    )
                }
            }
            if (out.isEmpty()) null else out
        } catch (_: Exception) {
            null
        }
    }

    fun write(context: Context, kind: Kind, items: List<Media>) {
        val target = file(context, kind)
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                for (m in items) {
                    writer.write(m.id.toString())
                    writer.write("\t")
                    writer.write(clean(m.categoryId))
                    writer.write("\t")
                    writer.write(clean(m.ext))
                    writer.write("\t")
                    writer.write(clean(m.rating))
                    writer.write("\t")
                    writer.write(clean(m.name))
                    writer.write("\t")
                    writer.write(clean(m.image))
                    writer.write("\t")
                    writer.write(clean(m.plot))
                    writer.write("\t")
                    writer.write(clean(m.genre))
                    writer.newLine()
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    fun clear(context: Context) {
        for (kind in Kind.values()) file(context, kind).delete()
    }

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
