"use strict";
/* ميزات YTDLnis داخل صاروخ SSS — واجهة الخيارات المتقدمة، قوائم التشغيل، الدفعات، مراقبة المصادر،
   قوالب الأوامر، النسخ الاحتياطي، الملفات المؤقتة، السجل، وإعدادات «متقدم».
   تعتمد على app.js (el, ic, api, toast, show, openDlg, closeDlg, closeSheet, copyText, fmtSize, fmtDur, thumbEl, S, NATIVE, QUICK, TAB_OF).
   كل نص قادم من الخادم/المواقع يُعرض عبر textContent فقط (دالة el). كل واجهة هنا مرتبطة بـ S.features وتُخفى إن غابت. */

const FX = (window.FX = {});
FX.has = (n) => Array.isArray(S.features) && S.features.includes(n);
FX.SUBVIEWS = { sources: "more", templates: "more", backup: "more", cache: "more", playlist: "home" };
Object.assign(TAB_OF, FX.SUBVIEWS);

FX.applyFeatures = function () {
  $$("[data-feature]").forEach((n) => { n.hidden = !FX.has(n.dataset.feature); });
  $$(".fx-wrap").forEach((w) => { w.hidden = ![...w.children].some((c) => !c.hidden); });
};

/* ───────── أدوات ───────── */
const fxLtr = (s) => "\u2066" + s + "\u2069";
const fxClone = (o) => JSON.parse(JSON.stringify(o));
const fxSize = (b) => fmtSize(b) || "0 KB";
const fxApi = (path, body, method) => api(path, { method: method || "POST", body: body == null ? undefined : body });

/** وقت بصيغة ثوانٍ أو mm:ss أو hh:mm:ss ← ثوانٍ، أو null إن كانت غير صالحة */
function fxParseTime(s) {
  s = String(s || "").trim();
  if (/^\d+(\.\d+)?$/.test(s)) return parseFloat(s);
  const m = s.match(/^(?:(\d+):)?(\d{1,2}):(\d{2}(?:\.\d+)?)$/);
  if (!m) return null;
  return (m[1] ? +m[1] : 0) * 3600 + +m[2] * 60 + parseFloat(m[3]);
}
const fxParseCut = (s) => { s = String(s); const i = s.indexOf("-"); return i < 0 ? { a: s, b: "" } : { a: s.slice(0, i), b: s.slice(i + 1) }; };

const FX_SB_CATS = [["sponsor", "رعاية"], ["intro", "مقدمة"], ["outro", "خاتمة"], ["selfpromo", "ترويج ذاتي"],
  ["interaction", "تذكير بالتفاعل"], ["preview", "معاينة / ملخص"], ["music_offtopic", "موسيقى خارج الموضوع"], ["filler", "حشو"]];
const FX_DEF = {
  sb: { mode: "off", cats: ["sponsor", "selfpromo", "interaction"] },
  subs: { langs: "ar,en", auto: false, embed: false, file: false },
  embed_thumb: false, embed_chapters: false, split_chapters: false,
  cuts: [], force_keyframes: false, recode: false, lyrics: false,
  title: "", artist: "", template: "", schedule: 0,
};
function fxMerge(o) {
  const x = fxClone(FX_DEF);
  if (o && typeof o === "object") for (const k of Object.keys(x)) {
    if (!(k in o) || o[k] == null) continue;
    if (x[k] && typeof x[k] === "object" && !Array.isArray(x[k])) Object.assign(x[k], o[k]); else x[k] = o[k];
  }
  if (!Array.isArray(x.sb.cats)) x.sb.cats = [];
  if (!Array.isArray(x.cuts)) x.cuts = [];
  return x;
}
/** إضافات لا تصلح لدفعة/مصدر كامل (تخص عنصرًا واحدًا) */
const fxBulk = (x) => { if (!x) return x; const y = fxClone(x); y.cuts = []; y.title = ""; y.artist = ""; return y; };

/* قوالب اسم الملف */
const FX_TPL = [["", "الافتراضي"], ["%(title)s", "العنوان فقط"], ["%(uploader)s - %(title)s", "المؤلف - العنوان"],
  ["%(playlist_index)s - %(title)s", "رقم القائمة - العنوان"], ["%(upload_date)s - %(title)s", "التاريخ - العنوان"], ["__custom", "مخصص…"]];
const FX_TPL_FIELD = /%\((\w+)\)([-#0 +]*\d*(?:\.(\d+))?[a-zA-Z])/g;
const fxTplSplit = (v) => { v = v || ""; return FX_TPL.some(([k]) => k === v && k !== "__custom") ? [v, ""] : ["__custom", v]; };
function fxTplError(t) {
  if (!t) return null;
  const rest = t.replace(FX_TPL_FIELD, "");
  if (rest.includes("%")) return "صيغة حقل غير صحيحة — استخدم %(title)s";
  if (!/^[\p{L}\p{N} \[\]()\-_.,]*$/u.test(rest)) return "حروف غير مسموحة في القالب (مسموح: حروف وأرقام ومسافات و [ ] ( ) - _ . ,)";
  return null;
}
function fxPreview(tpl, ext, sample) {
  const s = Object.assign({ title: "عنوان الفيديو", id: "dQw4w9WgXcQ", uploader: "اسم القناة", upload_date: "20261204", playlist_index: "1", ext }, sample || {});
  const t = tpl || "%(title).100B [%(id).20B]";
  return t.replace(FX_TPL_FIELD, (m, k, spec, prec) => { let v = String(s[k] == null ? "" : s[k]); if (prec) v = v.slice(0, +prec); return v; }) + "." + ext;
}

/* ───────── مكوّنات صغيرة ───────── */
function fxRow(icon, label, sub, ctrl) {
  return el("div", { class: "row" }, el("span", { class: "ri" }, ic(icon)),
    el("span", { class: "rl" }, label, sub ? el("small", { text: sub }) : null), ctrl);
}
function fxToggleEl(value, onset) {
  const b = el("button", { class: "toggle", role: "switch", type: "button", "aria-checked": String(!!value) }, el("i"));
  b.onclick = () => { const v = b.getAttribute("aria-checked") !== "true"; b.setAttribute("aria-checked", String(v)); onset(v); };
  return b;
}
function fxSelectEl(opts, value, onset) {
  const s = el("select", {}, ...opts.map(([v, l]) => el("option", { value: v, text: l })));
  s.value = value; s.onchange = () => onset(s.value);
  return s;
}
function fxInputEl(value, placeholder, oninput, extra) {
  const i = el("input", { type: "text", placeholder, ...(extra || {}) });
  i.value = value || ""; i.oninput = () => oninput(i.value);
  return i;
}
const fxLocalIso = (ms) => { const d = new Date(ms - new Date(ms).getTimezoneOffset() * 60000); return d.toISOString().slice(0, 16); };

/* ═════════ محرر الخيارات المتقدمة (extras) ═════════
   extrasEditor(initial, {info, kind, settings}) → {el, get(), validate(), setKind(k), onChange(fn), summary(), open()}
   kind: "video" | "audio" | "custom" (قالب أمر). في وضع الإعدادات تُخفى الحقول الخاصة بعنصر واحد (مقاطع/عنوان/جدولة). */
FX.extrasEditor = function (initial, opts) {
  opts = opts || {};
  const x = fxMerge(initial);
  const settingsMode = !!opts.settings;
  const info = opts.info || null;
  let kind = opts.kind || "video";
  const listeners = [];
  const notify = () => listeners.forEach((f) => f());
  const root = el("div", { class: "xed" });
  const secs = [];
  const sec = (title, icon, kinds, ...kids) => {
    const s = el("div", { class: "xsec" }, el("div", { class: "xh" }, ic(icon), title), ...kids.flat().filter(Boolean));
    secs.push({ el: s, kinds }); root.append(s); return s;
  };
  const tog = (get, set, after) => fxToggleEl(get(), (v) => { set(v); if (after) after(); notify(); });
  const sel = (o, v, set, after) => fxSelectEl(o, v, (nv) => { set(nv); if (after) after(); notify(); });
  const inp = (v, ph, set, extra) => fxInputEl(v, ph, (nv) => { set(nv); notify(); }, extra);

  /* SponsorBlock */
  const chips = el("div", { class: "xchips" });
  const drawChips = () => chips.replaceChildren(...FX_SB_CATS.map(([id, label]) => {
    const on = x.sb.cats.includes(id);
    return el("button", { class: "xchip", type: "button", "aria-pressed": String(on), text: label,
      onclick: () => { x.sb.cats = on ? x.sb.cats.filter((c) => c !== id) : [...x.sb.cats, id]; drawChips(); notify(); } });
  }));
  drawChips();
  const sbSync = () => { chips.hidden = x.sb.mode === "off"; };
  sec("SponsorBlock", "shield", "video audio",
    fxRow("shield", "تخطّي المقاطع المزعجة", "رعاية، مقدمات، ترويج…",
      sel([["off", "معطّل"], ["remove", "حذف المقاطع"], ["mark", "علامات (فصول)"]], x.sb.mode, (v) => { x.sb.mode = v; }, sbSync)), chips);
  sbSync();

  /* الترجمة */
  sec("الترجمة", "cc", "video",
    fxRow("cc", "لغات الترجمة", "رموز مفصولة بفاصلة", inp(x.subs.langs, "ar,en", (v) => { x.subs.langs = v; }, { dir: "ltr" })),
    fxRow("globe", "تضمين التلقائية", "ترجمة المنصة الآلية إن لم توجد يدوية", tog(() => x.subs.auto, (v) => { x.subs.auto = v; })),
    fxRow("film", "تضمين في الفيديو", null, tog(() => x.subs.embed, (v) => { x.subs.embed = v; })),
    fxRow("save", "حفظ ملف ترجمة منفصل", "ملف .srt بجانب الفيديو", tog(() => x.subs.file, (v) => { x.subs.file = v; })));

  /* التضمين */
  sec("التضمين والفصول", "layers", "video audio",
    fxRow("film", "تضمين الصورة المصغرة", null, tog(() => x.embed_thumb, (v) => { x.embed_thumb = v; })),
    fxRow("list", "تضمين الفصول", null, tog(() => x.embed_chapters, (v) => { x.embed_chapters = v; })),
    fxRow("layers", "تقسيم حسب الفصول", "ملف مستقل لكل فصل", tog(() => x.split_chapters, (v) => { x.split_chapters = v; })));

  /* القص (لعنصر واحد) */
  let cutRows = [];
  let forceRow = null;
  if (!settingsMode) {
    cutRows = x.cuts.map(fxParseCut);
    const cutsBox = el("div", { class: "xcuts" });
    forceRow = fxRow("scissors", "قص دقيق", "يُعيد الترميز عند حدود المقطع (أبطأ)", tog(() => x.force_keyframes, (v) => { x.force_keyframes = v; }));
    const drawCuts = () => {
      cutsBox.replaceChildren(...cutRows.map((r, i) => {
        r.ea = el("input", { type: "text", placeholder: "00:10", dir: "ltr", "aria-label": "البداية" }); r.ea.value = r.a;
        r.eb = el("input", { type: "text", placeholder: "00:30", dir: "ltr", "aria-label": "النهاية" }); r.eb.value = r.b;
        r.ea.oninput = () => { r.a = r.ea.value; r.ea.classList.remove("bad"); notify(); };
        r.eb.oninput = () => { r.b = r.eb.value; r.eb.classList.remove("bad"); notify(); };
        return el("div", { class: "cutrow" }, r.ea, el("span", { class: "arrow", text: "→" }), r.eb,
          el("button", { class: "icon-btn", type: "button", "aria-label": "حذف المقطع", onclick: () => { cutRows.splice(i, 1); drawCuts(); notify(); } }, ic("x")));
      }));
      forceRow.hidden = !cutRows.length;
    };
    drawCuts();
    sec("قص مقاطع", "scissors", "video audio", cutsBox,
      el("button", { class: "btn ghost small xadd", type: "button", onclick: () => { cutRows.push({ a: "", b: "" }); drawCuts(); notify(); } }, ic("plus"), "إضافة مقطع"),
      forceRow,
      el("p", { class: "hint-line", text: "الصيغة: 90 أو 1:30 أو 01:05:00. كل مقطع يُحفظ كملف مستقل." }));
  }

  /* التوافق + كلمات الأغنية */
  sec("التحويل", "film", "video",
    fxRow("film", "وضع التوافق", "يفضّل ترميز H.264/AAC الأكثر توافقًا مع الأجهزة (بلا إعادة ترميز)", tog(() => x.recode, (v) => { x.recode = v; })));
  sec("كلمات الأغنية", "music", "audio",
    fxRow("music", "حفظ الكلمات (.lrc)", "من lrclib.net عند توفرها", tog(() => x.lyrics, (v) => { x.lyrics = v; })));

  /* التسمية والجدولة (لعنصر واحد) */
  let tplCtl = null;
  if (!settingsMode) {
    const sample = info ? { title: info.title, id: info.id, uploader: info.uploader } : null;
    const pv = el("p", { class: "hint-line xpv", dir: "auto" });
    const [p0, c0] = fxTplSplit(x.template);
    let preset = p0, custom = c0;
    const customRow = fxRow("terminal", "قالب مخصص", null, fxInputEl(custom, "%(title)s", (v) => { custom = v; apply(); }, { dir: "ltr" }));
    const presetOpts = FX_TPL.map(([k, l]) => [k, k === "" ? "الافتراضي (من الإعدادات)" : l]);
    const presetSel = fxSelectEl(presetOpts, preset, (v) => { preset = v; customRow.hidden = v !== "__custom"; apply(); });
    customRow.hidden = preset !== "__custom";
    function apply() {
      x.template = preset === "__custom" ? custom.trim() : preset;
      const err = fxTplError(x.template);
      const eff = x.template || (S.settings && S.settings.filename_template) || "";
      pv.classList.toggle("err-text", !!err);
      pv.textContent = err || "معاينة: " + fxPreview(eff, kind === "audio" ? "mp3" : "mp4", sample);
      notify();
    }
    tplCtl = { apply, error: () => fxTplError(x.template) };
    const schedIn = el("input", { type: "datetime-local" });
    if (x.schedule > 0) schedIn.value = fxLocalIso(x.schedule);
    const schedSub = el("small", { text: "ابدأ الآن" });
    const schedSync = () => { schedSub.textContent = schedIn.value ? "سيبدأ في الوقت المحدد" : "ابدأ الآن"; };
    schedIn.oninput = () => { x.schedule = schedIn.value ? new Date(schedIn.value).getTime() : 0; schedSync(); notify(); };
    schedSync();
    sec("الاسم والجدولة", "calendar", "video audio",
      fxRow("edit", "عنوان مخصص", null, inp(x.title, "عنوان المصدر", (v) => { x.title = v; }, { dir: "auto" })),
      fxRow("music", "اسم الفنان/المؤلف", null, inp(x.artist, "المؤلف الأصلي", (v) => { x.artist = v; }, { dir: "auto" })),
      fxRow("edit", "قالب اسم الملف", null, presetSel), customRow, pv);
    sec("الجدولة", "clock", "video audio custom",
      el("div", { class: "row" }, el("span", { class: "ri" }, ic("calendar")), el("span", { class: "rl" }, "بدء التنزيل", schedSub), schedIn,
        el("button", { class: "icon-btn", type: "button", "aria-label": "الآن", onclick: () => { schedIn.value = ""; x.schedule = 0; schedSync(); notify(); } }, ic("x"))));
    apply();
  }

  const ed = { el: root };
  ed.onChange = (f) => listeners.push(f);
  ed.open = () => {};
  ed.setKind = (k) => {
    kind = k;
    secs.forEach((s) => { s.el.hidden = !settingsMode && !s.kinds.split(" ").includes(k); });
    if (tplCtl) tplCtl.apply(); else notify();
  };
  ed.validate = () => {
    if (settingsMode) return null;
    if (kind !== "custom") {
      let bad = null;
      cutRows.forEach((r) => {
        r.ea.classList.remove("bad"); r.eb.classList.remove("bad");
        if (!r.a.trim() && !r.b.trim()) return;                 // صف فارغ يُتجاهل
        const a = fxParseTime(r.a), b = fxParseTime(r.b);
        if (a == null) { r.ea.classList.add("bad"); bad = bad || "وقت بداية المقطع غير صالح"; }
        if (b == null) { r.eb.classList.add("bad"); bad = bad || "وقت نهاية المقطع غير صالح"; }
        if (a != null && b != null && a >= b) { r.eb.classList.add("bad"); bad = bad || "نهاية المقطع يجب أن تكون بعد بدايته"; }
      });
      if (bad) return bad;
      const te = tplCtl && tplCtl.error();
      if (te) return te;
    }
    if (x.schedule > 0 && x.schedule <= Date.now()) return "وقت الجدولة في الماضي";
    return null;
  };
  ed.get = () => {
    if (kind === "custom") return { schedule: x.schedule || 0 };
    const cuts = cutRows.filter((r) => r.a.trim() && r.b.trim() && fxParseTime(r.a) != null && fxParseTime(r.b) != null)
      .map((r) => r.a.trim() + "-" + r.b.trim());
    const subsOn = kind !== "audio";
    return {
      sb: { mode: x.sb.mode, cats: [...x.sb.cats] },
      subs: { langs: x.subs.langs.trim(), auto: subsOn && x.subs.auto, embed: subsOn && x.subs.embed, file: subsOn && x.subs.file },
      embed_thumb: x.embed_thumb, embed_chapters: x.embed_chapters, split_chapters: x.split_chapters,
      cuts, force_keyframes: cuts.length ? x.force_keyframes : false,
      recode: kind === "audio" ? false : x.recode, lyrics: kind === "audio" ? x.lyrics : false,
      title: x.title.trim(), artist: x.artist.trim(), template: x.template || "", schedule: x.schedule || 0,
    };
  };
  ed.summary = () => {
    const p = [];
    if (x.sb.mode !== "off") p.push("SponsorBlock");
    if (kind !== "audio" && (x.subs.embed || x.subs.file)) p.push("ترجمة");
    if (x.embed_thumb) p.push("صورة");
    if (x.embed_chapters || x.split_chapters) p.push("فصول");
    const nc = cutRows.filter((r) => r.a.trim() && r.b.trim()).length;
    if (nc) p.push(nc + " قص");
    if (kind === "video" && x.recode) p.push("توافق");
    if (kind === "audio" && x.lyrics) p.push("كلمات");
    if (x.template) p.push("قالب اسم");
    if (x.schedule > 0) p.push("مجدول");
    return p.join(" • ");
  };
  ed.setKind(kind);
  return ed;
};

/** كتلة قابلة للطي داخل ورقة التنزيل: زر «خيارات متقدمة» + اللوحة. مطوية افتراضيًا (وفي النافذة السريعة أيضًا). */
FX.advBlock = function (ed) {
  const sum = el("span", { text: "▼" });
  const panel = el("div", { class: "xpanel", hidden: true }, ed.el);
  const toggle = () => { panel.hidden = !panel.hidden; head.setAttribute("aria-expanded", String(!panel.hidden)); };
  const head = el("button", { class: "more xhead", type: "button", "aria-expanded": "false", onclick: toggle },
    ic("sliders"), el("b", { text: "خيارات متقدمة" }), sum);
  const upd = () => { const s = ed.summary(); sum.textContent = s || "▼"; };
  ed.onChange(upd); upd();
  ed.open = () => { if (panel.hidden) toggle(); };
  return el("div", { class: "xadv" }, head, panel);
};

/* ═════════ منتقي النوع والجودة (للدفعات/القوائم/المصادر) ═════════ */
const FX_VQ = [["v:best", "أفضل جودة"], ["v:1080", "1080p"], ["v:720", "720p"], ["v:480", "480p"], ["v:360", "360p"]];
const FX_AQ = [["a:best", "أفضل جودة صوت"], ["a:m4a", "M4A"], ["a:mp3:192", "MP3 192K"], ["a:opus", "OPUS"]];
function fxOptLabel(id) {
  const all = [...FX_VQ, ...FX_AQ].find(([k]) => k === id);
  if (all) return (id[0] === "a" ? "صوت " : "فيديو ") + all[1];
  if (/^v:\d+$/.test(id)) return "فيديو " + id.slice(2) + "p";
  if (id.startsWith("a:mp3:")) return "صوت MP3 " + id.split(":")[2] + "K";
  if (id.startsWith("a:")) return "صوت " + id.slice(2).toUpperCase();
  if (id.startsWith("x:")) return "قالب أمر";
  return id;
}
function fxQuality(initial, compact) {
  let init = initial || (typeof defaultShareOption === "function" ? defaultShareOption() : "v:best");
  let type = init[0] === "a" ? "audio" : "video";
  const list = () => (type === "audio" ? FX_AQ : FX_VQ);
  let val = list().some(([k]) => k === init) ? init : list()[0][0];
  const qsel = el("select");
  const fill = () => { qsel.replaceChildren(...list().map(([v, l]) => el("option", { value: v, text: l }))); qsel.value = val; };
  const tsel = fxSelectEl([["video", "فيديو"], ["audio", "صوت"]], type, (v) => { type = v; val = list()[0][0]; fill(); });
  qsel.onchange = () => { val = qsel.value; };
  fill();
  const box = compact ? el("div", { class: "xqc" }, tsel, qsel)
    : el("div", { class: "list xq" },
      el("label", { class: "row" }, el("span", { class: "ri" }, ic("video")), el("span", { class: "rl" }, "النوع"), tsel),
      el("label", { class: "row" }, el("span", { class: "ri" }, ic("hd")), el("span", { class: "rl" }, "الجودة"), qsel));
  return { el: box, get: () => val };
}

/** إرسال عناصر كدفعة (بحد 300 للطلب) ← {added, duplicates} */
async function fxSendBatch(items, option, extras) {
  let added = 0, dups = 0;
  for (let i = 0; i < items.length; i += 300) {
    const r = await api("/api/download-batch", { method: "POST", body: { items: items.slice(i, i + 300), option, ...(extras ? { extras } : {}) } });
    added += r.added || 0; dups += r.duplicates || 0;
  }
  return { added, dups };
}
const fxBatchMsg = (r) => `أُضيف ${r.added} تنزيل` + (r.dups ? ` • مكرر ${r.dups}` : "");
const fxDefExtras = () => fxBulk(S.settings && S.settings.extras_default ? fxMerge(S.settings.extras_default) : null);

/* ═════════ قائمة التشغيل / القناة ═════════ */
FX.playlistBtn = function (info, ed) {
  if (!FX.has("playlist") || QUICK || !/^https?:\/\//i.test(info.url || "")) return null;
  return el("button", { class: "more xpl", type: "button", onclick: () => { closeSheet(); FX.openPlaylist(info.url, info.title, ed ? ed.get() : null); } },
    ic("list"), el("b", { text: "عرض كقائمة تشغيل / قناة" }), el("span", { text: "◂" }));
};

FX.openPlaylist = async function (url, title, extras) {
  show("playlist");
  const body = $("#pl-body");
  $("#pl-title").textContent = "قائمة التشغيل";
  $("#pl-sub").textContent = "جارٍ قراءة القائمة…";
  body.replaceChildren(el("div", { class: "spin" }));
  const back = () => show(S._plFrom || "home");
  let r;
  try { r = await api("/api/playlist?url=" + encodeURIComponent(url), { timeoutMs: 180000 }); }
  catch (e) {
    $("#pl-sub").textContent = "تعذّرت القراءة";
    return body.replaceChildren(el("div", { class: "err-box", text: e.message }), detailEl(e.detail, "pl"),
      el("button", { class: "btn wide", text: "رجوع", onclick: back }));
  }
  const entries = (r.entries || []).map((e, i) => ({ ...e, index: e.index || i + 1 }));
  if (entries.length <= 1) {
    $("#pl-sub").textContent = "ليس قائمة";
    return body.replaceChildren(el("div", { class: "empty", text: "هذا الرابط ليس قائمة تشغيل أو قناة (عنصر واحد فقط)." }),
      el("button", { class: "btn wide", text: "رجوع للتنزيل العادي", onclick: back }));
  }
  $("#pl-title").textContent = r.title || title || "قائمة التشغيل";
  $("#pl-sub").textContent = `${r.count || entries.length} عنصر` + (r.uploader ? " • " + r.uploader : "") + (r.truncated ? " • عُرض أول 500 فقط" : "");
  const sel = new Set(entries.map((e) => e.index));
  let sort = "orig";
  const q = fxQuality(null, true);
  const dl = el("button", { class: "btn big wide", type: "button" }, el("span", { text: "" }), ic("dl"));
  const list = el("div", { class: "pl-list" });
  const sorted = () => {
    const a = entries.slice();
    if (sort === "title") a.sort((x, y) => String(x.title).localeCompare(String(y.title), "ar"));
    else if (sort === "uploader") a.sort((x, y) => String(x.uploader || "").localeCompare(String(y.uploader || ""), "ar"));
    else if (sort === "duration") a.sort((x, y) => (x.duration || 0) - (y.duration || 0));
    else a.sort((x, y) => x.index - y.index);
    return a;
  };
  const draw = () => {
    list.replaceChildren(...sorted().map((e) => {
      const on = sel.has(e.index);
      const toggle = () => { on ? sel.delete(e.index) : sel.add(e.index); draw(); };
      return el("div", { class: "ck gb" + (on ? "" : " off") },
        el("span", { class: "chk", role: "checkbox", "aria-checked": String(on), onclick: toggle }, on ? ic("check") : null),
        thumbEl(e.thumbnail, fmtDur(e.duration), toggle),
        el("div", { class: "meta", onclick: toggle }, el("div", { class: "t", text: e.title || e.url, dir: "auto" }),
          el("div", { class: "s", text: `${e.index}. ${e.uploader || ""}`.trim(), dir: "auto" })));
    }));
    dl.querySelector("span").textContent = `تنزيل المحدد (${sel.size})`;
    dl.disabled = !sel.size;
  };
  const tool = (label, fn) => el("button", { class: "chip", type: "button", onclick: () => { fn(); draw(); } }, label);
  const sortSel = fxSelectEl([["orig", "الترتيب الأصلي"], ["title", "العنوان"], ["uploader", "المؤلف"], ["duration", "المدة"]], sort, (v) => { sort = v; draw(); });
  dl.onclick = async () => {
    dl.disabled = true;
    try {
      const items = entries.filter((e) => sel.has(e.index)).map((e) => ({ url: e.url, title: e.title, thumbnail: e.thumbnail, duration: e.duration }));
      const ex = extras ? fxBulk(extras) : fxDefExtras();
      const res = await fxSendBatch(items, q.get(), ex);
      toast(fxBatchMsg(res), { label: "عرض", fn: () => show("library") });
      poll(true);
      show("library");
    } catch (e) { toast(e.message); dl.disabled = false; }
  };
  body.replaceChildren(
    el("div", { class: "panel gb pl-tools" },
      el("div", { class: "chips" }, tool("الكل", () => entries.forEach((e) => sel.add(e.index))), tool("لا شيء", () => sel.clear()),
        tool("عكس", () => entries.forEach((e) => (sel.has(e.index) ? sel.delete(e.index) : sel.add(e.index))))),
      el("div", { class: "list" }, el("label", { class: "row" }, el("span", { class: "ri" }, ic("list")), el("span", { class: "rl" }, "الفرز"), sortSel)),
      el("p", { class: "hint-line", text: "تُطبَّق الخيارات المتقدمة الحالية على كل العناصر (عدا القص والعنوان)." })),
    list,
    el("div", { class: "pl-bar panel gb" }, q.el, dl));
  draw();
};
$("#pl-back").onclick = () => show("home");

/* ═════════ دفعة روابط / ملف نصي ═════════ */
FX.openBatch = function () {
  const ta = el("textarea", { placeholder: "https://...\nhttps://...", dir: "ltr", "aria-label": "الروابط" });
  const file = el("input", { type: "file", accept: ".txt,text/plain,*/*", hidden: true });
  const out = el("div", { class: "xbatch" });
  const read = async () => {
    const text = ta.value.trim();
    if (!text) return toast("الصق روابط أو اختر ملفًا نصيًا");
    out.replaceChildren(el("div", { class: "spin" }));
    let links;
    try { links = (await api("/api/links", { method: "POST", body: { text, max: 300 } })).links || []; }
    catch (e) { return out.replaceChildren(el("div", { class: "err-box", text: e.message })); }
    if (!links.length) return out.replaceChildren(el("div", { class: "empty", text: "لم أجد روابط صالحة" }));
    const q = fxQuality();
    const go = el("button", { class: "btn big wide", type: "button" }, el("span", { text: `تنزيل ${links.length} رابط` }), ic("dl"));
    go.onclick = async () => {
      go.disabled = true;
      try {
        const res = await fxSendBatch(links.map((l) => ({ url: l.url })), q.get(), fxDefExtras());
        closeDlg(); toast(fxBatchMsg(res), { label: "عرض", fn: () => show("library") }); poll(true);
      } catch (e) { toast(e.message); go.disabled = false; }
    };
    const prev = links.slice(0, 5).map((l) => el("div", { class: "t", text: l.url, dir: "ltr" }));
    out.replaceChildren(el("p", { class: "sub" }, el("b", { text: `وُجد ${links.length} رابط` }), links.length >= 300 ? " (الحد الأقصى 300)" : ""),
      el("div", { class: "xprev" }, prev, links.length > 5 ? el("div", { class: "s", text: `… و${links.length - 5} أخرى` }) : null), q.el, go);
  };
  file.onchange = () => {
    const f = file.files && file.files[0];
    if (!f) return;
    const fr = new FileReader();
    fr.onload = () => { ta.value = String(fr.result || ""); read(); };
    fr.onerror = () => toast("تعذّرت قراءة الملف");
    fr.readAsText(f);
  };
  openDlg(el("h2", { text: "دفعة روابط" }),
    el("p", { class: "sub", text: "الصق عدة روابط (سطر لكل رابط) أو اختر ملف .txt. تُضاف كلها بالجودة التي تختارها." }),
    el("label", { class: "fld" }, el("span", { text: "الروابط" }), ta),
    el("div", { class: "btns" },
      el("button", { class: "btn ghost", type: "button", onclick: () => file.click() }, ic("folder"), "ملف .txt"),
      el("button", { class: "btn", type: "button", onclick: read }, ic("search"), "قراءة الروابط")),
    file, out);
};
$("#fx-batch").onclick = () => FX.openBatch();

/* ═════════ السجل ═════════ */
FX.showLog = async function (j) {
  const pre = el("pre", { class: "detail xlog", dir: "ltr", text: "…" });
  openDlg(el("h2", { text: "سجل التنزيل" }), el("p", { class: "sub", text: j.title || "", dir: "auto" }), pre,
    el("div", { class: "btns" },
      el("button", { class: "btn ghost", type: "button", onclick: () => copyText(pre.textContent) }, ic("copy"), "نسخ"),
      el("button", { class: "btn", type: "button", onclick: closeDlg }, "إغلاق")));
  try { pre.textContent = (await api(`/api/jobs/${j.id}/log`)).log || "(فارغ)"; pre.scrollTop = pre.scrollHeight; }
  catch (e) { pre.textContent = e.message; }
};

/* ═════════ قوالب الأوامر ═════════ */
FX.tpls = [];
FX.loadTemplates = async function () {
  if (!FX.has("templates")) return [];
  try { FX.tpls = (await api("/api/templates")).templates || []; } catch { /* ok */ }
  return FX.tpls;
};
async function fxLoadTplList() {
  const box = $("#tpl-list");
  await FX.loadTemplates();
  if (!FX.tpls.length) return box.replaceChildren(el("div", { class: "empty" }, ic("terminal"), el("div", { text: "لا توجد قوالب بعد" }),
    el("div", { class: "hint-line", text: "أنشئ قالبًا بخيارات yt-dlp ليظهر كخيار «قالب أمر مخصص» عند التنزيل." })));
  box.replaceChildren(...FX.tpls.map((t) => el("div", { class: "xcard gb" },
    el("div", { class: "xtop" }, el("span", { class: "ri" }, ic("terminal")),
      el("div", { class: "meta" }, el("div", { class: "t", text: t.name, dir: "auto" }), el("pre", { class: "xcmd", text: t.content, dir: "ltr" }))),
    el("div", { class: "xact" },
      el("button", { class: "alt", type: "button", onclick: () => fxEditTpl(t) }, ic("edit"), "تعديل"),
      el("button", { type: "button", onclick: async () => {
        if (!confirm("حذف هذا القالب؟")) return;
        try { await api("/api/templates/" + t.id, { method: "DELETE" }); fxLoadTplList(); } catch (e) { toast(e.message); }
      } }, ic("trash"), "حذف")))));
}
function fxEditTpl(t) {
  const name = el("input", { type: "text", dir: "auto", placeholder: "مثال: أفضل جودة + ترجمة" }); name.value = t ? t.name : "";
  const content = el("textarea", { placeholder: "--embed-subs --sub-langs ar,en\n--sponsorblock-mark all", dir: "ltr" }); content.value = t ? t.content : "";
  const pv = el("div", { class: "xtpv" });
  let timer = 0, seq = 0;
  const preview = async () => {
    const my = ++seq;
    if (!content.value.trim()) return pv.replaceChildren();
    try {
      const r = await api("/api/templates/preview", { method: "POST", body: { content: content.value } });
      if (my !== seq) return;
      pv.replaceChildren(
        r.blocked && r.blocked.length ? el("div", { class: "warnbox" }, ic("alert"), el("div", { text: "خيارات محجوبة لن تُنفَّذ: " + r.blocked.join("  ") })) : null,
        el("div", { class: "tags" }, ...(r.args || []).map((a) => el("span", { class: "tag", text: a }))));
    } catch (e) { if (my === seq) pv.replaceChildren(el("div", { class: "err-text", text: e.message })); }
  };
  content.oninput = () => { clearTimeout(timer); timer = setTimeout(preview, 350); };
  openDlg(el("h2", { text: t ? "تعديل القالب" : "قالب جديد" }),
    el("p", { class: "sub", text: "خيارات yt-dlp (سطر أو أكثر). يُتحكَّم بمسار الحفظ من التطبيق." }),
    el("label", { class: "fld label" }, el("span", { text: "الاسم" }), name),
    el("label", { class: "fld" }, el("span", { text: "الأوامر" }), content), pv,
    el("div", { class: "btns" },
      el("button", { class: "btn ghost", type: "button", onclick: closeDlg }, "إلغاء"),
      el("button", { class: "btn", type: "button", onclick: async () => {
        if (!name.value.trim() || !content.value.trim()) return toast("أدخل الاسم والأوامر");
        try { await api("/api/templates", { method: "POST", body: { ...(t ? { id: t.id } : {}), name: name.value.trim(), content: content.value } }); closeDlg(); fxLoadTplList(); }
        catch (e) { toast(e.message); }
      } }, ic("check-c"), "حفظ")));
  if (t) preview();
}
$("#tpl-add").onclick = () => fxEditTpl(null);
$("#tpl-back").onclick = () => show("more");

/* ═════════ مراقبة المصادر ═════════ */
const FX_INTERVALS = [[1, "كل ساعة"], [3, "كل 3 ساعات"], [6, "كل 6 ساعات"], [12, "كل 12 ساعة"], [24, "كل يوم"]];
const fxWhen = (sec) => (sec ? new Date(sec * 1000).toLocaleString("ar", { dateStyle: "medium", timeStyle: "short" }) : "لم يُفحص بعد");
async function fxLoadSources() {
  const box = $("#src-list");
  let list = [];
  try { list = (await api("/api/sources")).sources || []; } catch (e) { return box.replaceChildren(el("div", { class: "err-box", text: e.message })); }
  if (!list.length) return box.replaceChildren(el("div", { class: "empty" }, ic("radar"), el("div", { text: "لا توجد مصادر مراقَبة" }),
    el("div", { class: "hint-line", text: "أضف قناة أو قائمة تشغيل لتُنزَّل فيديوهاتها الجديدة تلقائيًا." })));
  box.replaceChildren(...list.map((s) => {
    const sw = fxToggleEl(s.enabled, async (v) => {
      try { await api("/api/sources/" + s.id, { method: "POST", body: { enabled: v } }); fxLoadSources(); } catch (e) { toast(e.message); fxLoadSources(); }
    });
    const iv = fxSelectEl(FX_INTERVALS.map(([h, l]) => [String(h), l]), String(s.interval_h || 6), async (v) => {
      try { await api("/api/sources/" + s.id, { method: "POST", body: { interval_h: +v } }); } catch (e) { toast(e.message); }
    });
    return el("div", { class: "xcard gb" + (s.enabled ? "" : " off") },
      el("div", { class: "xtop" }, el("span", { class: "ri" }, ic("radar")),
        el("div", { class: "meta" }, el("div", { class: "t", text: s.title || s.url, dir: "auto" }), el("div", { class: "s", text: s.url, dir: "ltr" }),
          el("div", { class: "pills" }, el("span", { class: "pill", text: fxOptLabel(s.option) }),
            el("span", { class: "pill" }, ic("clock"), fxWhen(s.last_check)),
            s.total_new ? el("span", { class: "pill" }, ic("dl"), s.total_new + " جديد") : null)),
        sw),
      s.error ? el("div", { class: "warn-line" }, ic("alert"), s.error) : null,
      el("div", { class: "xact" }, iv,
        el("button", { class: "alt", type: "button", onclick: async (ev) => {
          const b = ev.currentTarget; b.disabled = true;
          try { const r = await api(`/api/sources/${s.id}/check`, { method: "POST" }); toast(r.queued ? `أُضيف ${r.queued} تنزيل جديد` : "لا جديد"); poll(true); fxLoadSources(); }
          catch (e) { toast(e.message); b.disabled = false; }
        } }, ic("refresh"), "افحص الآن"),
        el("button", { type: "button", onclick: async () => {
          if (!confirm("إزالة هذا المصدر؟")) return;
          try { await api("/api/sources/" + s.id, { method: "DELETE" }); fxLoadSources(); } catch (e) { toast(e.message); }
        } }, ic("trash"), "حذف")));
  }));
}
$("#src-add").onclick = () => {
  const url = el("input", { type: "text", dir: "ltr", placeholder: "https://www.youtube.com/@channel" });
  const q = fxQuality();
  let hours = 6;
  const iv = fxSelectEl(FX_INTERVALS.map(([h, l]) => [String(h), l]), "6", (v) => { hours = +v; });
  openDlg(el("h2", { text: "إضافة مصدر" }),
    el("p", { class: "sub", text: "رابط قناة أو قائمة تشغيل. تُعدّ العناصر الحالية مشاهَدة؛ تُنزَّل الجديدة فقط." }),
    el("label", { class: "fld" }, el("span", { text: "الرابط" }), url), q.el,
    el("div", { class: "list xq" }, el("label", { class: "row" }, el("span", { class: "ri" }, ic("clock")), el("span", { class: "rl" }, "الفحص"), iv)),
    el("div", { class: "btns" },
      el("button", { class: "btn ghost", type: "button", onclick: closeDlg }, "إلغاء"),
      el("button", { class: "btn", type: "button", onclick: async (ev) => {
        const u = extractUrl(url.value);
        if (!u) return toast("أدخل رابطًا صالحًا");
        const b = ev.currentTarget; b.disabled = true;
        try { await api("/api/sources", { method: "POST", body: { url: u, option: q.get(), extras: fxDefExtras(), interval_h: hours } }); closeDlg(); toast("أُضيف المصدر ✓"); fxLoadSources(); }
        catch (e) { toast(e.message); b.disabled = false; }
      } }, ic("plus"), "إضافة")));
};
$("#src-back").onclick = () => show("more");

/* ═════════ النسخ الاحتياطي ═════════ */
async function fxBackupData() { return api("/api/backup"); }
$("#bk-back").onclick = () => show("more");
$("#bk-save").onclick = async () => {
  try {
    const r = await fxBackupData();
    const name = r.filename || "sss-rocket-backup.json";
    if (NATIVE) { window.GrabitNative.saveText(name, r.data) ? toast("حُفظ في التنزيلات/Grabit/" + name) : toast("تعذّر الحفظ"); }
    else {
      const a = el("a", { href: URL.createObjectURL(new Blob([r.data], { type: "application/json" })), download: name });
      document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 4000);
    }
  } catch (e) { toast(e.message); }
};
$("#bk-copy").onclick = async () => { try { copyText((await fxBackupData()).data); } catch (e) { toast(e.message); } };
$("#bk-pick").onclick = () => $("#bk-file").click();
$("#bk-file").onchange = (ev) => {
  const f = ev.target.files && ev.target.files[0];
  if (!f) return;
  const fr = new FileReader();
  fr.onload = () => { $("#bk-text").value = String(fr.result || ""); toast("تم تحميل الملف — اضغط «استعادة»"); };
  fr.onerror = () => toast("تعذّرت قراءة الملف");
  fr.readAsText(f);
  ev.target.value = "";
};
$("#bk-restore").onclick = async () => {
  const data = $("#bk-text").value.trim();
  if (!data) return toast("اختر ملف نسخة أو الصق نصها");
  if (!confirm("ستستبدل الإعدادات الحالية بما في النسخة. متابعة؟")) return;
  try {
    const r = await api("/api/restore", { method: "POST", body: { data } });
    const rs = r.restored || {};
    toast(`تمت الاستعادة ✓${rs.templates != null ? " • قوالب " + rs.templates : ""}${rs.sources != null ? " • مصادر " + rs.sources : ""}`);
    $("#bk-text").value = "";
    try { S.settings = await api("/api/settings"); if (S.settings.theme) applyTheme(S.settings.theme); } catch { /* ok */ }
  } catch (e) { toast(e.message); }
};

/* ═════════ الملفات المؤقتة ═════════ */
async function fxLoadCache() {
  try {
    const c = await api("/api/cache");
    $("#ch-facts").replaceChildren(
      el("div", { class: "fact" }, el("small", { text: "المساحة المستخدمة" }), el("b", { text: fxSize(c.bytes) })),
      el("div", { class: "fact" }, el("small", { text: "تنزيلات جزئية" }), el("b", { text: String(c.partials || 0) })),
      el("div", { class: "fact" }, el("small", { text: "ملفات بلا صاحب" }), el("b", { text: String(c.orphans || 0) })));
  } catch (e) { toast(e.message); }
}
$("#ch-back").onclick = () => show("more");
$("#ch-clear").onclick = async (ev) => {
  const b = ev.currentTarget; b.disabled = true;
  try { const r = await api("/api/cache/clear", { method: "POST" }); toast(`تم تحرير ${fxSize(r.freed)}`); fxLoadCache(); }
  catch (e) { toast(e.message); }
  b.disabled = false;
};

/* ═════════ إعدادات «متقدم» ═════════ */
(function advSettings() {
  const preset = $("#fx-tpl-preset");
  preset.replaceChildren(...FX_TPL.map(([k, l]) => el("option", { value: k, text: l })));
  const custom = $("#fx-tpl-custom"), customRow = $("#fx-tpl-custom-row"), pv = $("#fx-tpl-preview");
  const cur = () => (preset.value === "__custom" ? custom.value.trim() : preset.value);
  const upd = () => {
    customRow.hidden = preset.value !== "__custom";
    const t = cur(), err = fxTplError(t);
    pv.classList.toggle("err-text", !!err);
    pv.replaceChildren(ic("info"), err || "معاينة: " + fxPreview(t, "mp4"));
  };
  preset.onchange = upd; custom.oninput = upd;
  for (const id of ["#fx-incog", "#fx-auto"]) {
    const b = $(id);
    b.onclick = () => b.setAttribute("aria-checked", String(b.getAttribute("aria-checked") !== "true"));
  }
  FX._tplUpd = upd;
  $("#fx-adv-save").onclick = async () => {
    const err = fxTplError(cur());
    if (err) return toast(err);
    const body = { subfolder: $("#fx-subfolder").value, filename_template: cur(), extras_default: FX._defEd ? FX._defEd.get() : undefined };
    if (FX.has("incognito")) body.incognito = $("#fx-incog").getAttribute("aria-checked") === "true";
    if (FX.has("automation")) body.automation = $("#fx-auto").getAttribute("aria-checked") === "true";
    try { S.settings = await api("/api/settings", { method: "POST", body }); toast("تم حفظ الإعدادات المتقدمة ✓"); FX.loadSettings(S.settings); }
    catch (e) { toast(e.message); }
  };
})();

FX.loadSettings = function (s) {
  if (!FX.has("extras") || !s) return;
  $("#fx-incog").setAttribute("aria-checked", String(!!s.incognito));
  $("#fx-auto").setAttribute("aria-checked", String(!!s.automation));
  $("#fx-subfolder").value = s.subfolder || "none";
  const [p, c] = fxTplSplit(s.filename_template);
  $("#fx-tpl-preset").value = p; $("#fx-tpl-custom").value = c;
  FX._defEd = FX.extrasEditor(s.extras_default, { settings: true, kind: "video" });
  $("#fx-defaults").replaceChildren(FX._defEd.el);
  FX._tplUpd();
};

/* ═════════ تنقل ═════════ */
FX.onShow = function (v) {
  if (v === "sources") fxLoadSources();
  else if (v === "templates") fxLoadTplList();
  else if (v === "cache") fxLoadCache();
  else if (v === "more") {
    if (FX.has("sources")) api("/api/sources").then((r) => { const l = r.sources || []; $("#msrc-sub").textContent = l.length ? `${l.length} مصدر • ${l.filter((x) => x.enabled).length} مفعّل` : "قنوات وقوائم تُنزَّل جديدها تلقائيًا"; }).catch(() => {});
    if (FX.has("cache")) api("/api/cache").then((c) => { $("#mcache-sub").textContent = c.bytes ? `${fxSize(c.bytes)} قابلة للتنظيف` : "لا ملفات مؤقتة"; }).catch(() => {});
  }
};

if (S.features.length) FX.applyFeatures();
