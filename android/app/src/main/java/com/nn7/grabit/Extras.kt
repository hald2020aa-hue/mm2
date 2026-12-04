package com.nn7.grabit

import org.json.JSONArray
import org.json.JSONObject

/**
 * الخيارات المتقدمة لتنزيل واحد (مستوحاة من ميزات YTDLnis): SponsorBlock، الترجمات، تضمين الغلاف والفصول،
 * القص، فصل الفصول، وضع التوافق، كلمات الأغاني، تعديل العنوان/الفنان، قالب اسم الملف، والجدولة.
 * كل الحقول اختيارية؛ القيمة الغائبة = المعطّل. الفئة بلا اعتماد على أندرويد لتُختبر على JVM.
 */
data class Extras(
    val sbMode: String = "off",
    val sbCats: List<String> = emptyList(),
    val subsLangs: String = "",
    val subsAuto: Boolean = false,
    val subsEmbed: Boolean = false,
    val subsFile: Boolean = false,
    val embedThumb: Boolean = false,
    val embedChapters: Boolean = false,
    val splitChapters: Boolean = false,
    val cuts: List<String> = emptyList(),
    val forceKeyframes: Boolean = false,
    val recode: Boolean = false,
    val lyrics: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val template: String = "",
    val schedule: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("sb", JSONObject().put("mode", sbMode).put("cats", JSONArray(sbCats)))
        .put("subs", JSONObject().put("langs", subsLangs).put("auto", subsAuto).put("embed", subsEmbed).put("file", subsFile))
        .put("embed_thumb", embedThumb).put("embed_chapters", embedChapters).put("split_chapters", splitChapters)
        .put("cuts", JSONArray(cuts)).put("force_keyframes", forceKeyframes).put("recode", recode)
        .put("lyrics", lyrics).put("title", title).put("artist", artist).put("template", template).put("schedule", schedule)

    /** الإعدادات الافتراضية لا تحمل ما يخص تنزيلًا واحدًا (قص/عنوان/فنان/جدولة). */
    fun asDefaults() = copy(cuts = emptyList(), title = "", artist = "", schedule = 0L)

    companion object {
        val SB_CATS = setOf("sponsor", "intro", "outro", "selfpromo", "interaction", "preview", "music_offtopic", "filler")

        private fun clean(s: String?, max: Int) = (s ?: "").filter { !it.isISOControl() }.trim().take(max)

        fun fromJson(o: JSONObject?): Extras {
            if (o == null) return Extras()
            val sb = o.optJSONObject("sb")
            val mode = sb?.optString("mode", "off").orEmpty().let { if (it == "remove" || it == "mark") it else "off" }
            val cats = sb?.optJSONArray("cats")?.let { a ->
                (0 until a.length()).map { a.optString(it) }.filter { it in SB_CATS }.distinct()
            } ?: emptyList()
            val subs = o.optJSONObject("subs")
            val langs = subs?.optString("langs", "").orEmpty().trim().let { if (ExtraArgs.validLangs(it)) it else "" }
            val ca = o.optJSONArray("cuts")
            val cuts = if (ca == null) emptyList() else
                (0 until ca.length()).map { ca.optString(it).trim() }.filter { ExtraArgs.parseCut(it) != null }.take(20)
            val tpl = o.optString("template", "").trim().let { if (ExtraArgs.validTemplate(it)) it else "" }
            return Extras(
                sbMode = mode, sbCats = cats,
                subsLangs = langs,
                subsAuto = subs?.optBoolean("auto") ?: false,
                subsEmbed = subs?.optBoolean("embed") ?: false,
                subsFile = subs?.optBoolean("file") ?: false,
                embedThumb = o.optBoolean("embed_thumb"),
                embedChapters = o.optBoolean("embed_chapters"),
                splitChapters = o.optBoolean("split_chapters"),
                cuts = cuts,
                forceKeyframes = o.optBoolean("force_keyframes"),
                recode = o.optBoolean("recode"),
                lyrics = o.optBoolean("lyrics"),
                title = clean(o.optString("title", ""), 200),
                artist = clean(o.optString("artist", ""), 200),
                template = tpl,
                schedule = o.optLong("schedule", 0L).coerceAtLeast(0L),
            )
        }
    }
}

/** دوال خالصة: تحليل الأوقات، فلترة القوالب، وبناء خيارات yt-dlp من [Extras]. */
object ExtraArgs {
    const val DEFAULT_TEMPLATE = "%(title).100B [%(id).20B]"

    // ───────── القص ─────────
    /** «90» أو «1:30» أو «01:02:03» (مع كسور عشرية اختيارية) ← ثوانٍ. */
    fun parseTime(s: String): Double? {
        val parts = s.trim().split(":")
        if (parts.isEmpty() || parts.size > 3) return null
        var total = 0.0
        for (p in parts) {
            if (!Regex("""^\d+(\.\d+)?$""").matches(p)) return null
            total = total * 60 + p.toDouble()
        }
        return total
    }

    /** «البداية-النهاية» ← (بداية، نهاية) بالثواني؛ null إن لم تكن صالحة أو كانت النهاية ≤ البداية. */
    fun parseCut(s: String): Pair<Double, Double>? {
        val i = s.indexOf('-')
        if (i <= 0 || s.indexOf('-', i + 1) >= 0) return null
        val a = parseTime(s.substring(0, i)) ?: return null
        val b = parseTime(s.substring(i + 1)) ?: return null
        return if (b > a) a to b else null
    }

    // ───────── قوالب اسم الملف واللغات ─────────
    private val templateRe =
        Regex("""^(?:%\([A-Za-z0-9_.|&>,\-]{1,48}\)\.?\d{0,3}[sdBqUDS]|[\p{L}\p{N} \[\]()_.,&'#-])+$""")

    /** قالب اسم ملف آمن: حقول %(..)s وحروف/أرقام/فواصل بسيطة، بلا مسارات ولا %(ext)s (يُضاف تلقائيًا). */
    fun validTemplate(t: String): Boolean =
        t.length in 1..160 && templateRe.matches(t) && !t.contains("%(ext)") && !t.contains("..")

    private val langsRe = Regex("""^[A-Za-z0-9_.*,\- ]{0,80}$""")
    fun validLangs(s: String) = langsRe.matches(s)

    /** «ar,en» ← «ar.*,en.*» كي تُطابق اللهجات (en-US…)؛ المدخلات التي فيها نمط أو نفي تبقى كما هي. */
    fun subLangs(raw: String): String {
        val items = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return "en.*"
        return items.joinToString(",") { if (it.startsWith("-") || it.contains('*') || it.contains('.') || it == "all") it else "$it.*" }
    }

    // ───────── قوالب الأوامر المخصصة ─────────
    /** تحليل شبيه بالصدفة (shell): مسافات، علامات اقتباس ' و"، شرطة عكسية، وأسطر التعليقات #. */
    fun tokenize(s: String): List<String> {
        val text = s.lineSequence().filter { !it.trimStart().startsWith("#") }.joinToString("\n")
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inTok = false
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                if (c == quote) quote = null
                else if (c == '\\' && quote == '"' && i + 1 < text.length && (text[i + 1] == '"' || text[i + 1] == '\\')) { cur.append(text[i + 1]); i++ }
                else cur.append(c)
            } else if (c == '"' || c == '\'') { quote = c; inTok = true }
            else if (c == '\\' && i + 1 < text.length) { cur.append(text[i + 1]); i++; inTok = true }
            else if (c.isWhitespace()) { if (inTok) { out.add(cur.toString()); cur.setLength(0); inTok = false } }
            else { cur.append(c); inTok = true }
            i++
        }
        if (inTok) out.add(cur.toString())
        return out
    }

    /** خيارات تُحجب لأنها تنفّذ أوامر أو تقرأ/تكتب ملفات أو تتجاوز تحكم التطبيق بالمسارات/Cookies. */
    private val BLOCKED = setOf(
        "--exec", "--exec-before-download", "--config-location", "--config-locations", "--plugin-dirs",
        "--netrc-cmd", "--netrc-location", "--batch-file", "--load-info-json", "--load-info", "--output", "--paths",
        "--cookies", "--cookies-from-browser", "--ffmpeg-location", "--use-postprocessor", "--print-to-file",
        "--download-archive", "--update", "--update-to", "--output-na-placeholder",
    )
    private val NO_VALUE = setOf("--update")
    private const val BLOCKED_SHORT = "oPaU"

    class Filtered(val args: List<String>, val blocked: List<String>)

    fun filterTemplate(tokens: List<String>): Filtered {
        val args = ArrayList<String>()
        val blocked = ArrayList<String>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val isShort = t.length >= 2 && t[0] == '-' && t[1] != '-'
            val flag = if (isShort) t.substring(0, 2) else t.substringBefore('=')
            val hit = (isShort && BLOCKED_SHORT.indexOf(t[1]) >= 0) || (!isShort && flag in BLOCKED)
            if (hit) {
                blocked.add(flag)
                val inline = t.contains('=') || (isShort && t.length > 2)
                val takesValue = flag != "-U" && flag !in NO_VALUE
                if (takesValue && !inline && i + 1 < tokens.size && !tokens[i + 1].startsWith("-")) i++
            } else args.add(t)
            i++
        }
        return Filtered(args, blocked.distinct())
    }

    // ───────── بناء الأوامر ─────────
    fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** نص ملف إعداد yt-dlp: سطر لكل خيار، كل رمز بين اقتباسات (يحلّله yt-dlp بنفس شيفرة shlex). */
    fun configText(opts: List<List<String>>): String = opts.filter { it.isNotEmpty() }
        .joinToString("\n") { line -> line.joinToString(" ") { shellQuote(it) } } + "\n"

    private fun escReplacement(s: String) = s.replace("\\", "\\\\")

    /**
     * خيارات الميزات المتقدمة (تُكتب في ملف إعداد؛ بعضها يأخذ عدة قيم لذا لا نمرّرها عبر addOption).
     * لا يشمل القص ولا قالب اسم الملف (يتحكم بهما Engine).
     */
    fun extraOptions(option: String, e: Extras): List<List<String>> {
        val out = ArrayList<List<String>>()
        val audio = option.startsWith("a:")
        val video = option.startsWith("v:")
        // SponsorBlock لا يتوافق مع القص بالمقاطع (تتغير الأزمنة)
        if (e.sbMode != "off" && e.sbCats.isNotEmpty() && e.cuts.isEmpty())
            out.add(listOf(if (e.sbMode == "remove") "--sponsorblock-remove" else "--sponsorblock-mark", e.sbCats.joinToString(",")))
        if (video && (e.subsEmbed || e.subsFile)) {
            out.add(listOf("--write-subs"))
            if (e.subsAuto) out.add(listOf("--write-auto-subs"))
            out.add(listOf("--sub-langs", subLangs(e.subsLangs)))
            if (e.subsFile) out.add(listOf("--convert-subs", "srt"))
            if (e.subsEmbed) out.add(listOf("--embed-subs"))
        }
        if (e.embedThumb && !option.startsWith("x:")) {
            out.add(listOf("--embed-thumbnail"))
            out.add(listOf("--convert-thumbnails", "jpg"))
        }
        if (e.embedChapters) out.add(listOf("--embed-chapters"))
        if (e.splitChapters && e.cuts.isEmpty() && !audio) out.add(listOf("--split-chapters"))
        // وضع التوافق: يفضّل H.264/AAC (يعمل على كل الأجهزة) بلا إعادة ترميز
        if (e.recode && video) out.add(listOf("-S", "vcodec:h264,acodec:aac"))
        if (e.title.isNotBlank()) out.add(listOf("--replace-in-metadata", "title", "^.*$", escReplacement(e.title)))
        if (e.artist.isNotBlank()) {
            out.add(listOf("--parse-metadata", "%(uploader|)s:%(artist)s"))
            out.add(listOf("--replace-in-metadata", "artist", "^.*$", escReplacement(e.artist)))
        }
        return out
    }

    /** اسم ملف الإخراج (بلا امتداد) لمرور القص رقم [passNo]. */
    fun outputBase(template: String, passNo: Int, cutting: Boolean): String {
        val base = if (validTemplate(template)) template else DEFAULT_TEMPLATE
        return if (cutting) "$base (cut $passNo)" else base
    }

    /** قالب فصل الفصول (يُكتب في ملف الإعداد). */
    fun chapterTemplate(dir: String) = "chapter:$dir/%(title).100B [%(id).20B] - %(section_number)03d %(section_title).60B.%(ext)s"

    /** يطبّع رابط قناة YouTube الجذري إلى تبويب «فيديوهات» ليُرجع yt-dlp الفيديوهات لا التبويبات. */
    fun normalizeSourceUrl(u: String): String {
        val m = Regex("""^(https?://(?:www\.|m\.)?youtube\.com/(?:@[^/?#]+|channel/[^/?#]+|c/[^/?#]+|user/[^/?#]+))/?(?:[?#].*)?$""", RegexOption.IGNORE_CASE).find(u.trim())
        return if (m != null) m.groupValues[1] + "/videos" else u.trim()
    }
}
