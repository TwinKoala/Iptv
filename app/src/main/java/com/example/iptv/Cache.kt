package com.example.iptv

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.File
import java.security.MessageDigest

/** Remembers synced lists on the device so the next start is instant. */
object Cache {
    fun key(c: Creds): String = MessageDigest.getInstance("SHA-256")
        .digest(listOf(c.server.trim(), c.user, c.pass).joinToString("\u0000").toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun file(dir: File, c: Creds, k: Kind) = File(dir, "cache_${key(c)}_${k.name.lowercase()}.json")
    private fun str(r: JsonReader): String? = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else r.nextString()

    fun save(dir: File, c: Creds, k: Kind, list: List<Media>) {
        var temp: File? = null
        try {
            val f = file(dir, c, k)
            val tmp = File.createTempFile(f.name, ".tmp", dir).also { temp = it }
            JsonWriter(tmp.bufferedWriter()).use { w ->
                w.beginArray()
                for (m in list) {
                    w.beginObject()
                    w.name("i").value(m.id); w.name("n").value(m.name); w.name("c").value(m.cat)
                    w.name("g").value(m.img); w.name("k").value(m.kind.name); w.name("u").value(m.url)
                    w.name("r").value(m.rating); w.name("p").value(m.plot); w.name("e").value(m.epgId)
                    w.endObject()
                }
                w.endArray()
            }
            tmp.renameTo(f)
        } catch (_: Exception) {
            // A cache write failure should not prevent playback.
        } finally { temp?.delete() }
    }

    fun load(dir: File, c: Creds, k: Kind): List<Media>? {
        val f = file(dir, c, k)
        if (!f.exists()) return null
        return try {
            val out = ArrayList<Media>()
            JsonReader(f.bufferedReader()).use { r ->
                r.beginArray()
                while (r.hasNext()) {
                    r.beginObject()
                    var i = ""; var n = ""; var cat = ""; var g: String? = null; var kd = ""; var u = ""; var rt: String? = null; var p: String? = null; var e: String? = null
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "i" -> i = str(r) ?: ""
                            "n" -> n = str(r) ?: ""
                            "c" -> cat = str(r) ?: ""
                            "g" -> g = str(r)
                            "k" -> kd = str(r) ?: ""
                            "u" -> u = str(r) ?: ""
                            "r" -> rt = str(r)
                            "p" -> p = str(r)
                            "e" -> e = str(r)
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    out.add(Media(i, n, cat, g, Kind.valueOf(kd), u, rt, p, e))
                }
                r.endArray()
            }
            if (out.isEmpty()) null else out
        } catch (_: Throwable) { null }
    }

    private fun gfile(dir: File, c: Creds) = File(dir, "cache_${key(c)}_guide.json")

    fun saveEpg(dir: File, c: Creds, m: Map<String, List<Prog>>) {
        var temp: File? = null
        try {
            val f = gfile(dir, c)
            val tmp = File.createTempFile(f.name, ".tmp", dir).also { temp = it }
            JsonWriter(tmp.bufferedWriter()).use { w ->
                w.beginObject()
                for ((ch, l) in m) {
                    w.name(ch).beginArray()
                    for (p in l) { w.beginObject(); w.name("t").value(p.title); w.name("s").value(p.start); w.name("e").value(p.end); w.endObject() }
                    w.endArray()
                }
                w.endObject()
            }
            tmp.renameTo(f)
        } catch (_: Exception) {
        } finally { temp?.delete() }
    }

    /** Saved guide and how old it is (ms), or null. */
    fun loadEpg(dir: File, c: Creds): Pair<Map<String, List<Prog>>, Long>? {
        val f = gfile(dir, c)
        if (!f.exists()) return null
        return try {
            val out = HashMap<String, List<Prog>>()
            JsonReader(f.bufferedReader()).use { r ->
                r.beginObject()
                while (r.hasNext()) {
                    val ch = r.nextName(); val l = ArrayList<Prog>()
                    r.beginArray()
                    while (r.hasNext()) {
                        r.beginObject()
                        var t = ""; var s = 0L; var e = 0L
                        while (r.hasNext()) when (r.nextName()) { "t" -> t = r.nextString(); "s" -> s = r.nextLong(); "e" -> e = r.nextLong(); else -> r.skipValue() }
                        r.endObject(); l.add(Prog(t, s, e))
                    }
                    r.endArray(); out[ch] = l
                }
                r.endObject()
            }
            out to (System.currentTimeMillis() - f.lastModified())
        } catch (_: Throwable) { null }
    }

    fun clear(dir: File) {
        dir.listFiles()?.filter { it.name.startsWith("cache_") }?.forEach { it.delete() }
    }
}
