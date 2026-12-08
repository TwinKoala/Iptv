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
                    w.name("r").value(m.rating); w.name("p").value(m.plot)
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
                    var i = ""; var n = ""; var cat = ""; var g: String? = null; var kd = ""; var u = ""; var rt: String? = null; var p: String? = null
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
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    out.add(Media(i, n, cat, g, Kind.valueOf(kd), u, rt, p))
                }
                r.endArray()
            }
            if (out.isEmpty()) null else out
        } catch (_: Throwable) { null }
    }

    fun clear(dir: File) {
        dir.listFiles()?.filter { it.name.startsWith("cache_") }?.forEach { it.delete() }
    }
}
