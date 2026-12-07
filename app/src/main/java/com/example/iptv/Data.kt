package com.example.iptv

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class Kind { LIVE, MOVIE, SERIES }
data class Creds(val server: String, val user: String, val pass: String)
data class Media(
    val id: String, val name: String, val cat: String, val img: String?, val kind: Kind,
    val url: String = "", val rating: String? = null, val plot: String? = null
)
data class Episode(val title: String, val season: Int, val num: Int, val url: String, val img: String?)
data class Prog(val title: String, val start: Long, val end: Long)
data class PlayItem(val title: String, val url: String, val live: Boolean, val retryTs: Boolean)

object Repo {
    private var m3uCache: Pair<String, List<Media>>? = null

    /** Blank username = server field is a full M3U link. Otherwise Xtream Codes API. */
    fun fetch(c: Creds, kind: Kind): List<Media> =
        if (c.user.isBlank()) m3u(c.server).filter { it.kind == kind } else xtream(c, kind)

    private fun norm(s: String) = if (s.startsWith("http", true)) s else "http://$s"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun base(c: Creds) = norm(c.server).trimEnd('/')
    private fun api(c: Creds) = "${base(c)}/player_api.php?username=${enc(c.user)}&password=${enc(c.pass)}"

    fun get(url: String): String {
        val c = try { URL(url).openConnection() as HttpURLConnection }
        catch (e: java.net.MalformedURLException) { throw IOException("That doesn\u2019t look like a valid address.") }
        c.connectTimeout = 15000
        c.readTimeout = 90000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) StreamerIPTV")
        try {
            val code = try { c.responseCode }
            catch (e: java.net.UnknownHostException) { throw IOException("Can\u2019t reach the server. Check the address and your internet connection.") }
            catch (e: java.net.ConnectException) { throw IOException("Can\u2019t reach the server. Check the address and your internet connection.") }
            catch (e: java.net.SocketTimeoutException) { throw IOException("The server took too long to respond. Try again.") }
            if (code == 401 || code == 403) throw IOException("Username or password is incorrect.")
            if (code !in 200..299) throw IOException("The server returned an error ($code).")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun list(url: String): JSONArray {
        val t = get(url).trim()
        if (!t.startsWith("[")) throw IOException("Login failed, or this section isn't available on your server.")
        return JSONArray(t)
    }

    private fun str(o: JSONObject, k: String): String? = o.optString(k).ifBlank { null }
    private fun rate(o: JSONObject): String? =
        str(o, "rating")?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0.0 }

    private fun xtream(c: Creds, kind: Kind): List<Media> {
        val b = base(c); val api = api(c)
        val (ca, la) = when (kind) {
            Kind.LIVE -> "get_live_categories" to "get_live_streams"
            Kind.MOVIE -> "get_vod_categories" to "get_vod_streams"
            Kind.SERIES -> "get_series_categories" to "get_series"
        }
        val cats = HashMap<String, String>()
        list("$api&action=$ca").let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { cats[it.optString("category_id")] = it.optString("category_name") }
        }
        val s = list("$api&action=$la")
        return List(s.length()) { i ->
            val o = s.getJSONObject(i)
            val cat = cats[o.optString("category_id")] ?: "Other"
            when (kind) {
                Kind.LIVE -> {
                    val id = o.optString("stream_id")
                    Media("x$id", o.optString("name"), cat, str(o, "stream_icon"), kind, "$b/live/${c.user}/${c.pass}/$id.m3u8")
                }
                Kind.MOVIE -> {
                    val id = o.optString("stream_id")
                    val ext = str(o, "container_extension") ?: "mp4"
                    Media("m$id", o.optString("name"), cat, str(o, "stream_icon"), kind, "$b/movie/${c.user}/${c.pass}/$id.$ext", rate(o))
                }
                Kind.SERIES -> {
                    val id = o.optString("series_id")
                    Media("s$id", o.optString("name"), cat, str(o, "cover"), kind, "", rate(o), str(o, "plot"))
                }
            }
        }
    }

    fun clearCache() { m3uCache = null }

    fun verify(c: Creds) {
        if (c.user.isBlank()) { m3u(c.server); return }
        val t = get(api(c)).trim()
        val u = if (t.startsWith("{")) JSONObject(t).optJSONObject("user_info") else null
        if (u == null) throw IOException("Login failed. Check the server address.")
        if (u.optInt("auth", 0) != 1) throw IOException("Username or password is incorrect.")
        if (u.optString("status").equals("Expired", true)) throw IOException("Your subscription has expired.")
    }

    private fun dec(s: String): String =
        try { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT)).ifBlank { s } } catch (e: Exception) { s }

    /** Now / next programmes for a live channel (Xtream short EPG). */
    fun epg(c: Creds, streamId: String): List<Prog> {
        if (c.user.isBlank()) return emptyList()
        val t = get("${api(c)}&action=get_short_epg&stream_id=$streamId&limit=3").trim()
        if (!t.startsWith("{")) return emptyList()
        val a = JSONObject(t).optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<Prog>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val st = o.optString("start_timestamp").toLongOrNull() ?: continue
            val en = o.optString("stop_timestamp").toLongOrNull() ?: continue
            out.add(Prog(dec(o.optString("title")), st * 1000, en * 1000))
        }
        return out.sortedBy { it.start }
    }

    /** Current temperature (C) and weather code for Stockholm, or null if unavailable. */
    fun weather(): Pair<Double, Int>? = try {
        val o = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=59.3293&longitude=18.0686&current=temperature_2m,weather_code")).getJSONObject("current")
        o.getDouble("temperature_2m") to o.getInt("weather_code")
    } catch (e: Exception) { null }

    fun episodes(c: Creds, seriesId: String): List<Episode> {
        val t = get("${api(c)}&action=get_series_info&series_id=$seriesId").trim()
        if (!t.startsWith("{")) throw IOException("Couldn't load episodes.")
        val eps = JSONObject(t).optJSONObject("episodes") ?: return emptyList()
        val out = ArrayList<Episode>()
        eps.keys().forEach { k ->
            val a = eps.optJSONArray(k) ?: return@forEach
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val id = o.optString("id")
                val ext = str(o, "container_extension") ?: "mp4"
                out.add(
                    Episode(
                        str(o, "title") ?: "Episode ${i + 1}",
                        o.optString("season").toIntOrNull() ?: k.toIntOrNull() ?: 1,
                        o.optString("episode_num").toIntOrNull() ?: (i + 1),
                        "${base(c)}/series/${c.user}/${c.pass}/$id.$ext",
                        o.optJSONObject("info")?.let { str(it, "movie_image") }
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.season }, { it.num }))
    }

    private fun attr(l: String, k: String) =
        Regex("$k=\"([^\"]*)\"").find(l)?.groupValues?.get(1)?.ifBlank { null }

    private fun m3u(src: String): List<Media> {
        m3uCache?.let { if (it.first == src) return it.second }
        val out = ArrayList<Media>()
        var name = ""; var grp = "Other"; var logo: String? = null
        get(norm(src)).lineSequence().map { it.trim() }.forEach { l ->
            when {
                l.startsWith("#EXTINF") -> {
                    name = l.substringAfterLast(",").trim()
                    grp = attr(l, "group-title") ?: "Other"
                    logo = attr(l, "tvg-logo")
                }
                l.isNotEmpty() && !l.startsWith("#") -> {
                    val k = when {
                        "/movie/" in l -> Kind.MOVIE
                        "/series/" in l -> Kind.SERIES
                        else -> Kind.LIVE
                    }
                    out.add(Media(l, name.ifBlank { l }, grp, logo, k, l))
                    name = ""
                }
            }
        }
        if (out.isEmpty()) throw IOException("No channels found in playlist.")
        m3uCache = src to out
        return out
    }
}
