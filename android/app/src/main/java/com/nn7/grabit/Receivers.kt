package com.nn7.grabit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** يوقظ التطبيق عند موعد تنزيل مجدول (منبّه غير دقيق، بلا أذونات خاصة). */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        Jobs.tick()
    }
}

/**
 * أتمتة اختيارية (Tasker وغيره): Intent بالإجراء com.nn7.grabit.action.DOWNLOAD
 * مع extra نصي «url» (+ «option» اختياري مثل v:720 أو a:mp3:192). معطّلة افتراضيًا ولا تعمل إلا إذا فعّلها المستخدم من الإعدادات.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != ACTION_DOWNLOAD || !Prefs.automation) return
        val url = Share.extractUrls(listOf(i.getStringExtra("url"))).firstOrNull() ?: return
        val option = i.getStringExtra("option")?.takeIf { Engine.validOption(it) && !it.startsWith("x:") } ?: Prefs.defaultOption()
        try { Jobs.add(url, option, Prefs.extrasDefaults()) } catch (_: Exception) {}
    }

    companion object { const val ACTION_DOWNLOAD = "com.nn7.grabit.action.DOWNLOAD" }
}
