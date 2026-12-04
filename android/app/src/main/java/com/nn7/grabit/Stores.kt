package com.nn7.grabit

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private fun newId() = UUID.randomUUID().toString().replace("-", "").take(12)
private val idRe = Regex("^[0-9a-f]{12}$")

/** قوالب أوامر yt-dlp المخصصة (يخزّنها المستخدم ويستخدمها كخيار تنزيل x:<id>). */
object Templates {
    private val sp by lazy { App.instance.getSharedPreferences("grabit_store", Context.MODE_PRIVATE) }
    private val lock = Any()

    class Tpl(val id: String, val name: String, val content: String) {
        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("content", content)
    }

    private fun read(): MutableList<Tpl> = synchronized(lock) {
        val out = ArrayList<Tpl>()
        try {
            val a = JSONArray(sp.getString("templates", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Tpl(o.getString("id"), o.getString("name"), o.getString("content")))
            }
        } catch (_: Exception) {}
        out
    }

    private fun write(l: List<Tpl>) = synchronized(lock) {
        sp.edit().putString("templates", JSONArray(l.map { it.toJson() }).toString()).apply()
    }

    fun all(): List<Tpl> = read()
    fun get(id: String): Tpl? = read().firstOrNull { it.id == id }
    fun toJson(): JSONArray = JSONArray(read().map { it.toJson() })

    fun save(id: String?, name: String, content: String): Tpl = synchronized(lock) {
        val n = name.trim().take(60)
        val c = content.trim().take(4000)
        if (n.isEmpty()) throw UserError("اسم القالب مطلوب", 400)
        if (ExtraArgs.filterTemplate(ExtraArgs.tokenize(c)).args.isEmpty()) throw UserError("القالب فارغ أو كل خياراته محجوبة", 400)
        val l = read()
        val i = if (id != null) l.indexOfFirst { it.id == id } else -1
        val t = Tpl(if (i >= 0) l[i].id else newId(), n, c)
        if (i >= 0) l[i] = t else { if (l.size >= 50) throw UserError("الحد الأقصى 50 قالبًا", 400); l.add(t) }
        write(l)
        t
    }

    fun delete(id: String) = synchronized(lock) { write(read().filter { it.id != id }) }

    /** استعادة من نسخة احتياطية: يُضاف/يُحدَّث بحسب المعرّف. */
    fun merge(a: JSONArray?): Int = synchronized(lock) {
        if (a == null) return 0
        val l = read()
        var n = 0
        for (i in 0 until minOf(a.length(), 50)) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id"); val name = o.optString("name").trim().take(60); val c = o.optString("content").trim().take(4000)
            if (!idRe.matches(id) || name.isEmpty() || c.isEmpty()) continue
            val t = Tpl(id, name, c)
            val k = l.indexOfFirst { it.id == id }
            if (k >= 0) l[k] = t else if (l.size < 50) l.add(t)
            n++
        }
        write(l)
        n
    }
}

/** مصدر مراقَب (قناة/قائمة): يُفحص دوريًا وتُنزَّل العناصر الجديدة فقط. */
class Source(val id: String, var url: String, var title: String, var option: String, var extras: Extras, var intervalH: Int, var enabled: Boolean) {
    @Volatile var lastCheck = 0L          // ثوانٍ
    @Volatile var lastNew = 0
    @Volatile var totalNew = 0
    @Volatile var error: String? = null
    val seen = LinkedHashSet<String>()

    fun toJson(withSeen: Boolean = false): JSONObject = JSONObject()
        .put("id", id).put("url", url).put("title", title).put("option", option).put("extras", extras.toJson())
        .put("interval_h", intervalH).put("enabled", enabled).put("last_check", lastCheck).put("last_new", lastNew)
        .put("total_new", totalNew).put("error", error ?: JSONObject.NULL)
        .apply { if (withSeen) put("seen", JSONArray(seen.toList())) }

    companion object {
        fun fromJson(o: JSONObject, id: String = o.getString("id")): Source {
            val s = Source(id, o.getString("url"), o.optString("title"), o.getString("option"),
                Extras.fromJson(o.optJSONObject("extras")).asDefaults(), o.optInt("interval_h", 6), o.optBoolean("enabled", true))
            s.lastCheck = o.optLong("last_check"); s.lastNew = o.optInt("last_new"); s.totalNew = o.optInt("total_new")
            s.error = if (o.isNull("error")) null else o.optString("error").ifEmpty { null }
            o.optJSONArray("seen")?.let { a -> for (i in 0 until a.length()) s.seen.add(a.optString(i)) }
            return s
        }
    }
}

object Sources {
    private val sp by lazy { App.instance.getSharedPreferences("grabit_store", Context.MODE_PRIVATE) }
    private val lock = Any()
    private val INTERVALS = setOf(1, 3, 6, 12, 24)
    private const val MAX_SEEN = 2000

    private fun read(): MutableList<Source> = synchronized(lock) {
        val out = ArrayList<Source>()
        try {
            val a = JSONArray(sp.getString("sources", "[]"))
            for (i in 0 until a.length()) try { out.add(Source.fromJson(a.getJSONObject(i))) } catch (_: Exception) {}
        } catch (_: Exception) {}
        out
    }

    private fun write(l: List<Source>) = synchronized(lock) {
        sp.edit().putString("sources", JSONArray(l.map { it.toJson(true) }).toString()).apply()
        schedule(l)
    }

    fun list(): JSONArray = JSONArray(read().map { it.toJson() })
    fun all(): List<Source> = read()
    fun get(id: String): Source? = read().firstOrNull { it.id == id }

    /** يتأكد من أن الرابط ليس مصدرًا موجودًا، يقرأ العناصر الحالية ويعدّها «مشاهَدة»، ثم يحفظ المصدر. */
    fun add(url: String, option: String, extras: Extras, intervalH: Int): Source {
        if (read().size >= 30) throw UserError("الحد الأقصى 30 مصدرًا", 400)
        val u = ExtraArgs.normalizeSourceUrl(url)
        if (read().any { Share.dedupeKey(it.url) == Share.dedupeKey(u) && it.option == option })
            throw UserError("هذا المصدر مُضاف بالفعل بنفس الخيار", 409)
        val pl = Engine.playlist(u, 200)
        if (pl.optInt("count") < 1) throw UserError("لم يُعثر على عناصر في هذا الرابط", 422)
        val s = Source(newId(), u, pl.optString("title").ifEmpty { Share.siteName(u) }, option, extras.asDefaults(),
            if (intervalH in INTERVALS) intervalH else 6, true)
        val es = pl.getJSONArray("entries")
        for (i in 0 until es.length()) s.seen.add(entryKey(es.getJSONObject(i)))
        s.lastCheck = System.currentTimeMillis() / 1000
        synchronized(lock) { val l = read(); l.add(s); write(l) }
        return s
    }

    fun update(id: String, b: JSONObject): Source {
        synchronized(lock) {
            val l = read()
            val s = l.firstOrNull { it.id == id } ?: throw UserError("غير موجود", 404)
            if (b.has("enabled")) s.enabled = b.optBoolean("enabled")
            val h = b.optInt("interval_h", -1)
            if (h in INTERVALS) s.intervalH = h
            b.optString("option").takeIf { Engine.validOption(it) }?.let { s.option = it }
            b.optJSONObject("extras")?.let { s.extras = Extras.fromJson(it).asDefaults() }
            write(l)
            return s
        }
    }

    fun delete(id: String) = synchronized(lock) { write(read().filter { it.id != id }) }

    private fun entryKey(e: JSONObject) = e.optString("id").ifEmpty { e.optString("url") }

    /** يفحص مصدرًا الآن: يضع العناصر الجديدة (غير المشاهَدة) في طابور التنزيل، الأقدم أولًا. يُرجع (الجديد، المضاف). */
    fun check(id: String): Pair<Int, Int> {
        val s = get(id) ?: throw UserError("غير موجود", 404)
        var fresh = 0
        var queued = 0
        try {
            val pl = Engine.playlist(s.url, 100)
            val es = pl.getJSONArray("entries")
            val news = ArrayList<JSONObject>()
            for (i in 0 until es.length()) { val e = es.getJSONObject(i); if (entryKey(e) !in s.seen) news.add(e) }
            fresh = news.size
            for (e in news.asReversed()) {
                val j = Jobs.add(e.getString("url"), s.option, s.extras, e.optString("title").ifEmpty { null },
                    e.optString("thumbnail").ifEmpty { null }, e.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it })
                if (j.status != "error") queued++
            }
            for (e in news) s.seen.add(entryKey(e))
            while (s.seen.size > MAX_SEEN) s.seen.remove(s.seen.first())
            s.error = null
        } catch (e: Exception) {
            s.error = (e.message ?: "فشل الفحص").take(200)
        }
        s.lastCheck = System.currentTimeMillis() / 1000
        s.lastNew = fresh; s.totalNew += queued
        synchronized(lock) { val l = read(); val k = l.indexOfFirst { it.id == id }; if (k >= 0) { l[k] = s; write(l) } }
        return fresh to queued
    }

    /** يفحص المصادر المستحقة؛ يُستدعى من WorkManager. يُرجع عدد المهام المضافة. */
    fun checkDue(): Int {
        val now = System.currentTimeMillis() / 1000
        var added = 0
        for (s in read()) {
            if (!s.enabled) continue
            if (now - s.lastCheck < s.intervalH * 3600L - 300) continue
            added += check(s.id).second
        }
        return added
    }

    fun merge(a: JSONArray?): Int {
        if (a == null) return 0
        var n = 0
        synchronized(lock) {
            val l = read()
            for (i in 0 until minOf(a.length(), 30)) {
                val o = a.optJSONObject(i) ?: continue
                try {
                    val s = Source.fromJson(o)
                    if (!Engine.validOption(s.option) || !Regex("^[0-9a-f]{12}$").matches(s.id)) continue
                    if (s.intervalH !in INTERVALS) s.intervalH = 6
                    val k = l.indexOfFirst { it.id == s.id }
                    if (k >= 0) l[k] = s else if (l.size < 30) l.add(s)
                    n++
                } catch (_: Exception) {}
            }
            write(l)
        }
        return n
    }

    /** يجدول فحصًا دوريًا كل ساعة فقط إن وُجد مصدر مفعّل، ويُلغى بغير ذلك (لا خدمات تعمل بلا حاجة). */
    private fun schedule(l: List<Source>) {
        try {
            val wm = androidx.work.WorkManager.getInstance(App.instance)
            if (l.any { it.enabled }) {
                val req = androidx.work.PeriodicWorkRequest.Builder(SourceWorker::class.java, 1, java.util.concurrent.TimeUnit.HOURS)
                    .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
                    .build()
                wm.enqueueUniquePeriodicWork("rocket-sources", androidx.work.ExistingPeriodicWorkPolicy.KEEP, req)
            } else wm.cancelUniqueWork("rocket-sources")
        } catch (_: Exception) {}
    }

    fun ensureScheduled() { schedule(read()) }
}

class SourceWorker(ctx: Context, p: androidx.work.WorkerParameters) : androidx.work.Worker(ctx, p) {
    override fun doWork(): Result {
        return try {
            Engine.await()
            Sources.checkDue()
            // اترك العملية حيّة لتكمل التنزيلات الجديدة قدر ما يسمح النظام (حد WorkManager ≈ 10 دقائق)
            val end = System.currentTimeMillis() + 9 * 60_000L
            while (Jobs.activeCount() > 0 && System.currentTimeMillis() < end && !isStopped) Thread.sleep(5000)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
