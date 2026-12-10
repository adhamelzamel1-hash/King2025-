package com.adham.iptv.data

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class Kind { LIVE, MOVIE, SERIES }

data class Category(val id: String, val name: String)

data class Media(
    val id: Int,
    val name: String,
    val image: String,
    val categoryId: String,
    val ext: String,
    val kind: Kind,
    val rating: String = "",
    val plot: String = "",
    val genre: String = ""
) {
    fun genres(): List<String> =
        genre.split(',', '|', '/').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

data class Episode(
    val id: Int,
    val title: String,
    val season: Int,
    val number: Int,
    val ext: String,
    val image: String
)

data class Season(val number: Int, val episodes: List<Episode>)

data class AccountInfo(
    val username: String,
    val status: String,
    val expDate: String
)

class XtreamException(message: String) : Exception(message)

class Xtream(val baseUrl: String, val username: String, val password: String) {

    companion object {
        private const val UA = "IPTVBox/1.0"

        fun normalize(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return s
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            for (marker in listOf("/player_api.php", "/panel_api.php", "/get.php", "/xmltv.php")) {
                val i = s.indexOf(marker, ignoreCase = true)
                if (i > 0) {
                    s = s.substring(0, i)
                    break
                }
            }
            return s.trimEnd('/')
        }

        private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
    }

    private val queryUser = enc(username)
    private val queryPass = enc(password)
    private val pathUser = queryUser.replace("+", "%20")
    private val pathPass = queryPass.replace("+", "%20")

    private fun apiUrl(vararg params: Pair<String, String>): String {
        val sb = StringBuilder(baseUrl)
        sb.append("/player_api.php?username=").append(queryUser).append("&password=").append(queryPass)
        for ((k, v) in params) sb.append('&').append(k).append('=').append(enc(v))
        return sb.toString()
    }

    private fun request(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) throw XtreamException("السيرفر رجع خطأ HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: XtreamException) {
            throw e
        } catch (e: IOException) {
            throw XtreamException("تعذر الاتصال بالسيرفر: ${e.message ?: "خطأ في الشبكة"}")
        } finally {
            conn.disconnect()
        }
    }

    private fun str(o: JSONObject, key: String): String {
        val v = o.opt(key)
        return if (v == null || v == JSONObject.NULL) "" else v.toString()
    }

    fun login(): AccountInfo {
        val obj = JSONObject(request(apiUrl()))
        val user = obj.optJSONObject("user_info")
            ?: throw XtreamException("بيانات الدخول غير صحيحة")
        if (user.optInt("auth", 0) != 1) throw XtreamException("اسم المستخدم أو كلمة المرور غير صحيحة")
        val status = str(user, "status")
        if (status.isNotEmpty() && !status.equals("Active", true)) {
            throw XtreamException("الحساب غير مفعل: $status")
        }
        return AccountInfo(str(user, "username"), status, str(user, "exp_date"))
    }

    private fun list(action: String): JSONArray {
        val text = request(apiUrl("action" to action)).trim()
        if (!text.startsWith("[")) {
            val obj = runCatching { JSONObject(text) }.getOrNull()
            val msg = obj?.let { str(it, "message") }.orEmpty()
            throw XtreamException(msg.ifEmpty { "رد غير متوقع من السيرفر" })
        }
        return JSONArray(text)
    }

    fun categories(kind: Kind): List<Category> {
        val action = when (kind) {
            Kind.LIVE -> "get_live_categories"
            Kind.MOVIE -> "get_vod_categories"
            Kind.SERIES -> "get_series_categories"
        }
        val arr = list(action)
        val out = ArrayList<Category>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = str(o, "category_id")
            if (id.isEmpty()) continue
            out.add(Category(id, str(o, "category_name")))
        }
        return out
    }

    fun items(kind: Kind): List<Media> {
        val action = when (kind) {
            Kind.LIVE -> "get_live_streams"
            Kind.MOVIE -> "get_vod_streams"
            Kind.SERIES -> "get_series"
        }
        val conn = URL(apiUrl("action" to action)).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", UA)
            val code = conn.responseCode
            if (code !in 200..299) throw XtreamException("السيرفر رجع خطأ HTTP $code")
            JsonReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                    var message = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "message", "error" -> message = nextStr(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    throw XtreamException(message.ifEmpty { "رد غير متوقع من السيرفر" })
                }
                return parseItems(reader, kind)
            }
        } catch (e: XtreamException) {
            throw e
        } catch (e: IOException) {
            throw XtreamException("تعذر تحميل القائمة: ${e.message ?: "خطأ في الشبكة"}")
        } finally {
            conn.disconnect()
        }
    }

    private fun parseItems(reader: JsonReader, kind: Kind): List<Media> {
        val out = ArrayList<Media>()
        reader.beginArray()
        while (reader.hasNext()) {
            var id = 0
            var name = ""
            var image = ""
            var categoryId = ""
            var ext = ""
            var rating = ""
            var plot = ""
            var genre = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "stream_id", "series_id" -> id = nextInt(reader)
                    "name" -> name = nextStr(reader)
                    "stream_icon", "cover" -> image = nextStr(reader)
                    "category_id" -> categoryId = nextStr(reader)
                    "container_extension" -> ext = nextStr(reader)
                    "rating" -> rating = nextStr(reader)
                    "plot" -> plot = nextStr(reader)
                    "genre" -> genre = nextStr(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (id != 0) {
                out.add(
                    Media(
                        id = id,
                        name = name,
                        image = image,
                        categoryId = categoryId,
                        ext = if (kind == Kind.MOVIE) ext.ifEmpty { "mp4" } else "",
                        kind = kind,
                        rating = rating,
                        plot = plot,
                        genre = genre
                    )
                )
            }
        }
        reader.endArray()
        return out
    }

    private fun nextStr(reader: JsonReader): String = when (reader.peek()) {
        JsonToken.NULL -> {
            reader.nextNull()
            ""
        }

        JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
        JsonToken.BOOLEAN -> reader.nextBoolean().toString()
        else -> {
            reader.skipValue()
            ""
        }
    }

    private fun nextInt(reader: JsonReader): Int = when (reader.peek()) {
        JsonToken.NUMBER, JsonToken.STRING -> reader.nextString().toIntOrNull() ?: 0
        JsonToken.NULL -> {
            reader.nextNull()
            0
        }

        else -> {
            reader.skipValue()
            0
        }
    }

    fun vodDetails(vodId: Int): Pair<String, String> {
        val obj = JSONObject(request(apiUrl("action" to "get_vod_info", "vod_id" to vodId.toString())))
        val info = obj.optJSONObject("info") ?: JSONObject()
        val movie = obj.optJSONObject("movie_data") ?: JSONObject()
        val plot = str(info, "plot").ifEmpty { str(info, "description") }
        val ext = str(movie, "container_extension").ifEmpty { "mp4" }
        return plot to ext
    }

    fun seasons(seriesId: Int): List<Season> {
        val obj = JSONObject(request(apiUrl("action" to "get_series_info", "series_id" to seriesId.toString())))
        val eps = obj.optJSONObject("episodes") ?: return emptyList()
        val result = ArrayList<Season>()
        val keys = eps.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val seasonNum = key.toIntOrNull() ?: 0
            val arr = eps.optJSONArray(key) ?: continue
            val episodes = ArrayList<Episode>()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.optInt("id", 0)
                if (id == 0) continue
                val info = e.optJSONObject("info") ?: JSONObject()
                val number = e.optInt("episode_num", i + 1)
                episodes.add(
                    Episode(
                        id = id,
                        title = str(e, "title").ifEmpty { "الحلقة $number" },
                        season = e.optString("season", key).toIntOrNull() ?: seasonNum,
                        number = number,
                        ext = str(e, "container_extension").ifEmpty { "mp4" },
                        image = str(info, "movie_image")
                    )
                )
            }
            episodes.sortBy { it.number }
            result.add(Season(seasonNum, episodes))
        }
        result.sortBy { it.number }
        return result
    }

    fun liveUrl(id: Int, ext: String = "m3u8") = "$baseUrl/live/$pathUser/$pathPass/$id.$ext"

    fun movieUrl(id: Int, ext: String) = "$baseUrl/movie/$pathUser/$pathPass/$id.$ext"

    fun episodeUrl(id: Int, ext: String) = "$baseUrl/series/$pathUser/$pathPass/$id.$ext"

    fun episodeSize(id: Int, ext: String): Long = contentLength(episodeUrl(id, ext))

    fun movieSize(id: Int, ext: String): Long = contentLength(movieUrl(id, ext))

    private fun contentLength(urlStr: String): Long {
        var current = urlStr
        var redirects = 0
        while (true) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(current).openConnection() as HttpURLConnection
                conn.connectTimeout = 12000
                conn.readTimeout = 12000
                conn.requestMethod = "GET"
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Range", "bytes=0-0")
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrEmpty() || redirects++ > 5) return -1L
                    current = URL(URL(current), location).toString()
                    continue
                }
                if (code in 200..299) {
                    val range = conn.getHeaderField("Content-Range")
                    val total = range?.substringAfterLast('/')?.trim()?.toLongOrNull()
                    if (total != null && total > 0) return total
                    return conn.contentLengthLong
                }
                return -1L
            } catch (_: Exception) {
                return -1L
            } finally {
                conn?.disconnect()
            }
        }
    }
}
