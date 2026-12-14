package com.example.iptv

import android.util.JsonReader
import android.util.JsonToken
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
    val url: String = "", val rating: String? = null, val plot: String? = null, val epgId: String? = null
)
data class Episode(val title: String, val season: Int, val num: Int, val url: String, val img: String?)
data class Prog(val title: String, val start: Long, val end: Long)
data class PlayItem(val title: String, val url: String, val live: Boolean, val retryTs: Boolean)

object Repo {
    private var m3uCache: Pair<String, List<Media>>? = null
    private val streamBases = HashMap<String, String>()

    /** Blank username = server field is a full M3U link. Otherwise Xtream Codes API. */
    fun fetch(c: Creds, kind: Kind): List<Media> =
        if (c.user.isBlank()) m3u(c.server).filter { it.kind == kind } else xtream(c, kind)

    fun clearCache() { m3uCache = null }

    private fun norm(s: String): String { val t = s.trim(); return if (t.startsWith("http", true)) t else "http://$t" }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun base(c: Creds) = norm(c.server).trimEnd('/')
    private fun api(c: Creds) = "${base(c)}/player_api.php?username=${enc(c.user)}&password=${enc(c.pass)}"
    /** Where streams are served from: the panel's own address if it reports one, else what was typed. */
    private fun streamBase(c: Creds) = streamBases[base(c)] ?: base(c)

    /** Opens a connection, follows http/https redirects, and turns failures into readable messages. */
    private fun open(url0: String, guideRedirectsOnly: Boolean = false): HttpURLConnection {
        var url = url0
        repeat(6) {
            val c = try { URL(url).openConnection() as HttpURLConnection }
            catch (e: java.net.MalformedURLException) { throw IOException("That doesn\u2019t look like a valid address.") }
            c.connectTimeout = 15000
            c.readTimeout = 90000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) StreamerIPTV")
            val code = try { c.responseCode }
            catch (e: java.net.UnknownHostException) { throw IOException("Can\u2019t reach the server. Check the address and your internet connection.") }
            catch (e: java.net.ConnectException) { throw IOException("Can\u2019t reach the server. Check the address and your internet connection.") }
            catch (e: java.net.SocketTimeoutException) { throw IOException("The server took too long to respond. Try again.") }
            catch (e: javax.net.ssl.SSLException) { throw IOException("Secure connection failed. Check the server address, or the date and time on this device.") }
            catch (e: IOException) { throw IOException("Couldn\u2019t reach the server (${e.javaClass.simpleName}).") }
            when {
                code in 301..308 && code != 304 -> {
                    val loc = c.getHeaderField("Location"); c.disconnect()
                    if (loc == null) throw IOException("The server redirected without an address.")
                    val from = URL(url)
                    val target = URL(from, loc)
                    if (guideRedirectsOnly &&
                        (!target.host.equals(from.host, ignoreCase = true) ||
                            target.userInfo != null ||
                            !(target.protocol == "https" || (target.protocol == "http" && from.protocol == "http")))) {
                        throw IOException("The guide redirected to an untrusted address.")
                    }
                    url = target.toString()
                }
                code == 401 || code == 403 -> { c.disconnect(); throw IOException("Username or password is incorrect.") }
                code !in 200..299 -> { c.disconnect(); throw IOException("The server returned an error ($code).") }
                else -> return c
            }
        }
        throw IOException("Too many redirects.")
    }

    fun get(url: String): String {
        val c = open(url)
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun list(url: String): JSONArray {
        val t = get(url).trim()
        if (!t.startsWith("[")) throw IOException("Login failed, or this section isn\u2019t available on your server.")
        return JSONArray(t)
    }

    private fun readStr(r: JsonReader): String = when (r.peek()) {
        JsonToken.NULL -> { r.nextNull(); "" }
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.BOOLEAN -> r.nextBoolean().toString()
        else -> { r.skipValue(); "" }
    }
    private fun String?.nz(): String? = this?.takeIf { it.isNotBlank() }
    private fun rate(s: String?): String? = s?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0.0 }

    /** Streams the (possibly huge) JSON list so it never has to fit in memory as one string. */
    private fun xtream(c: Creds, kind: Kind): List<Media> {
        val api = api(c); val sb = streamBase(c)
        val (ca, la) = when (kind) {
            Kind.LIVE -> "get_live_categories" to "get_live_streams"
            Kind.MOVIE -> "get_vod_categories" to "get_vod_streams"
            Kind.SERIES -> "get_series_categories" to "get_series"
        }
        val cats = HashMap<String, String>()
        list("$api&action=$ca").let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { cats[it.optString("category_id")] = it.optString("category_name") }
        }
        val out = ArrayList<Media>()
        val conn = open("$api&action=$la")
        try {
            JsonReader(conn.inputStream.bufferedReader()).use { r ->
                if (r.peek() != JsonToken.BEGIN_ARRAY) throw IOException("Login failed, or this section isn\u2019t available on your server.")
                r.beginArray()
                while (r.hasNext()) {
                    if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                    r.beginObject()
                    var sid = ""; var name = ""; var cid = ""; var icon = ""; var cover = ""; var ext = ""; var rating = ""; var plot = ""; var epgId = ""
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id", "series_id" -> sid = readStr(r)
                            "name" -> name = readStr(r)
                            "category_id" -> cid = readStr(r)
                            "stream_icon" -> icon = readStr(r)
                            "cover" -> cover = readStr(r)
                            "container_extension" -> ext = readStr(r)
                            "rating" -> rating = readStr(r)
                            "plot" -> plot = readStr(r)
                            "epg_channel_id" -> epgId = readStr(r)
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (sid.isBlank()) continue
                    val cat = cats[cid] ?: "Other"
                    out.add(
                        when (kind) {
                            Kind.LIVE -> Media("x$sid", name, cat, icon.nz(), kind, "$sb/live/${c.user}/${c.pass}/$sid.m3u8", null, null, epgId.nz())
                            Kind.MOVIE -> Media("m$sid", name, cat, icon.nz(), kind, "$sb/movie/${c.user}/${c.pass}/$sid.${ext.ifBlank { "mp4" }}", rate(rating))
                            Kind.SERIES -> Media("s$sid", name, cat, cover.nz(), kind, "", rate(rating), plot.nz())
                        }
                    )
                }
                r.endArray()
            }
        } finally { conn.disconnect() }
        return out
    }

    /** A provider's get.php?username=..&password=.. link is really an Xtream login: use the full API (guide, categories, movies, shows). */
    fun normalize(c: Creds): Creds {
        if (c.user.isNotBlank()) return c
        return try {
            val original = c.server.trim()
            if (original.contains("://") &&
                !original.startsWith("http://", ignoreCase = true) &&
                !original.startsWith("https://", ignoreCase = true)) return c
            val u = java.net.URI(norm(original))
            val scheme = u.scheme?.lowercase()
            if (scheme !in setOf("http", "https") || u.host == null || u.userInfo != null) return c
            val path = u.rawPath ?: return c
            if (!path.endsWith("/get.php", ignoreCase = true)) return c
            val q = (u.rawQuery ?: "").split("&").mapNotNull {
                val i = it.indexOf('=')
                if (i > 0) it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8") else null
            }.toMap()
            val user = q["username"]; val pass = q["password"]
            if (!user.isNullOrBlank() && pass != null) {
                val port = if (u.port > 0) ":${u.port}" else ""
                Creds("$scheme://${u.host}$port${path.substringBeforeLast('/')}", user, pass)
            } else c
        } catch (e: Exception) { c }
    }

    fun verify(c: Creds) {
        if (c.user.isBlank()) { m3u(c.server); return }
        val t = get(api(c)).trim()
        val o = if (t.startsWith("{")) JSONObject(t) else null
        val u = o?.optJSONObject("user_info") ?: throw IOException("Login failed. Check the server address.")
        if (u.optInt("auth", 0) != 1) throw IOException("Username or password is incorrect.")
        if (u.optString("status").equals("Expired", true)) throw IOException("Your subscription has expired.")
        o.optJSONObject("server_info")?.let { s ->
            val proto = s.optString("server_protocol").ifBlank { "http" }
            val host = s.optString("url").trim().ifBlank { null }
            val port = (if (proto == "https") s.optString("https_port") else s.optString("port")).trim()
            if (host != null) {
                val default = port.isBlank() || (proto == "https" && port == "443") || (proto == "http" && port == "80")
                val candidate = "$proto://$host" + if (default) "" else ":$port"
                val configured = URL(base(c))
                val reported = runCatching { URL(candidate) }.getOrNull()
                // Stream URLs include credentials. Don't send them to a different host or downgrade HTTPS.
                if (reported != null &&
                    reported.host.equals(configured.host, ignoreCase = true) &&
                    (configured.path.isEmpty() || configured.path == "/") &&
                    reported.userInfo == null && reported.query == null && reported.ref == null &&
                    (reported.path.isEmpty() || reported.path == "/") &&
                    (reported.protocol == "https" || (reported.protocol == "http" && configured.protocol == "http"))
                ) {
                    streamBases[base(c)] = candidate.trimEnd('/')
                }
            }
        }
    }

    private fun dec(s: String): String = try {
        val d = String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8)
        if (d.isBlank() || d.any { it == '\uFFFD' || (it.isISOControl() && it != '\n') }) s else d
    } catch (e: Exception) { s }

    private fun parseTime(s: String): Long? = try {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply { isLenient = false }.parse(s)?.time
    } catch (e: Exception) { null }

    /** Now / next programmes for a live channel (Xtream short EPG). */
    fun epg(c: Creds, streamId: String): List<Prog> {
        if (c.user.isBlank()) return emptyList()
        val t = get("${api(c)}&action=get_short_epg&stream_id=$streamId&limit=3").trim()
        if (!t.startsWith("{")) return emptyList()
        val a = JSONObject(t).optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<Prog>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val st = o.optString("start_timestamp").toLongOrNull()?.times(1000) ?: parseTime(o.optString("start")) ?: continue
            val en = o.optString("stop_timestamp").toLongOrNull()?.times(1000) ?: parseTime(o.optString("end")) ?: continue
            out.add(Prog(dec(o.optString("title")), st, en))
        }
        return out.sortedBy { it.start }
    }

    /** Whole-provider guide (XMLTV), read as a stream and cut down to the channels and hours we need. */
    fun xmltv(c: Creds, wanted: Set<String>, now: Long): Map<String, List<Prog>> {
        if (c.user.isBlank() || wanted.isEmpty()) return emptyMap()
        val out = HashMap<String, ArrayList<Prog>>()
        val f1 = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US).apply { isLenient = false }
        val f2 = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US).apply { isLenient = false; timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fun t(s: String?): Long? = if (s == null) null else try { f1.parse(s)?.time } catch (e: Exception) { try { f2.parse(s.take(14))?.time } catch (e2: Exception) { null } }
        val conn = open("${base(c)}/xmltv.php?username=${enc(c.user)}&password=${enc(c.pass)}", guideRedirectsOnly = true)
        try {
            val p = android.util.Xml.newPullParser()
            if (p.getFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
                p.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            }
            p.setInput(conn.inputStream, null)
            var ev = p.eventType
            while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG && p.name == "programme") {
                    val ch = p.getAttributeValue(null, "channel")?.lowercase()
                    val st = t(p.getAttributeValue(null, "start")); val en = t(p.getAttributeValue(null, "stop"))
                    var title = ""
                    var depth = 1
                    while (depth > 0) {
                        ev = p.next()
                        if (ev == org.xmlpull.v1.XmlPullParser.START_TAG) {
                            depth++
                            if (p.name == "title" && title.isEmpty()) { title = p.nextText(); depth-- }
                        } else if (ev == org.xmlpull.v1.XmlPullParser.END_TAG) depth--
                        else if (ev == org.xmlpull.v1.XmlPullParser.END_DOCUMENT) break
                    }
                    if (ch != null && ch in wanted && st != null && en != null && en > st && en > now - 3_600_000L && st < now + 12 * 3_600_000L && title.isNotBlank())
                        out.getOrPut(ch) { ArrayList() }.add(Prog(title, st, en))
                }
                ev = p.next()
            }
        } finally { conn.disconnect() }
        return out.mapValues { e -> e.value.sortedBy { it.start } }
    }

    /** Current temperature (C) and weather code for Stockholm, or null if unavailable. */
    fun weather(): Pair<Double, Int>? = try {
        val o = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=59.3293&longitude=18.0686&current=temperature_2m,weather_code")).getJSONObject("current")
        o.getDouble("temperature_2m") to o.getInt("weather_code")
    } catch (e: Exception) { null }

    fun episodes(c: Creds, seriesId: String): List<Episode> {
        val t = get("${api(c)}&action=get_series_info&series_id=$seriesId").trim()
        if (!t.startsWith("{")) throw IOException("Couldn\u2019t load episodes.")
        val eps = JSONObject(t).optJSONObject("episodes") ?: return emptyList()
        val sb = streamBase(c)
        val out = ArrayList<Episode>()
        eps.keys().forEach { k ->
            val a = eps.optJSONArray(k) ?: return@forEach
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val id = o.optString("id")
                val ext = o.optString("container_extension").ifBlank { "mp4" }
                out.add(
                    Episode(
                        o.optString("title").ifBlank { "Episode ${i + 1}" },
                        o.optString("season").toIntOrNull() ?: k.toIntOrNull() ?: 1,
                        o.optString("episode_num").toIntOrNull() ?: (i + 1),
                        "$sb/series/${c.user}/${c.pass}/$id.$ext",
                        o.optJSONObject("info")?.optString("movie_image")?.ifBlank { null }
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.season }, { it.num }))
    }

    private fun attr(l: String, k: String) =
        Regex("$k=\"([^\"]*)\"").find(l)?.groupValues?.get(1)?.ifBlank { null }

    /** Streams the playlist line by line so very large M3U files don't run the app out of memory. */
    private fun m3u(src: String): List<Media> {
        m3uCache?.let { if (it.first == src) return it.second }
        val out = ArrayList<Media>()
        var name = ""; var grp = "Other"; var logo: String? = null
        val conn = open(norm(src))
        try {
            conn.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    val l = raw.trim()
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
            }
        } finally { conn.disconnect() }
        if (out.isEmpty()) throw IOException("No channels found in playlist.")
        m3uCache = src to out
        return out
    }
}
