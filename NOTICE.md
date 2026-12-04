# إشعارات الأطراف الثالثة / Third-party notices

ROCKET (صاروخ SSS) يُوزَّع بموجب **GNU GPL v3** (انظر `LICENSE`).

## YTDLnis — GPL-3.0
- المشروع: <https://github.com/deniscerri/ytdlnis> — © Denis Çerri والمساهمون.
- ما استُفيد منه في هذا الدمج (إعادة كتابة داخل بنية ROCKET، لا نسخ ملفات؛ المرجع: `util/extractors/ytdlp/YTDLPUtil.kt` و`res/values/arrays.xml`):
  - أسلوب اختيار الصوت: «الأفضل» = `-f ba/b -x` بلا تحديد صيغة، أي الإبقاء على الترميز الأصلي بلا إعادة ترميز،
    وقائمة حاويات الصوت المدعومة (mp3 / m4a / aac / flac / opus / wav).
- الإصدار 0.6: أُعيد تنفيذ مجموعة ميزات YTDLnis (SponsorBlock، الترجمات، القص، قوائم التشغيل، الجدولة، قوالب الأوامر…)
  كوظائف مستقلة فوق yt-dlp داخل بنية ROCKET، استلهامًا من سلوك YTDLnis وخياراته؛ لم تُنسخ ملفات المصدر.
  كلمات الأغاني تأتي من خدمة lrclib.net العامة (بلا مفتاح).
- إشعارات المؤلف الأصلية محفوظة هنا ولم تُحذف؛ نص الترخيص الكامل في `LICENSE`.

## مكتبات يعتمد عليها التطبيق
| المكوّن | الترخيص |
|---|---|
| yt-dlp | Unlicense (المحرك الذي يُشغَّل داخل التطبيق) |
| youtubedl-android (junkfood02 fork of yausername) | GPL-3.0 (انظر مستودع المشروع الأصلي) |
| FFmpeg (حزمة youtubedl-android:ffmpeg) | LGPL/GPL حسب البناء |
| NanoHTTPD | BSD-3-Clause |
| AndroidX WorkManager | Apache-2.0 |
| AndroidX | Apache-2.0 |
