package com.nn7.grabit

import android.content.Context
import org.json.JSONObject

/** نفس مفاتيح إعدادات الخادم في Python حتى تعمل الواجهة دون تعديل. */
object Prefs {
    private val sp by lazy { App.instance.getSharedPreferences("grabit", Context.MODE_PRIVATE) }
    const val DIR = "Download/Grabit"
    val AUDIO_FORMATS = setOf("best", "m4a", "opus", "aac", "flac", "wav", "mp3:128", "mp3:192", "mp3:320")
    val SHARE_MODES = setOf("sheet", "quick", "remember")

    var defaultKind: String
        get() = sp.getString("default_kind", "video")!!
        set(v) = sp.edit().putString("default_kind", v).apply()
    var videoHeight: Int
        get() = sp.getInt("video_height", 720)
        set(v) = sp.edit().putInt("video_height", v).apply()
    var audioFormat: String
        get() = sp.getString("audio_format", "mp3:192")!!
        set(v) = sp.edit().putString("audio_format", v).apply()
    /** آخر خيار تنزيل اختاره المستخدم فعلًا (للوضع «تذكّر آخر اختيار»)؛ محفوظ أصليًا لأن localStorage لا يبقى بين الجلسات. */
    var lastOption: String
        get() = sp.getString("last_option", "")!!
        set(v) = sp.edit().putString("last_option", v).apply()
    var maxParallel: Int
        get() = sp.getInt("max_parallel", 2)
        set(v) = sp.edit().putInt("max_parallel", v).apply()

    var theme: String
        get() = sp.getString("theme", "neon")!!
        set(v) = sp.edit().putString("theme", v).apply()
    var wifiOnly: Boolean
        get() = sp.getBoolean("wifi_only", false)
        set(v) = sp.edit().putBoolean("wifi_only", v).apply()
    var limitKbps: Int
        get() = sp.getInt("limit_kbps", 0)
        set(v) = sp.edit().putInt("limit_kbps", v).apply()
    var cookiesEnabled: Boolean
        get() = sp.getBoolean("cookies_enabled", true)
        set(v) = sp.edit().putBoolean("cookies_enabled", v).apply()
    /** sheet = نافذة الخيارات عند كل رابط، quick = تنزيل مباشر بالإعدادات الافتراضية، remember = النافذة مع تحديد آخر اختيار مسبقًا */
    var shareMode: String
        get() = sp.getString("share_mode", "sheet")!!
        set(v) = sp.edit().putString("share_mode", v).apply()
    var maxRetries: Int
        get() = sp.getInt("max_retries", 5)
        set(v) = sp.edit().putInt("max_retries", v).apply()
    var autoResume: Boolean
        get() = sp.getBoolean("auto_resume", true)
        set(v) = sp.edit().putBoolean("auto_resume", v).apply()
    var lastEngineUpdate: Long
        get() = sp.getLong("last_engine_update", 0L)
        set(v) = sp.edit().putLong("last_engine_update", v).apply()

    /** وضع التخفّي: لا تُحفظ المهام ولا السجلات في قاعدة البيانات. */
    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(v) = sp.edit().putBoolean("incognito", v).apply()
    /** none | site | type : تنظيم الملفات في مجلدات فرعية داخل «التنزيلات/Grabit». */
    var subfolder: String
        get() = sp.getString("subfolder", "none")!!
        set(v) = sp.edit().putString("subfolder", v).apply()
    /** قالب اسم الملف الافتراضي (فارغ = الافتراضي). */
    var filenameTemplate: String
        get() = sp.getString("filename_template", "")!!
        set(v) = sp.edit().putString("filename_template", v).apply()
    var extrasDefaultJson: String
        get() = sp.getString("extras_default", "{}")!!
        set(v) = sp.edit().putString("extras_default", v).apply()
    /** السماح لتطبيقات أخرى (Tasker…) ببدء تنزيل عبر Intent. معطّل افتراضيًا. */
    var automation: Boolean
        get() = sp.getBoolean("automation", false)
        set(v) = sp.edit().putBoolean("automation", v).apply()

    fun extrasDefaults(): Extras = try { Extras.fromJson(JSONObject(extrasDefaultJson)).asDefaults() } catch (_: Exception) { Extras() }

    /** خيار التنزيل الافتراضي من الإعدادات (للأتمتة والتنزيل المباشر). */
    fun defaultOption(): String =
        if (defaultKind == "audio") "a:$audioFormat" else if (videoHeight == 0) "v:best" else "v:$videoHeight"

    fun toJson(): JSONObject = JSONObject().put("download_dir", DIR).put("default_kind", defaultKind)
        .put("video_height", videoHeight).put("audio_format", audioFormat).put("max_parallel", maxParallel)
        .put("theme", theme).put("wifi_only", wifiOnly).put("limit_kbps", limitKbps)
        .put("cookies_enabled", cookiesEnabled).put("share_mode", shareMode).put("max_retries", maxRetries).put("auto_resume", autoResume)
        .put("last_option", lastOption)
        .put("incognito", incognito).put("subfolder", subfolder).put("filename_template", filenameTemplate)
        .put("extras_default", extrasDefaults().toJson()).put("automation", automation)

    fun update(b: JSONObject) {
        if (b.has("incognito")) incognito = b.optBoolean("incognito")
        if (b.optString("subfolder") in setOf("none", "site", "type")) subfolder = b.getString("subfolder")
        if (b.has("filename_template")) {
            val t = b.optString("filename_template").trim()
            if (t.isEmpty() || ExtraArgs.validTemplate(t)) filenameTemplate = t
        }
        b.optJSONObject("extras_default")?.let { extrasDefaultJson = Extras.fromJson(it).asDefaults().toJson().toString() }
        if (b.has("automation")) automation = b.optBoolean("automation")
        if (b.optString("default_kind") in setOf("video", "audio")) defaultKind = b.getString("default_kind")
        val h = b.optInt("video_height", -1)
        if (h == 0 || h in 144..4320) videoHeight = h   // 0 = أفضل جودة متاحة تلقائيًا
        if (b.optString("audio_format") in AUDIO_FORMATS) audioFormat = b.getString("audio_format")
        val p = b.optInt("max_parallel", -1)
        if (p in 1..5) maxParallel = p
        if (b.optString("theme") in setOf("neon", "amoled", "classic")) theme = b.getString("theme")
        if (b.has("wifi_only")) wifiOnly = b.optBoolean("wifi_only")
        val l = b.optInt("limit_kbps", -1)
        if (l in 0..100000) limitKbps = l
        if (b.has("cookies_enabled")) cookiesEnabled = b.optBoolean("cookies_enabled")
        if (b.optString("share_mode") in SHARE_MODES) shareMode = b.getString("share_mode")
        val r = b.optInt("max_retries", -1)
        if (r in 0..20) maxRetries = r
        if (b.has("auto_resume")) autoResume = b.optBoolean("auto_resume")
    }
}
