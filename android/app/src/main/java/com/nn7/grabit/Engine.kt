package com.nn7.grabit

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.thread
import kotlin.math.abs

/** خطأ يُعرض للمستخدم كما هو. */
class UserError(message: String, val code: Int = 422, val detail: String? = null) : Exception(message)

/**
 * غلاف yt-dlp/ffmpeg. نتعمّد استخدام الواجهة الأضيق (execute + JSON الخام) ونحلّل
 * مخرجات yt-dlp بأنفسنا، كي لا نرتبط بنماذج المكتبة الداخلية.
 */
object Engine {
    private val ready = CountDownLatch(1)
    @Volatile private var initError: String? = null
    private val infoCache = HashMap<String, Pair<Long, JSONObject>>()
    // تسمح العمليات العادية بالتوازي، لكنها تمنع تحديث المحرك من التداخل معها.
    private val operationLock = ReentrantReadWriteLock(true)
    private val metadataExecutionLock = Any() // يمنع تداخل طلبات yt-dlp التي تستخدم معرّف العملية الافتراضي.

    fun start(ctx: Context) {
        thread(name = "engine-init", isDaemon = true) {
            try {
                YoutubeDL.getInstance().init(ctx)
                FFmpeg.getInstance().init(ctx)
            } catch (e: Exception) {
                initError = e.message ?: e.toString()
            } finally {
                ready.countDown()
            }
            // لا نحدّث yt-dlp عند بدء التطبيق؛ تحديث المحرك هنا كان يؤخر أول رابط تتم مشاركته.
        }
    }

    val isReady: Boolean get() = ready.count == 0L && initError == null
    val error: String? get() = initError

    @Volatile var updating = false
    @Volatile private var versionCache: String? = null

    fun await() {
        if (!ready.await(180, TimeUnit.SECONDS))
            throw UserError("محرك التحميل ما زال قيد التهيئة، أعد المحاولة بعد لحظات", 503)
        initError?.let { throw UserError("تعذّرت تهيئة المحرك: $it", 500) }
    }

    private fun readLockOrThrow(): java.util.concurrent.locks.Lock {
        val lock = operationLock.readLock()
        if (!lock.tryLock())
            throw UserError("محرك التحميل قيد التحديث الآن. أعد المحاولة بعد انتهاء التحديث.", 503)
        return lock
    }

    // ───────── مساعدات JSON ─────────
    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
    private fun JSONObject.num(k: String): Double? = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }
    private fun JSONObject.hasCodec(k: String): Boolean = str(k).let { it != null && it != "none" }

    private fun fsize(f: JSONObject, dur: Double): Long {
        (f.num("filesize") ?: f.num("filesize_approx"))?.let { if (it > 0) return it.toLong() }
        val tbr = f.num("tbr")
        return if (tbr != null && dur > 0) (tbr * 1000 / 8 * dur).toLong() else 0L
    }

    private val ansi = Regex("\u001B\\[[0-9;]*m")

    /** النص الخام للخطأ (يُعرض في «التفاصيل» ليسهل تشخيص المشكلة). */
    fun rawError(e: Throwable): String =
        (e.message ?: e.toString()).replace(ansi, "").trim().takeLast(1500)

    fun friendlyError(e: Throwable, usedCookies: Boolean = false): String {
        val msg = rawError(e).replace(Regex("^ERROR:\\s*"), "")
        val k = Failure.classify(msg, usedCookies)
        return if (k == Fail.OTHER) msg.take(240).ifEmpty { "حدث خطأ غير معروف" } else "${k.ar}. ${k.advice}"
    }

    private fun userError(e: Throwable, usedCookies: Boolean = false) = UserError(friendlyError(e, usedCookies), 422, rawError(e))

    private data class ExtractorAttempt(val client: String? = null, val generic: Boolean = false)

    private val youtubeClients = listOf(
        null,
        "youtube:player_client=android_vr",
        "youtube:player_client=tv",
        "youtube:player_client=web_safari,mweb",
    )

    private fun isYouTubeUrl(url: String): Boolean {
        val host = Share.host(url)?.removePrefix("www.") ?: return false
        return CookieFile.canonical(host) == "youtube.com" ||
            host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    }

    private fun requiresAuthentication(e: Throwable): Boolean {
        val l = rawError(e).lowercase()
        return listOf(
            "sign in", "log in", "login required", "private video", "members-only", "members only",
            "requires authentication", "not a bot", "confirm you", "cookies", "age-restricted",
            "age restricted", "verify your age", "this video is available to",
        ).any { it in l }
    }

    /** بديل آمن للصفحات غير المعروفة: جرّب مستخرج HTML العام فقط عندما يفشل مستخرج الموقع. */
    private fun genericFallbackAllowed(e: Throwable): Boolean {
        if (requiresAuthentication(e)) return false
        val l = rawError(e).lowercase()
        return listOf(
            "unsupported url", "no video formats", "no formats", "no suitable extractor",
            "unable to extract", "failed to extract", "no video could be found",
            "no video found", "could not find a video",
        ).any { it in l }
    }

    /** بدائل YouTube خاصة به؛ المواقع الأخرى لا تُرسل لها إعدادات عملاء YouTube. */
    private fun attemptsFor(url: String): List<ExtractorAttempt> =
        if (isYouTubeUrl(url)) youtubeClients.map { ExtractorAttempt(client = it) }
        else listOf(ExtractorAttempt(), ExtractorAttempt(generic = true))

    private fun shouldTryNext(url: String, e: Throwable, attempt: Int): Boolean {
        if (requiresAuthentication(e)) return false
        if (isYouTubeUrl(url)) {
            val l = rawError(e).lowercase()
            val retryable = listOf(
                "403", "forbidden", "unable to download", "nsig", "n challenge",
                "requested format", "timed out", "no video formats",
            ).any { it in l }
            return retryable && attempt < youtubeClients.lastIndex
        }
        return attempt == 0 && genericFallbackAllowed(e)
    }

    private fun applyAttempt(req: YoutubeDLRequest, attempt: ExtractorAttempt) {
        attempt.client?.let { req.addOption("--extractor-args", it) }
        if (attempt.generic) req.addOption("--force-generic-extractor")
    }

    private fun runJson(url: String, vararg extra: String): JSONObject {
        val operation = readLockOrThrow()
        try {
            await()
            var last: Throwable? = null
            val ck = Cookies.prepare(url)      // ملف مؤقت لنفس موقع الرابط فقط، أو لا شيء
            try {
                for ((index, attempt) in attemptsFor(url).withIndex()) {
                    val req = YoutubeDLRequest(url)
                    req.addOption("--dump-single-json")
                    req.addOption("--no-warnings")
                    req.addOption("--no-playlist")
                    req.addOption("--socket-timeout", "20")
                    req.addOption("--retries", "3")
                    req.addOption("--extractor-retries", "3")
                    req.addOption("--retry-sleep", "extractor:exp=1:5")
                    ck.file?.let { req.addOption("--cookies", it.absolutePath) }
                    applyAttempt(req, attempt)
                    for (x in extra) req.addOption(x)
                    try {
                        val out = synchronized(metadataExecutionLock) { YoutubeDL.getInstance().execute(req).out }
                        val i = out.indexOf('{')
                        if (i < 0) throw UserError("لم يُرجع الموقع أي معلومات عن هذا الرابط")
                        return JSONObject(out.substring(i))
                    } catch (e: UserError) {
                        throw e
                    } catch (e: Exception) {
                        last = e
                        if (!shouldTryNext(url, e, index)) break
                    }
                }
            } finally {
                Cookies.cleanup(ck)
            }
            throw userError(last ?: RuntimeException("unknown"), ck.file != null)
        } finally {
            operation.unlock()
        }
    }

    // ───────── معلومات الرابط ─────────
    fun thumb(info: JSONObject): String {
        info.str("thumbnail")?.let { return it }
        info.optJSONArray("thumbnails")?.let { a ->
            for (i in a.length() - 1 downTo 0) a.optJSONObject(i)?.str("url")?.let { return it }
        }
        val id = info.str("id")
        if (id != null && (info.str("extractor_key") ?: "").lowercase().contains("youtube")) return "https://i.ytimg.com/vi/$id/mqdefault.jpg"
        return ""
    }

    private fun videoLabel(h: Int) = when {
        h <= 360 -> "سريع (${h}p)"
        h <= 480 -> "متوسطة (${h}p)"
        h <= 720 -> "جودة عالية (${h}p)"
        h <= 1080 -> "جودة كاملة HD (${h}p)"
        h <= 1440 -> "جودة فائقة 2K (${h}p)"
        h <= 2160 -> "جودة فائقة 4K (${h}p)"
        else -> "جودة فائقة 8K (${h}p)"
    }

    private fun opt(id: String, kind: String, label: String, note: String, size: Long, primary: Boolean, merge: Boolean = false) =
        JSONObject().put("id", id).put("kind", kind).put("label", label).put("note", note)
            .put("size", size).put("primary", primary).put("merge", merge)

    /**
     * يبني قائمة الخيارات من الصيغ التي أعادها yt-dlp فعلًا:
     *  - لا تُعرض دقة فيديو غير موجودة في المصدر؛
     *  - لا تُعرض خيارات صوت إن لم يكن في المصدر مسار صوت؛
     *  - OPUS يظهر فقط إن كان المصدر يحوي مسار OPUS أصليًا (استخراج بلا إعادة ترميز).
     * خيارات التحويل (MP3/AAC/FLAC/WAV) تُنتَج بـ ffmpeg من أفضل مسار صوت.
     */
    fun buildOptions(info: JSONObject): JSONArray {
        val fmts = info.optJSONArray("formats") ?: JSONArray()
        val dur = info.num("duration") ?: 0.0
        val list = (0 until fmts.length()).mapNotNull { fmts.optJSONObject(it) }

        // acodec مجهول (null) يُعدّ «ربما فيه صوت»؛ «none» وحدها تعني بلا صوت.
        val hasAudio = list.isEmpty() || list.any { it.str("acodec") != "none" }
        val hasVideo = list.any { it.str("vcodec") != "none" }

        val audioOnly = list.filter { !it.hasCodec("vcodec") && it.hasCodec("acodec") }
        val bestAudio = audioOnly.maxByOrNull { it.num("abr") ?: it.num("tbr") ?: 0.0 }
        val bestAudioSize = bestAudio?.let { fsize(it, dur) } ?: 0L
        val m4a = audioOnly.filter { it.str("ext") == "m4a" }
        val m4aSize = m4a.maxByOrNull { it.num("abr") ?: 0.0 }?.let { fsize(it, dur) } ?: bestAudioSize
        val opusTracks = list.filter { it.str("acodec")?.startsWith("opus") == true }
        val opusSize = opusTracks.filter { !it.hasCodec("vcodec") }
            .maxByOrNull { it.num("abr") ?: 0.0 }?.let { fsize(it, dur) } ?: bestAudioSize

        val out = JSONArray()
        if (hasAudio) {
            out.put(opt("a:best", "audio", "أفضل جودة صوت", "الصيغة الأصلية بلا إعادة ترميز", bestAudioSize, true))
            out.put(opt("a:m4a", "audio", "سريع (M4A)", "الأفضل للتشغيل على الهاتف", m4aSize, true))
            if (opusTracks.isNotEmpty())
                out.put(opt("a:opus", "audio", "OPUS", "الصيغة الأصلية: جودة عالية بحجم صغير", opusSize, false))
            for ((br, label, note, primary) in listOf(
                Quad(128, "MP3 (128K)", "يدعم سماعات Bluetooth والهواتف", false),
                Quad(192, "MP3 كلاسيكي (192K)", "جودة ممتازة وحجم معقول", true),
                Quad(320, "MP3 (320K)", "أعلى جودة، حجم أكبر", false),
            )) {
                out.put(opt("a:mp3:$br", "audio", label, note, if (dur > 0) (br * 1000L / 8 * dur).toLong() else 0L, primary))
            }
            out.put(opt("a:aac", "audio", "AAC", "تحويل بتوافق واسع", m4aSize, false))
            out.put(opt("a:flac", "audio", "FLAC", "تحويل دون فقد إضافي — حجم كبير", 0L, false))
            out.put(opt("a:wav", "audio", "WAV", "غير مضغوط — حجم كبير جدًا",
                if (dur > 0) (176_400L * dur).toLong() else 0L, false))
        }

        // الحجم والدمج لكل ارتفاع: نأخذ أكبر صيغة، وتُضاف حصة الصوت إن كانت الصيغة بلا صوت
        val sizeByH = HashMap<Int, Long>()
        val needsMerge = HashMap<Int, Boolean>()
        for (f in list) {
            val h = f.num("height")?.toInt() ?: continue
            if (!f.hasCodec("vcodec")) continue
            var size = fsize(f, dur)
            val videoOnly = !f.hasCodec("acodec")
            if (videoOnly) size += m4aSize
            if (size >= (sizeByH[h] ?: -1L)) {
                sizeByH[h] = size
                needsMerge[h] = videoOnly
            }
        }
        val heights = sizeByH.keys.filter { it >= 144 }.sorted()
        if (heights.isNotEmpty()) {
            val top = heights.last()
            out.put(opt("v:best", "video", "أفضل جودة متاحة (${top}p)", "أعلى دقة يوفرها المصدر", sizeByH[top] ?: 0L, true, needsMerge[top] ?: true))
            val primary = setOf(1080, 720, 360).map { t -> heights.minByOrNull { abs(it - t) }!! }.toSet()
            for (h in heights.asReversed()) out.put(opt("v:$h", "video", videoLabel(h), "", sizeByH[h] ?: 0L, h in primary, needsMerge[h] ?: true))
        } else if (hasVideo && list.isNotEmpty()) {
            out.put(opt("v:best", "video", "أفضل جودة متاحة", "", 0L, true, true))
        }
        return out
    }

    private data class Quad(val a: Int, val b: String, val c: String, val d: Boolean)

    fun summarize(info: JSONObject, url: String): JSONObject {
        val o = JSONObject()
        o.put("url", url)
        o.put("title", info.str("title") ?: "بدون عنوان")
        o.put("thumbnail", thumb(info))
        o.put("duration", info.num("duration") ?: JSONObject.NULL)
        o.put("uploader", info.str("uploader") ?: info.str("channel") ?: "")
        o.put("site", info.str("extractor_key") ?: info.str("extractor") ?: "")
        o.put("id", info.str("id") ?: "")
        o.put("options", buildOptions(info))
        return o
    }

    fun info(url: String, fresh: Boolean = false): JSONObject {
        if (!fresh) synchronized(infoCache) {
            infoCache[url]?.let { if (System.currentTimeMillis() - it.first < 600_000) return it.second }
        }
        var raw = runJson(url, "--playlist-items", "1")
        raw.optJSONArray("entries")?.let { e ->
            raw = (0 until e.length()).mapNotNull { e.optJSONObject(it) }.firstOrNull() ?: raw
        }
        val data = summarize(raw, url)
        synchronized(infoCache) {
            infoCache[url] = System.currentTimeMillis() to data
            if (infoCache.size > 200) infoCache.remove(infoCache.keys.first())
        }
        return data
    }

    fun cachedInfo(url: String): JSONObject? = synchronized(infoCache) { infoCache[url]?.second }

    // ───────── البحث ─────────
    fun search(q: String, source: String): JSONArray {
        val prefix = when (source) { "youtube" -> "ytsearch"; "soundcloud" -> "scsearch"; else -> throw UserError("مصدر بحث غير مدعوم", 400) }
        val raw = runJson("${prefix}12:$q", "--flat-playlist")
        val entries = raw.optJSONArray("entries") ?: JSONArray()
        val out = JSONArray()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            var url = e.str("webpage_url") ?: e.str("url") ?: ""
            if (!url.startsWith("http") && e.str("id") != null && source == "youtube") url = "https://www.youtube.com/watch?v=${e.str("id")}"
            if (!url.startsWith("http")) continue
            out.put(JSONObject().put("url", url).put("title", e.str("title") ?: "").put("thumbnail", thumb(e))
                .put("duration", e.num("duration") ?: JSONObject.NULL).put("uploader", e.str("uploader") ?: e.str("channel") ?: ""))
        }
        return out
    }

    // ───────── التنزيل ─────────
    private val optionRe = Regex("^(a:(best|m4a|opus|aac|flac|wav)|a:mp3:(128|192|320)|v:(\\d{3,4}|best)|x:[0-9a-f]{12})$")
    fun validOption(o: String) = optionRe.matches(o)

    /**
     * أوامر yt-dlp الخاصة بالخيار المختار (دالة خالصة قابلة للاختبار على JVM).
     * كل عنصر: [الخيار] أو [الخيار، القيمة].
     *  - a:best : أفضل مسار صوت بصيغته الأصلية (--audio-format best = بلا إعادة ترميز)
     *  - a:opus : يفضّل مسار OPUS الأصلي (يُنسخ بلا ترميز إن كان المصدر OPUS)
     *  - v:best : أفضل فيديو + أفضل صوت ثم دمجهما في MP4
     */
    fun optionArgs(option: String): List<List<String>> {
        val p = option.split(":")
        if (p[0] == "a") {
            val fmt = p[1]
            val selector = when (fmt) {
                "m4a" -> "bestaudio[ext=m4a]/bestaudio/best"
                "opus" -> "bestaudio[acodec^=opus]/bestaudio/best"
                else -> "bestaudio/best"
            }
            val args = mutableListOf(listOf("-f", selector), listOf("-x"), listOf("--audio-format", fmt))
            if (fmt == "mp3") args.add(listOf("--audio-quality", "${p[2]}K"))
            return args
        }
        val h = p[1]
        val selector = if (h == "best") "bv*+ba/b" else "bv*[height<=$h][ext=mp4]+ba[ext=m4a]/bv*[height<=$h]+ba/b[height<=$h]/b"
        return listOf(listOf("-f", selector), listOf("--merge-output-format", "mp4"))
    }

    /** اسم مختصر للخيار قبل أن تتوفر معلومات الرابط (يُستبدل بالاسم الكامل عند وصولها). */
    fun fallbackLabel(option: String): String {
        val p = option.split(":")
        return when {
            p[0] == "x" -> "قالب مخصص"
            option == "v:best" -> "أفضل جودة"
            p[0] == "v" -> "${p.getOrElse(1) { "" }}p"
            option == "a:best" -> "أفضل جودة صوت"
            p[0] == "a" && p.getOrNull(1) == "mp3" -> "MP3 ${p.getOrElse(2) { "" }}K"
            p[0] == "a" -> p.getOrElse(1) { "" }.uppercase()
            else -> option
        }
    }

    private val speedRe = Regex("""at\s+([\d.]+)\s*([KMG]?)i?B/s""")
    private fun parseSpeed(line: String): Long {
        val m = speedRe.find(line) ?: return 0L
        val v = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val mul = when (m.groupValues[2]) { "K" -> 1024.0; "M" -> 1048576.0; "G" -> 1073741824.0; else -> 1.0 }
        return (v * mul).toLong()
    }

    private val totalRe = Regex("""of\s+~?\s*([\d.]+)\s*([KMG]?)i?B""")
    /** حجم الملف الحالي كما يطبعه yt-dlp («of 55.60MiB» أو «of ~55.6MiB»)؛ null إن لم يظهر. */
    private fun parseTotal(line: String): Long? {
        val m = totalRe.find(line) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        val mul = when (m.groupValues[2]) { "K" -> 1024.0; "M" -> 1048576.0; "G" -> 1073741824.0; else -> 1.0 }
        return (v * mul).toLong().takeIf { it > 0 }
    }

    private val streamFileRe = Regex("""\.f\d+\.[A-Za-z0-9]+$""")

    /** خطة أوامر مرور واحد: خيارات سطر الأوامر + خيارات ملف الإعداد (دالة خالصة قابلة للاختبار على JVM). */
    class Plan(val cli: List<List<String>>, val config: List<List<String>>)

    fun plan(
        option: String, e: Extras, tmpPath: String, limitKbps: Int, defaultTemplate: String,
        cut: String?, passNo: Int, custom: List<String>?,
    ): Plan {
        val cli = ArrayList<List<String>>()
        cli.add(listOf("--no-playlist"))
        cli.add(listOf("--no-warnings"))
        cli.add(listOf("--newline"))
        cli.add(listOf("--no-mtime"))
        cli.add(listOf("--embed-metadata"))
        cli.add(listOf("--concurrent-fragments", "4"))
        cli.add(listOf("--socket-timeout", "20"))
        // استئناف وإعادة محاولة داخل العملية (المحاولات الأطول وبتأخير تصاعدي تتولاها Jobs)
        cli.add(listOf("--continue"))
        cli.add(listOf("--no-overwrites"))
        cli.add(listOf("--retries", "6"))
        cli.add(listOf("--extractor-retries", "3"))
        cli.add(listOf("--fragment-retries", "6"))
        cli.add(listOf("--file-access-retries", "3"))
        cli.add(listOf("--abort-on-unavailable-fragments"))   // لا ملف ناقص بصمت: يفشل ثم يُستأنف
        if (limitKbps > 0) cli.add(listOf("--limit-rate", "${limitKbps}K"))
        val base = ExtraArgs.outputBase(e.template.ifEmpty { defaultTemplate }, passNo, cut != null)
        cli.add(listOf("-o", "$tmpPath/$base.%(ext)s"))
        if (!option.startsWith("x:")) cli.addAll(optionArgs(option))
        if (cut != null) {
            cli.add(listOf("--download-sections", "*$cut"))
            if (e.forceKeyframes) cli.add(listOf("--force-keyframes-at-cuts"))
        }
        val cfg = ArrayList<List<String>>()
        // خيار مكرر بقيم مختلفة: يمرّ عبر ملف الإعداد (لا نعتمد على سلوك addOption مع تكرار المفتاح)
        cfg.add(listOf("--retry-sleep", "extractor:exp=1:5"))
        cfg.add(listOf("--retry-sleep", "http:exp=1:20"))
        cfg.add(listOf("--retry-sleep", "fragment:exp=1:20"))
        cfg.addAll(ExtraArgs.extraOptions(option, e))
        if (e.splitChapters && e.cuts.isEmpty() && !option.startsWith("a:")) cfg.add(listOf("-o", ExtraArgs.chapterTemplate(tmpPath)))
        if (custom != null && custom.isNotEmpty()) cfg.add(custom)
        return Plan(cli, cfg)
    }

    /** رموز القالب المخصص المسموحة (الخطرة محجوبة)، أو null إن لم يكن الخيار قالبًا. */
    private fun customTokens(option: String): List<String>? {
        if (!option.startsWith("x:")) return null
        val t = Templates.get(option.removePrefix("x:")) ?: throw UserError("قالب الأمر المخصص لم يعد موجودًا")
        return ExtraArgs.filterTemplate(ExtraArgs.tokenize(t.content)).args
    }

    private val progressLine = Regex("""^\[download\]\s+[\d.]+%""")

    /** يُنزّل إلى مجلد مؤقت ويُرجع الملفات الناتجة (الأكبر أولًا). لا يمسح المجلد: yt-dlp يستأنف الملفات الجزئية. */
    fun download(job: Job, tmp: File): List<File> {
        val operation = readLockOrThrow()
        try {
            await()
            tmp.mkdirs()
            val cuts = job.extras.cuts
            val passes = maxOf(1, cuts.size)
            val expected = if (cuts.isEmpty() && job.option.startsWith("v:") && job.merge) 2 else 1
            // ملفات الدفق المكتملة سابقًا (بلا .part) لا يعيد yt-dlp تنزيلها: نبدأ العدّ من بعدها
            val doneStreams = if (cuts.isEmpty()) (tmp.listFiles() ?: emptyArray()).count { it.isFile && streamFileRe.containsMatchIn(it.name) } else 0
            val ck = Cookies.prepare(job.url)
            job.cookieLabel = ck.label.ifEmpty { null }; job.cookieState = ck.state
            val custom = customTokens(job.option)
            var last: Throwable? = null
            try {
                for ((attempt, strategy) in attemptsFor(job.url).withIndex()) {
                    if (job.stop) throw CancelledException()
                    if (attempt > 0) { job.progress = 0.0; job.downloaded = 0; job.note = "محاولة استخراج بديلة ($attempt)…" }
                    try {
                        for (pass in 0 until passes) {
                            if (job.stop) throw CancelledException()
                            if (passes > 1) job.note = "قص المقطع ${pass + 1} من $passes…"
                            runPass(job, tmp, ck, strategy, if (cuts.isEmpty()) null else cuts[pass], pass, passes, expected,
                                if (attempt == 0) doneStreams else 0, custom)
                        }
                        if (job.stop) throw CancelledException()
                        return findOutputs(tmp)
                    } catch (e: CancelledException) {
                        throw e
                    } catch (e: Exception) {
                        if (job.stop) throw CancelledException()
                        last = e
                        job.appendLog("✖ " + rawError(e).take(1200))
                        val kind = Failure.classify(rawError(e), ck.file != null)
                        // أعطال الشبكة/الخادم/التخزين: لا نبدّل العميل ولا نمسح الجزئي؛ سياسة إعادة المحاولة في Jobs
                        if (kind in setOf(Fail.NETWORK, Fail.TIMEOUT, Fail.SERVER, Fail.RATE_LIMIT, Fail.STORAGE, Fail.NO_RESUME, Fail.CORRUPT, Fail.DRM)) break
                        if (!shouldTryNext(job.url, e, attempt)) break
                        tmp.listFiles()?.forEach { it.deleteRecursively() }   // رابط/عميل مختلف = لا نُكمل فوق جزئي قد لا يطابقه
                        job.restarts++; job.restartReason = "تغيّر مصدر الملف فبدأ التنزيل من جديد بأمان"
                        job.resumeBytes = 0
                    }
                }
            } finally {
                Cookies.cleanup(ck)
            }
            throw userError(last ?: RuntimeException("unknown"), ck.file != null)
        } finally {
            operation.unlock()
        }
    }

    private fun runPass(
        job: Job, tmp: File, ck: Cookies.Use, strategy: ExtractorAttempt, cut: String?, pass: Int, passes: Int,
        expected: Int, doneStreams: Int, custom: List<String>?,
    ) {
        val plan = plan(job.option, job.extras, tmp.absolutePath, Prefs.limitKbps, Prefs.filenameTemplate, cut, pass + 1, custom)
        val req = YoutubeDLRequest(job.url)
        for (a in plan.cli) if (a.size == 1) req.addOption(a[0]) else req.addOption(a[0], a[1])
        if (plan.config.isNotEmpty()) {
            // الخيارات متعددة القيم/المتكررة (SponsorBlock، الترجمات، تعديل الوسوم، القوالب) تمرّ عبر ملف إعداد yt-dlp بترتيبها
            val cfg = File(tmp, "rocket-extras.conf")
            cfg.writeText(ExtraArgs.configText(plan.config))
            req.addOption("--config-locations", cfg.absolutePath)
        }
        ck.file?.let { req.addOption("--cookies", it.absolutePath) }
        applyAttempt(req, strategy)
        job.appendLog("▶ yt-dlp [${pass + 1}/$passes] " + (plan.cli + plan.config).joinToString("  ") { it.joinToString(" ") }.take(2000))
        var stream = minOf(doneStreams, expected - 1)
        var lastPct = 0f
        var firstCb = true
        val resp = YoutubeDL.getInstance().execute(req, job.id) { progress, eta, line ->
            if (job.stop) return@execute
            // الشريط يعود إلى الصفر عند بدء الملف الصوتي (الدفق الثاني)
            if (progress + 30f < lastPct && stream + 1 < expected) stream++
            lastPct = progress
            val inPass = (stream + progress / 100f) / expected
            val overall = (pass + inPass) / passes
            val pct = (minOf(0.99f, overall) * 100).toDouble().let { Math.round(it * 10) / 10.0 }
            job.speed = parseSpeed(line)
            parseTotal(line)?.let { t -> if (expected == 1 && passes == 1) { job.total = t; job.totalExact = true } }
            // استئناف حقيقي: إن بدأ yt-dlp بنسبة أقل بكثير مما كان محفوظًا فقد أعاد التنزيل من الصفر
            if (firstCb) {
                firstCb = false
                if (job.resumeBytes > 0 && job.total > 0 && pct / 100.0 * job.total < job.resumeBytes * 0.8) {
                    job.restarts++
                    job.restartReason = "لم يقبل الخادم الاستئناف من نفس البايت فبدأ التنزيل من جديد"
                    job.note = job.restartReason
                }
            }
            job.progress = pct
            if (job.total > 0) job.downloaded = (job.total * job.progress / 100.0).toLong()
            job.eta = if (eta >= 0) eta else null
            if (job.note != job.restartReason && passes == 1) job.note = null
            Jobs.onProgress()
        }
        try {
            val text = resp.out.lineSequence().map { it.replace(ansi, "").trim() }.filter { it.isNotEmpty() && !progressLine.containsMatchIn(it) }.joinToString("\n")
            if (text.isNotEmpty()) job.appendLog(text.takeLast(3000))
        } catch (_: Exception) {}
    }

    private val mediaExt = setOf("mp4", "mkv", "webm", "mov", "m4v", "mp3", "m4a", "aac", "opus", "ogg", "wav", "flac", "weba")

    /** كل الملفات الوسائطية الناتجة (بلا أجزاء الدفق الوسيطة)، الأكبر أولًا. */
    private fun findOutputs(tmp: File): List<File> {
        val l = (tmp.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension.lowercase() in mediaExt && !Regex("""\.f\d+\.""").containsMatchIn(it.name) }
            .sortedByDescending { it.length() }
        if (l.isEmpty()) throw UserError("لم يُعثر على الملف الناتج")
        return l
    }

    /** ملفات جانبية ناتجة (ترجمات/كلمات) تُحفظ بجانب الوسائط. */
    fun sidecars(tmp: File): List<File> =
        (tmp.listFiles() ?: emptyArray()).filter { it.isFile && it.extension.lowercase() in setOf("srt", "vtt", "ass", "lrc") }.sortedBy { it.name }

    // ───────── قوائم التشغيل / القنوات ─────────
    internal fun entryOf(e: JSONObject, index: Int): JSONObject? {
        val id = e.str("id") ?: ""
        val ie = (e.str("ie_key") ?: e.str("extractor_key") ?: "").lowercase()
        if (ie == "youtubetab") return null    // تبويب/قائمة متداخلة لا فيديو
        var u = e.str("webpage_url") ?: e.str("url") ?: ""
        if (!u.startsWith("http") && id.isNotEmpty() && ie.contains("youtube")) u = "https://www.youtube.com/watch?v=$id"
        if (!u.startsWith("http")) return null
        var th = thumb(e)
        if (th.isEmpty() && ie.contains("youtube") && id.isNotEmpty()) th = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
        return JSONObject().put("index", index).put("id", id).put("url", u).put("title", e.str("title") ?: "")
            .put("uploader", e.str("uploader") ?: e.str("channel") ?: "").put("duration", e.num("duration") ?: JSONObject.NULL).put("thumbnail", th)
    }

    /** عناصر قائمة تشغيل/قناة (مسطّحة وسريعة، حتى [limit] عنصرًا). رابط فيديو مفرد ← count = 1. */
    fun playlist(url: String, limit: Int = 500): JSONObject {
        val u = ExtraArgs.normalizeSourceUrl(url)
        val raw = runJson(u, "--flat-playlist", "--yes-playlist", "--playlist-end", limit.toString())
        val es = raw.optJSONArray("entries")
        val entries = JSONArray()
        if (es == null) {
            entryOf(raw.put("webpage_url", raw.str("webpage_url") ?: u), 1)?.let { entries.put(it) }
        } else {
            var n = 0
            for (i in 0 until es.length()) {
                val e = es.optJSONObject(i) ?: continue
                entryOf(e, n + 1)?.let { entries.put(it); n++ }
            }
        }
        return JSONObject().put("title", raw.str("title") ?: "").put("uploader", raw.str("uploader") ?: raw.str("channel") ?: "")
            .put("count", entries.length()).put("truncated", es != null && es.length() >= limit).put("entries", entries)
    }

    /** قراءة الإصدار؛ لا ننتظر إذا كان تحديث المحرك جارياً. */
    private fun versionUnlocked(): String {
        versionCache?.let { return it }
        if (!isReady) return ""
        return try {
            val req = YoutubeDLRequest(emptyList<String>())
            req.addOption("--version")
            YoutubeDL.getInstance().execute(req).out.trim().lineSequence().lastOrNull().orEmpty().also { versionCache = it }
        } catch (_: Exception) { "" }
    }

    fun version(): String {
        val lock = operationLock.readLock()
        if (!lock.tryLock()) return versionCache.orEmpty()
        return try { versionUnlocked() } finally { lock.unlock() }
    }

    /** التحديث يدوي فقط، ولا يبدأ إذا كان تحليل رابط أو تنزيل يستخدم المحرك. */
    @Synchronized
    fun update(): String {
        await()
        val operation = operationLock.writeLock()
        if (!operation.tryLock())
            throw UserError("لا يمكن تحديث المحرك أثناء تحليل رابط أو تنفيذ تنزيل. أوقف العمليات الجارية ثم أعد المحاولة.", 409)

        updating = true
        try {
            val before = versionUnlocked()
            try {
                YoutubeDL.getInstance().updateYoutubeDL(App.instance)
            } catch (e: Exception) {
                throw UserError("تعذّر التحديث: " + friendlyError(e), 422, rawError(e))
            }
            versionCache = null
            val after = versionUnlocked()
            Prefs.lastEngineUpdate = System.currentTimeMillis()
            return if (after.isNotEmpty() && after != before) "تم التحديث إلى $after" else "المحرك محدّث بالفعل ($after)"
        } finally {
            updating = false
            versionCache = null
            operation.unlock()
        }
    }

    fun cancel(jobId: String) {
        try { YoutubeDL.getInstance().destroyProcessById(jobId) } catch (_: Exception) {}
    }
}

class CancelledException : Exception("canceled")
