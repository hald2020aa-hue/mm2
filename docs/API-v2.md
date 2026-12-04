# عقد API — ميزات YTDLnis داخل صاروخ (v0.6)

هذا هو العقد بين الواجهة (`static/`) ومحرك Kotlin (`android/`). كل المسارات تحت الخادم المحلي نفسه.
الميزات الجديدة **للتطبيق الأصلي فقط** (`/api/status` ← `native: true` و`features: [...]`)؛ نسخة Python (PWA) لا تدعمها،
فالواجهة تُخفي أي عنصر لا يوجد اسمه في `features` (استخدم الصنف الموجود `native-only` + اختبار `S.features.includes(..)`).

## 0) الحالة
`GET /api/status` يضيف: `features: ["extras","playlist","batch","schedule","sources","templates","logs","backup","cache","lyrics","incognito","automation"]`

## 1) كائن الخيارات المتقدمة `extras` (يُرسل مع التنزيل ويُحفظ كافتراضي في الإعدادات)
```json
{
  "sb":   {"mode": "off|remove|mark", "cats": ["sponsor","intro","outro","selfpromo","interaction","preview","music_offtopic","filler"]},
  "subs": {"langs": "ar,en", "auto": false, "embed": false, "file": false},
  "embed_thumb": false,
  "embed_chapters": false,
  "split_chapters": false,
  "cuts": ["00:10-00:30", "1:05:00-1:06:30"],
  "force_keyframes": false,
  "recode": false,
  "lyrics": false,
  "title": "",
  "artist": "",
  "template": "",
  "schedule": 0
}
```
- `cuts`: نص `البداية-النهاية` بصيغة `ثوانٍ` أو `mm:ss` أو `hh:mm:ss`. كل مقطع = ملف مستقل.
- `template`: قالب اسم الملف (فارغ = الافتراضي). مسموح فقط `%(حقل)s` وما يشبهه + حروف/أرقام/مسافات/`[]()-_.,`.
- `schedule`: وقت البدء بالميلي ثانية (epoch). `0` = الآن.
- كل المفاتيح اختيارية؛ الغائب = الافتراضي المذكور.

## 2) التنزيل
- `POST /api/download` `{url, option, extras?}` → `{id, duplicate}` (كما هو، مع `extras`).
- `option` يقبل أيضًا `x:<templateId>` = تنفيذ قالب أمر مخصص (انظر 6).
- `POST /api/download-batch` `{items:[{url,title?,thumbnail?,duration?}], option, extras?}` → `{ids:[...], added:n, duplicates:n}` (حتى 300 عنصر).
- `POST /api/jobs/{id}/start-now` — يبدأ مهمة مجدولة فورًا → `{ok:true}`.
- `GET /api/jobs/{id}/log` → `{log:"نص السجل", has_log:true}`.
- كائن المهمة `GET /api/jobs` يضيف الحقول: `extras` (كائن), `scheduled_at` (ms أو 0), `files` (أسماء الملفات الناتجة، قد تكون أكثر من واحد), `has_log` (bool), `incognito` (bool).
- حالة جديدة للمهمة: `"scheduled"` (تُعدّ «حيّة»؛ تُظهر `scheduled_at`).

## 3) قوائم التشغيل / القنوات
`GET /api/playlist?url=<رابط>` →
```json
{"title":"..","uploader":"..","count":42,"truncated":false,
 "entries":[{"index":1,"id":"..","url":"https://..","title":"..","uploader":"..","duration":213,"thumbnail":"https://.."}]}
```
- `count <= 1` ⇒ الرابط ليس قائمة (الواجهة تُخبر المستخدم وتعود للتنزيل العادي).
- الحد الأقصى 500 عنصر (`truncated:true` إن زاد).
- الترتيب/الفرز (العنوان/المؤلف/المدة/الترتيب الأصلي) يتم في الواجهة.

## 4) استخراج الروابط من نص/ملف
`POST /api/links` موجود. (حتى 20 رابطًا؛ سيرفع الخادم الحد إلى 300 عند `{"text":..., "max":300}`.)
الواجهة تقرأ ملف `.txt` بـ `FileReader` وترسل نصه إلى `/api/links` ثم `/api/download-batch`.

## 5) مراقبة المصادر (قنوات/قوائم)
- `GET /api/sources` → `{sources:[{id,url,title,option,extras,interval_h,enabled,last_check,last_new,total_new,error}]}`
  (`last_check` بالثواني أو 0)
- `POST /api/sources` `{url, option, extras?, interval_h}` (`interval_h` ∈ 1,3,6,12,24) → المصدر المُنشأ. العناصر الحالية تُعدّ «مشاهدة» فلا تُنزَّل؛ تُنزَّل الجديدة فقط.
- `POST /api/sources/{id}` `{enabled?, interval_h?, option?, extras?}` → المصدر
- `POST /api/sources/{id}/check` → `{new:n, queued:n}`
- `DELETE /api/sources/{id}` → `{ok:true}`

## 6) قوالب الأوامر المخصصة (yt-dlp)
- `GET /api/templates` → `{templates:[{id,name,content}]}` (`id` = 12 خانة hex)
- `POST /api/templates` `{id?, name, content}` → القالب (يحدّث إن وُجد `id`)
- `DELETE /api/templates/{id}` → `{ok:true}`
- `POST /api/templates/preview` `{content}` → `{args:["--flag","value",...], blocked:["--exec"]}` (للمعاينة والتحذير)
- محتوى القالب: خيارات yt-dlp كسطر/أسطر (تُحلَّل مع الاقتباس). الخيارات الخطرة محجوبة: `--exec*`, `--config*`, `-a/--batch-file`, `--load-info-json`, `--plugin-dirs`, `--netrc-cmd`, `-o/-P/--paths` (مسار الإخراج يتحكم به التطبيق).
- يظهر القالب في ورقة التنزيل كخيار `x:<id>` (نوع `video`، التسمية = اسم القالب).

## 7) السجلات ووضع التخفي والنسخ الاحتياطي والكاش
- الإعدادات: `incognito` (bool) — لا تُحفظ سجلات ولا مهام في القاعدة.
- `GET /api/backup` → `{data:"<نص JSON>", filename:"sss-rocket-backup.json"}` يشمل الإعدادات والقوالب والمصادر (**بلا Cookies**).
- `POST /api/restore` `{data:"<نص JSON>"}` → `{ok:true, restored:{settings:true,templates:n,sources:n}}`
- `GET /api/cache` → `{bytes, partials, orphans}`; `POST /api/cache/clear` → `{freed}`.

## 8) الإعدادات الإضافية (`GET/POST /api/settings`)
تُضاف الحقول: `incognito` (bool), `subfolder` (`none|site|type`), `filename_template` (نص),
`extras_default` (كائن extras أعلاه), `automation` (bool — السماح بنوايا الأتمتة مثل Tasker).

## 9) نتائج التنزيل
عند الاكتمال: `filename` = الملف الرئيسي، `files` = كل الملفات (قص/فصل فصول/ترجمة .srt/كلمات .lrc).
