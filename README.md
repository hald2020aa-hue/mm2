# صاروخ SSS — SSS ROCKET: تنزيل الفيديو والصوت من مواقع كثيرة

تطبيق بواجهة عربية (RTL) يُثبَّت على الشاشة الرئيسية كأي تطبيق (PWA)، وخلفه خادم Python
يستخدم **yt-dlp** (يدعم آلاف المواقع) و**ffmpeg** (للدمج والتحويل إلى MP3).

## الميزات
- بحث (YouTube / SoundCloud) **أو** لصق أي رابط ← نافذة اختيار الصيغة: موسيقى (M4A، MP3 بـ 128/192/320) وفيديو (240p … 4K) مع الحجم التقديري.
- التقاط تلقائي للرابط المنسوخ (شريط «رابط منسوخ») + **المشاركة من أي تطبيق** (Share ← صاروخ SSS) بعد التثبيت.
- تنزيلات متوازية مع شريط تقدّم وسرعة ووقت متبقٍّ، إلغاء وإعادة محاولة.
- مكتبة ملفات: تشغيل داخل التطبيق (فيديو/صوت)، حفظ، حذف، تصفية (الكل / فيديو / موسيقى).
- إعدادات: مجلد التنزيل، الجودة والصيغة الافتراضية، عدد التنزيلات المتوازية، تحديث المحرك بضغطة.
- **(تطبيق أندرويد، v0.6)** ميزات مستوحاة من YTDLnis: SponsorBlock، ترجمات، قص مقاطع، قوائم تشغيل وقنوات، تنزيل دفعي،
  جدولة، مراقبة قنوات، قوالب أوامر yt-dlp، سجلات، وضع تخفٍّ، مجلدات فرعية، كلمات أغانٍ، نسخ احتياطي، تنظيف الكاش.
  القائمة الكاملة وما لم يُنفَّذ: `docs/INTEGRATION.md`.

## التشغيل على الحاسوب (Windows / macOS / Linux)
```bash
pip install -r requirements.txt     # flask + yt-dlp
# ثبّت ffmpeg:  winget install ffmpeg  |  brew install ffmpeg  |  sudo apt install ffmpeg
python server.py
```
افتح http://localhost:8787

للوصول من هاتفك على نفس الشبكة: `python server.py --host 0.0.0.0` (يُولَّد رمز وصول ويُطبع في الطرفية؛ افتح الرابط المطبوع مرة واحدة على الهاتف).
> ملاحظة: ميزة التثبيت/المشاركة في Chrome تتطلب HTTPS أو localhost. على الشبكة المحلية استخدم نفق HTTPS (مثل `cloudflared` أو `tailscale serve`) إن أردت التثبيت من الهاتف.

## التشغيل على أندرويد مباشرة (Termux)
```bash
pkg update && pkg install python ffmpeg
pip install flask yt-dlp
termux-setup-storage
python server.py          # المجلد الافتراضي: ~/Downloads/Grabit — غيّره إلى ~/storage/downloads/Grabit من الإعدادات
```
افتح `http://localhost:8787` في Chrome ← ⋮ ← **تثبيت التطبيق / إضافة إلى الشاشة الرئيسية**.
بعد ذلك يظهر صاروخ SSS في قائمة «مشاركة» لأي تطبيق (يوتيوب، فيسبوك، X…).

## تطبيق أندرويد (APK) — بلا Termux
يُبنى تلقائيًا على **GitHub Actions** (`.github/workflows/android-build.yml`) عند كل Push إلى `main` أو يدويًا من تبويب *Actions ← Android Build ← Run workflow*.
بعد نجاح التشغيل نزّل الملفات من قسم **Artifacts** في صفحة التشغيل، الاسم `ROCKET-apk`:

| الملف | الاستخدام |
|---|---|
| `ROCKET-arm64-v8a-debug.apk` | أغلب الهواتف الحديثة (64-bit) — الأصغر حجمًا |
| `ROCKET-armeabi-v7a-debug.apk` | الهواتف القديمة (32-bit) |
| `ROCKET-debug.apk` | شامل: يعمل على الجميع (حجمه أكبر) |
| `ROCKET-release.apk` | **لا يُبنى إلا** إذا أضفتَ مفتاح توقيع Release حقيقيًا (انظر أدناه) |

- فعّل «التثبيت من مصادر غير معروفة» ثم ثبّت الملف. **الحد الأدنى: Android 10 (API 29).**
- المحرك (yt-dlp + ffmpeg) مضمَّن داخل التطبيق، والملفات تُحفظ في **التنزيلات/Grabit**.
- **المتصفح الداخلي:** اضغط أي موقع في الشاشة الرئيسية ← تصفّح ← زر «⬇ تنزيل» العائم يلتقط رابط الصفحة.
- **المشاركة:** من أي تطبيق اختر مشاركة ← صاروخ SSS.
- الكود في `android/` (Kotlin)، ويعيد استخدام واجهة `static/` نفسها عبر خادم محلي داخل التطبيق يطابق `server.py`.
- نسخة Debug للتجربة؛ لم تُختبر بعد على جهاز حقيقي.

### نظام اختيار الجودة
عند مشاركة رابط تظهر الخيارات **المتاحة فعلًا في المصدر فقط**:
- **فيديو:** «أفضل جودة متاحة» ثم الدقات من الأعلى (4K/2K/1080p/720p/480p/360p… حسب ما يوفره الموقع). الفيديو المنفصل عن الصوت يُدمج تلقائيًا بـ ffmpeg في MP4.
- **صوت:** «أفضل جودة صوت» (الصيغة الأصلية بلا إعادة ترميز)، M4A، OPUS (فقط إن كان المصدر OPUS)، MP3 بـ 128/192/320، وتحويلات AAC/FLAC/WAV.
- لا يُعرض فيديو لمصدر صوت فقط، ولا صوت لفيديو صامت.

من **الإعدادات**: الجودة الافتراضية (أفضل تلقائيًا / 2160…144) وصيغة الصوت الافتراضية، وسلوك المشاركة:
1. اختيار الجودة عند كل مشاركة، 2. تنزيل تلقائي بالجودة الافتراضية، 3. تذكّر آخر اختيار. كلها تُحفظ وتُستعاد بعد إعادة تشغيل التطبيق.

### بناء محلي
```bash
cd android
./gradlew testDebugUnitTest assembleDebug     # يتطلب JDK 17 و Android SDK (platform 35)
```
المخرجات في `android/app/build/outputs/apk/debug/`.

### توقيع النسخ (اختياري، عبر GitHub Secrets)
لا تُحفظ مفاتيح في المستودع. من *Settings ← Secrets and variables ← Actions* أضف:
- `DEBUG_KEYSTORE_B64` (اختياري): ملف debug.keystore بصيغة base64 ليُثبَّت كل بناء Debug فوق السابق. بدونه يُولَّد مفتاح عشوائي لكل تشغيل، فيلزم حذف النسخة القديمة قبل تثبيت الجديدة.
- لبناء **Release**: `ROCKET_RELEASE_KEYSTORE_B64`، `ROCKET_RELEASE_STORE_PASSWORD`، `ROCKET_RELEASE_KEY_ALIAS`، `ROCKET_RELEASE_KEY_PASSWORD`.
  بدونها لا يُبنى Release ولا يُنشأ توقيع وهمي.

## البنية
```
server.py            خادم Flask: /api/info /api/search /api/download /api/jobs /api/files /api/settings
static/              الواجهة: index.html, style.css, app.js, sw.js, manifest.webmanifest
android/             تطبيق أندرويد (Kotlin) + Gradle
tests/               test_api.py، test_core.py، test_ultimate.py، fake_yt_dlp.py (محرك وهمي)، run_demo.py
docs/INTEGRATION.md  خريطة الدمج مع YTDLnis
```
تشغيل الاختبارات (بلا شبكة): `python -I tests/test_api.py` (واختبارات Kotlin: `cd android && ./gradlew testDebugUnitTest`)

## الأمان
- الخادم يستمع على `127.0.0.1` افتراضيًا؛ عند فتحه للشبكة يُفرض رمز وصول.
- تُقبل روابط http/https فقط (لا `file://`)، وتُحمى مسارات الملفات من الخروج عن مجلد التنزيل.

## تنبيه قانوني
نزّل فقط المحتوى الذي تملكه أو الذي يسمح صاحبه بتنزيله، والتزم بشروط استخدام كل موقع وقوانين بلدك.
المحتوى المحمي بـ DRM (مثل Netflix وSpotify) غير مدعوم.

## الترخيص
GNU GPL v3 — انظر `LICENSE` و`NOTICE.md` (يتضمن الإشارة إلى YTDLnis والمكتبات المستخدمة).
