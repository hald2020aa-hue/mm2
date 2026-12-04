package com.nn7.grabit

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** كلمات الأغاني من lrclib.net (خدمة مجانية بلا مفتاح). فشلها لا يُفشل التنزيل أبدًا. */
object Lyrics {
    private fun http(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "SSS-ROCKET/0.6 (https://github.com/hald2020aa-hue/mm2)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (_: Exception) { null }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** يزيل «(Official Video)» و«[Lyrics]» وذيل « - Topic» من العنوان/الفنان. */
    fun tidy(s: String): String = s
        .replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "")
        .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[|–-]\s*(official|lyrics?|video|audio|hd|4k)\b.*$""", RegexOption.IGNORE_CASE), "")
        .trim()

    /** «فنان - أغنية» ← (فنان، أغنية) إن وُجدت الشرطة؛ وإلا يُستعمل اسم القناة كفنان. */
    fun split(title: String, uploader: String): Pair<String, String> {
        val t = tidy(title)
        val i = t.indexOf(" - ")
        return if (i > 0) tidy(t.substring(0, i)) to tidy(t.substring(i + 3)) else tidy(uploader) to t
    }

    fun fetch(title: String, uploader: String, durationSec: Double): String? {
        val (artist, track) = split(title, uploader)
        if (track.isBlank()) return null
        try {
            if (artist.isNotBlank()) {
                val d = if (durationSec > 0) "&duration=${durationSec.toInt()}" else ""
                http("https://lrclib.net/api/get?track_name=${enc(track)}&artist_name=${enc(artist)}$d")?.let { body ->
                    val o = JSONObject(body)
                    pick(o)?.let { return it }
                }
            }
            http("https://lrclib.net/api/search?q=${enc("$artist $track".trim())}")?.let { body ->
                val a = JSONArray(body)
                for (i in 0 until minOf(a.length(), 5)) pick(a.getJSONObject(i))?.let { return it }
            }
        } catch (_: Exception) {}
        return null
    }

    private fun pick(o: JSONObject): String? {
        val synced = o.optString("syncedLyrics", "")
        if (synced.isNotBlank() && synced != "null") return synced
        val plain = o.optString("plainLyrics", "")
        return if (plain.isNotBlank() && plain != "null") plain else null
    }
}

/** نسخة احتياطية: الإعدادات + القوالب + المصادر (لا تشمل Cookies إطلاقًا). */
object Backup {
    private const val MAX_BYTES = 1_000_000

    fun export(): JSONObject = JSONObject()
        .put("app", "SSS ROCKET").put("format", 1).put("version", BuildConfig.VERSION_NAME)
        .put("settings", Prefs.toJson())
        .put("templates", Templates.toJson())
        .put("sources", JSONArray(Sources.all().map { it.toJson(true) }))   // مع قائمة «المشاهَد» كي لا يُعاد تنزيل القديم بعد الاستعادة

    fun restore(text: String): JSONObject {
        if (text.length > MAX_BYTES) throw UserError("الملف كبير جدًا", 400)
        val o = try { JSONObject(text) } catch (_: Exception) { throw UserError("ملف النسخة الاحتياطية غير صالح", 400) }
        if (o.optString("app") != "SSS ROCKET") throw UserError("هذا ليس ملف نسخة احتياطية من صاروخ SSS", 400)
        val settings = o.optJSONObject("settings")
        if (settings != null) Prefs.update(settings)
        val t = Templates.merge(o.optJSONArray("templates"))
        val s = Sources.merge(o.optJSONArray("sources"))
        return JSONObject().put("ok", true).put("restored", JSONObject().put("settings", settings != null).put("templates", t).put("sources", s))
    }
}

/** الملفات المؤقتة: نُبقي الجزئي لتنزيل قابل للاستئناف، ونحذف المتروك بلا صاحب. */
object Cache {
    private val keep = setOf("queued", "downloading", "processing", "waiting", "paused", "error", "scheduled")
    private fun root() = File(App.instance.filesDir, "tmp")
    private fun size(f: File): Long = if (f.isFile) f.length() else (f.listFiles() ?: emptyArray()).sumOf { size(it) }

    private fun owned(name: String): Boolean { val s = Jobs.get(name)?.status; return s != null && s in keep }

    fun stats(): JSONObject {
        var partials = 0L
        var orphans = 0L
        for (d in root().listFiles() ?: emptyArray()) { val n = size(d); if (owned(d.name)) partials += n else orphans += n }
        return JSONObject().put("bytes", partials + orphans).put("partials", partials).put("orphans", orphans)
    }

    fun clear(): Long {
        var freed = 0L
        for (d in root().listFiles() ?: emptyArray()) if (!owned(d.name)) { freed += size(d); d.deleteRecursively() }
        return freed
    }
}
