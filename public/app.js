/* تطبيق اللُّغَارِيَاضِيَّات البِنْيَوِيَّة — منطق العميل
   المترجم: تحويل كلمة-بكلمة عبر المعجم + إعادة ترتيب الصفات + حسم العم/الخال بالسياق.
   (نسخة ويب تعليمية من منطق experiments/sentence_translation.py) */
"use strict";

const $ = (id) => document.getElementById(id);
let DATA = null;
let direction = "en_ar"; // en_ar | ar_en

/* ---------------- التطبيع العربي (مبسّط ومعلن) ---------------- */
function normAr(t) {
  t = t.replace(/[\u064b-\u0652\u0670]/g, "");
  t = t.replace(/[أإآ]/g, "ا").replace(/ى/g, "ي");
  for (const p of ["بال", "وال"]) {
    if (t.startsWith(p) && t.length - p.length >= 2) { t = t.slice(p.length); break; }
  }
  if (t.startsWith("ال") && t.length >= 4) t = t.slice(2);
  for (const suf of ["هما", "هم", "هن", "ها", "نا", "ني", "ه", "ك"]) {
    if (t.endsWith(suf) && t.length - suf.length >= 2) { t = t.slice(0, -suf.length); break; }
  }
  return t;
}
function tokenizeEn(text) {
  return text.toLowerCase().replace(/[.,!?;:()"]/g, " ").replace(/'/g, "").split(/\s+/).filter(Boolean);
}
function tokenizeAr(text) {
  return text.replace(/[.,!?;:()"«»؟،؛]/g, " ").split(/\s+/).filter(Boolean);
}

/* ---------------- بناء المعاجم من data.json ---------------- */
let EN2AR = {}, AR2EN = {}, EN_NOUN = new Set(), EN_VERB = new Set(), EN_ADJ = new Set();
let AR_NOUN = new Set(), AR_VERB = new Set(), AR_ADJ = new Set();
let PLACES_EN = [], PLACES_AR = [], TIMES_EN = [], TIMES_AR = [];

function buildMaps() {
  for (const c of DATA.concepts) {
    EN2AR[c.en] = c.ar;
    AR2EN[c.ar_norm] = c.en;
    if (c.pos === "noun") { EN_NOUN.add(c.en); AR_NOUN.add(c.ar_norm); }
    if (c.pos === "verb") { EN_VERB.add(c.en); AR_VERB.add(c.ar_norm); }
    if (c.pos === "adj") { EN_ADJ.add(c.en); AR_ADJ.add(c.ar_norm); }
  }
  for (const [en, ar] of Object.entries(DATA.filler_nouns || {})) {
    EN2AR[en] = ar; AR2EN[normAr(ar)] = en; EN_NOUN.add(en); AR_NOUN.add(normAr(ar));
  }
  for (const [en, ar] of Object.entries(DATA.filler_verbs || {})) {
    EN2AR[en] = ar; AR2EN[normAr(ar)] = en; EN_VERB.add(en); AR_VERB.add(normAr(ar));
  }
  PLACES_EN = DATA.places.map(p => tokenizeEn(p[0]));
  PLACES_AR = DATA.places.map(p => tokenizeAr(p[1]).map(normAr));
  TIMES_EN = DATA.times.map(p => tokenizeEn(p[0]));
  TIMES_AR = DATA.times.map(p => tokenizeAr(p[1]).map(normAr));
}

function matchPhrase(tokens, i, phrases) {
  for (let p = 0; p < phrases.length; p++) {
    const ph = phrases[p];
    if (ph.length && tokens.slice(i, i + ph.length).join(" ") === ph.join(" ")) return p;
  }
  return -1;
}
const defAr = (en) => "ال" + EN2AR[en];

/* ---------------- الترجمة EN -> AR ---------------- */
function translateEnAr(text) {
  const tokens = tokenizeEn(text);
  const notes = [], unknown = [];
  let ambiguous = false;
  const out = [];
  let i = 0;

  const hasUncle = tokens.includes("uncle");
  const side = tokens.includes("mother") ? "mother" : (tokens.includes("father") ? "father" : null);
  if (hasUncle && tokens.includes("brother")) {
    if (!side) ambiguous = true;
    const s = side || "father";
    out.push(s === "mother" ? "الخال" : "العم", "هو", "أخ", defAr(s));
    // أكمل بقية الجملة (مكان/زمان...) بعد كلمة الأب/الأم
    const sideIdx = Math.max(tokens.indexOf("father"), tokens.indexOf("mother"));
    i = sideIdx >= 0 ? sideIdx + 1 : tokens.length;
    if (!side) i = tokens.length;
  }

  while (i < tokens.length) {
    const tok = tokens[i];
    // عبارات مكان/زمان
    let p = matchPhrase(tokens, i, PLACES_EN);
    if (p >= 0) { out.push(...DATA.places[p][1].split(" ")); i += PLACES_EN[p].length; continue; }
    p = matchPhrase(tokens, i, TIMES_EN);
    if (p >= 0) { out.push(...DATA.times[p][1].split(" ")); i += TIMES_EN[p].length; continue; }

    // there is a ...
    if (i === 0 && tok === "there" && tokens[1] === "is" && (tokens[2] === "a" || tokens[2] === "an")) {
      out.push("يوجد"); i += 3; continue;
    }
    // the + ADJ + NOUN
    if (tok === "the" && EN_ADJ.has(tokens[i + 1]) && EN_NOUN.has(tokens[i + 2])) {
      out.push(defAr(tokens[i + 2]), EN2AR[tokens[i + 1]]); i += 3; continue;
    }
    // ADJ + NOUN (أسلوب المدونة) بدون the
    if (EN_ADJ.has(tok) && EN_NOUN.has(tokens[i + 1])) {
      out.push(EN2AR[tokens[i + 1]], EN2AR[tok]); i += 2; continue;
    }
    // uncle مفرد
    if (tok === "uncle") {
      if (!side) ambiguous = true;
      out.push(side === "mother" ? "الخال" : "العم"); i++; continue;
    }
    // the + NOUN
    if (tok === "the" && EN_NOUN.has(tokens[i + 1])) {
      out.push(defAr(tokens[i + 1])); i += 2; continue;
    }
    if (tok === "the" || tok === "a" || tok === "an") { i++; continue; }
    // is + ADJ : رابطة اسمية تُحذف عربيًا
    if (tok === "is" && EN_ADJ.has(tokens[i + 1])) { i++; continue; }

    if (EN_NOUN.has(tok) || EN_VERB.has(tok) || EN_ADJ.has(tok)) {
      out.push(EN2AR[tok]); i++; continue;
    }
    const fn = (DATA.fn_en2ar || {})[tok];
    if (fn !== undefined) { if (fn) out.push(fn); i++; continue; }
    if (tok === "brother") { out.push("أخ"); i++; continue; }

    out.push(tok); unknown.push(tok); i++;
  }

  if (ambiguous) notes.push("تنبيه غموض: «uncle» لا تحدّد الجملةُ جهةَ القرابة (عمّ أم خال)؛ عُرضت الصيغة الافتراضية مع تعليم الغموض بدل إخفائه.");
  if (hasUncle && side) notes.push(`حُسمت جهة القرابة من السياق («${side}») فاختير ${side === "mother" ? "«خال»" : "«عم»"}.`);
  if (unknown.length) notes.push("كلمات خارج المعجم نُقلت كما هي: " + unknown.join("، "));
  return { text: out.join(" "), notes };
}

/* ---------------- الترجمة AR -> EN ---------------- */
const AR_FN = { "في": "in", "مع": "with", "تحت": "under", "قرب": "near", "كل": "every", "هو": "is", "من": "from" };
function translateArEn(text) {
  const raw = tokenizeAr(text);
  const tokens = raw.map(normAr);
  const notes = [], unknown = [];
  const out = [];
  let i = 0;
  const AM = normAr("عم"), KHAL = normAr("خال"), AKH = normAr("أخ");
  const AB = normAr("أب"), OM = normAr("أم");
  const YUJAD = normAr("يوجد");

  // نمط: العم/الخال هو أخ الأب/الأم
  if ((tokens.includes(AM) || tokens.includes(KHAL)) && tokens.includes(AKH)) {
    const side = tokens.includes(OM) ? "mother" : "father";
    out.push("uncle", "is", "the", "brother", "of", "the", side);
    notes.push("الإنجليزية تدمج «عم» و«خال» في uncle واحد — التمييز العربي فُقد في هذا الاتجاه (كلفة منقولة إلى السياق).");
    const sideIdx = Math.max(tokens.indexOf(AB), tokens.indexOf(OM));
    i = sideIdx >= 0 ? sideIdx + 1 : tokens.length;
  }

  let bareNext = false; // بعد يوجد: الاسم بلا the
  while (i < tokens.length) {
    const tok = tokens[i];
    let p = matchPhrase(tokens, i, PLACES_AR);
    if (p >= 0) { out.push(...DATA.places[p][0].split(" ")); i += PLACES_AR[p].length; bareNext = false; continue; }
    p = matchPhrase(tokens, i, TIMES_AR);
    if (p >= 0) { out.push(...DATA.times[p][0].split(" ")); i += TIMES_AR[p].length; bareNext = false; continue; }

    if (tok === YUJAD && i === 0) { out.push("there", "is", "a"); bareNext = true; i++; continue; }
    // NOUN + ADJ
    if (AR_NOUN.has(tok) && AR_ADJ.has(tokens[i + 1])) {
      const nounEn = AR2EN[tok], adjEn = AR2EN[tokens[i + 1]];
      if (bareNext) out.push(adjEn, nounEn); else out.push("the", adjEn, nounEn);
      bareNext = false; i += 2; continue;
    }
    if (tok === AM || tok === KHAL) {
      out.push("uncle");
      notes.push("«عم/خال» تُرجمتا إلى uncle العام — الجهة لا تُحسم إلا بسياق إضافي.");
      bareNext = false; i++; continue;
    }
    if (AR_NOUN.has(tok)) {
      const en = AR2EN[tok];
      if (bareNext) out.push(en); else out.push("the", en);
      bareNext = false; i++; continue;
    }
    if (AR_VERB.has(tok)) { out.push(AR2EN[tok]); bareNext = false; i++; continue; }
    if (AR_ADJ.has(tok)) { out.push(AR2EN[tok]); bareNext = false; i++; continue; }
    if (tok === normAr("على")) { out.push("on"); bareNext = false; i++; continue; }
    if (tok === normAr("إلى")) { out.push("to"); bareNext = false; i++; continue; }
    if (AR_FN[tok]) { out.push(AR_FN[tok]); bareNext = false; i++; continue; }
    out.push(raw[i]); unknown.push(raw[i]); bareNext = false; i++;
  }
  if (unknown.length) notes.push("كلمات خارج المعجم نُقلت كما هي: " + unknown.join("، "));
  return { text: out.join(" "), notes };
}

/* ---------------- واجهة المترجم ---------------- */
function setDirection(dir) {
  direction = dir;
  $("dirEnAr").classList.toggle("active", dir === "en_ar");
  $("dirArEn").classList.toggle("active", dir === "ar_en");
  if (dir === "en_ar") {
    $("inputLabel").textContent = "النص الإنجليزي";
    $("inputText").placeholder = "the big cat runs fast in the garden today";
  } else {
    $("inputLabel").textContent = "النص العربي";
    $("inputText").placeholder = "السلحفاة بطيء يمشي في الحديقة اليوم";
  }
  $("outputText").textContent = "—";
  $("translatorNotes").hidden = true;
}
function doTranslate() {
  const text = $("inputText").value.trim();
  if (!text) { $("outputText").textContent = "اكتب جملة أولًا…"; return; }
  const res = direction === "en_ar" ? translateEnAr(text) : translateArEn(text);
  $("outputText").textContent = res.text || "—";
  const notesBox = $("translatorNotes");
  if (res.notes.length) {
    notesBox.hidden = false;
    notesBox.innerHTML = res.notes.map(n => `<div>• ${n}</div>`).join("");
  } else notesBox.hidden = true;
}
function loadExample(text, dir) {
  setDirection(dir);
  $("inputText").value = text;
  doTranslate();
  document.getElementById("translator").scrollIntoView({ behavior: "smooth" });
}

/* ---------------- renders ---------------- */
const pct = (x) => x === null || x === undefined ? "—" : Math.round(x * 100) + "%";
function barRow(label, value, kind) {
  const w = Math.max(0, Math.min(100, value * 100));
  return `<div class="bar-row">
    <div class="bar-head"><span class="bar-label">${label}</span><span class="bar-val">${pct(value)}</span></div>
    <div class="bar-track"><div class="bar-fill ${kind}" style="width:${w}%"></div></div>
  </div>`;
}
function kindFor(v) { return v >= 0.8 ? "good" : (v >= 0.45 ? "mid" : "loss"); }

function renderExperiments() {
  const m1 = DATA.metrics001 || {};
  $("statP1EnAr").textContent = m1.en_ar ? pct(m1.en_ar.p1) : "—";
  $("statP1ArEn").textContent = m1.ar_en ? pct(m1.ar_en.p1) : "—";
  $("statConcepts").textContent = DATA.concepts.length;
  const sm = DATA.sentence_metrics || {};
  if (sm.en_ar) $("statLoss").textContent = sm.en_ar.vector_baseline.semantic_loss.toFixed(2);

  let h = "";
  if (m1.en_ar) {
    h += barRow("EN←AR : P@1", m1.en_ar.p1, kindFor(m1.en_ar.p1));
    h += barRow("EN←AR : P@5", m1.en_ar.p5, kindFor(m1.en_ar.p5));
    h += barRow("AR←EN : P@1", m1.ar_en.p1, kindFor(m1.ar_en.p1));
    h += barRow("AR←EN : P@5", m1.ar_en.p5, kindFor(m1.ar_en.p5));
    h += barRow("Loss (EN←AR)", m1.loss_en_ar, "loss");
    h += barRow("Loss (AR←EN)", m1.loss_ar_en, "loss");
  }
  if (m1.per_domain) {
    h += `<p class="exp-sub" style="margin-top:16px"><b>P@1 بحسب المجال (EN←AR):</b></p>`;
    for (const [dom, m] of Object.entries(m1.per_domain)) {
      h += barRow(dom, m.p1, kindFor(m.p1));
    }
  }
  $("bars001").innerHTML = h || "<p>البيانات غير متاحة حاليًا.</p>";

  let h2 = "";
  if (sm.en_ar) {
    h2 += barRow("EN←AR إطاري — دقة الخانات", sm.en_ar.frame.slot_accuracy, "good");
    h2 += barRow("EN←AR متجهي — دقة الخانات", sm.en_ar.vector_baseline.slot_accuracy, kindFor(sm.en_ar.vector_baseline.slot_accuracy));
    h2 += barRow("AR←EN إطاري — دقة الخانات", sm.ar_en.frame.slot_accuracy, "good");
    h2 += barRow("AR←EN متجهي — دقة الخانات", sm.ar_en.vector_baseline.slot_accuracy, kindFor(sm.ar_en.vector_baseline.slot_accuracy));
    h2 += barRow("Loss الدلالي متجهي (EN←AR)", sm.en_ar.vector_baseline.semantic_loss, "loss");
  }
  $("bars002").innerHTML = h2 || "<p>البيانات غير متاحة حاليًا.</p>";

  const e3 = DATA.exp003 || {};
  let h3 = "";
  if (e3.seed_curve) {
    h3 += `<p class="exp-sub"><b>منحنى البذرة (EN←AR):</b></p>`;
    for (const r of e3.seed_curve) {
      h3 += barRow(`بذرة ${r.seed_size} زوجًا`, r.p1_mean, kindFor(r.p1_mean));
    }
  }
  if (e3.corpus_curve) {
    h3 += `<p class="exp-sub" style="margin-top:14px"><b>منحنى المدونة (EN←AR):</b></p>`;
    for (const r of e3.corpus_curve) {
      h3 += barRow(`مدونة ${Math.round(r.fraction * 100)}%`, r.p1_en_ar, kindFor(r.p1_en_ar));
    }
  }
  $("bars003").innerHTML = h3 || "<p>البيانات غير متاحة حاليًا.</p>";
  if (e3.asymmetry && e3.asymmetry.index !== undefined) {
    $("taiVal").textContent = e3.asymmetry.index.toFixed(3);
  }

  const e4 = DATA.exp004 || {};
  let h4 = "";
  if (e4.word) {
    const w = e4.word;
    h4 += barRow("EN←AR مباشر P@1", w.en_ar.direct.p1, kindFor(w.en_ar.direct.p1));
    h4 += barRow("EN←AR عبر بازليّة (منفصل)", w.en_ar.chain_discrete.p1, kindFor(w.en_ar.chain_discrete.p1));
    h4 += barRow("EN←AR عبر بازليّة (متصل)", w.en_ar.chain_continuous.p1, kindFor(w.en_ar.chain_continuous.p1));
    h4 += barRow("AR←EN مباشر P@1", w.ar_en.direct.p1, kindFor(w.ar_en.direct.p1));
    h4 += barRow("AR←EN عبر بازليّة (منفصل)", w.ar_en.chain_discrete.p1, kindFor(w.ar_en.chain_discrete.p1));
    h4 += barRow("AR←EN عبر بازليّة (متصل)", w.ar_en.chain_continuous.p1, kindFor(w.ar_en.chain_continuous.p1));
  }
  if (e4.sentence) {
    h4 += `<p class="exp-sub" style="margin-top:14px"><b>جمل عبر البازليّة (دقة خانات):</b></p>`;
    h4 += barRow("EN←AR سلسلة جمل", e4.sentence.en_ar.chain_slot_accuracy, kindFor(e4.sentence.en_ar.chain_slot_accuracy));
    h4 += barRow("AR←EN سلسلة جمل", e4.sentence.ar_en.chain_slot_accuracy, kindFor(e4.sentence.ar_en.chain_slot_accuracy));
  }
  $("bars004").innerHTML = h4 || "<p>البيانات غير متاحة حاليًا.</p>";
  if (e4.expected_bits !== undefined) $("bitsVal").textContent = e4.expected_bits.toFixed(3);
}

const DOMAIN_AR = { animal: "حيوانات", food: "طعام", drink: "مشروبات", nature: "طبيعة",
  family: "عائلة", home: "بيت/مدرسة", body: "جسد", verb: "فعل", adj: "صفة" };

function renderLexicon(filter = "") {
  const q = filter.trim().toLowerCase();
  const body = $("lexiconBody");
  let shown = 0;
  let html = "";
  for (const c of DATA.concepts) {
    const hay = `${c.en} ${c.ar} ${c.ar_norm} ${c.vector_top1_ar || ""}`.toLowerCase();
    if (q && !hay.includes(q)) continue;
    shown++;
    const badge = c.vector_top1_ar === null ? `<span class="badge">—</span>`
      : (c.vector_correct ? `<span class="badge ok">مطابقة</span>` : `<span class="badge no">مختلفة</span>`);
    html += `<tr>
      <td dir="ltr">${c.en}</td><td>${c.ar}</td><td>${DOMAIN_AR[c.domain] || c.domain}</td>
      <td>${c.vector_top1_ar || "—"}</td><td>${badge}</td></tr>`;
  }
  body.innerHTML = html || `<tr><td colspan="5" style="text-align:center">لا نتائج مطابقة</td></tr>`;
  $("lexiconCount").textContent = `عرض ${shown} من ${DATA.concepts.length} مفهومًا`;
}

function renderExamples() {
  const wrap = $("exampleChips");
  wrap.innerHTML = "";
  for (const ex of DATA.examples.slice(0, 8)) {
    const btn = document.createElement("button");
    btn.type = "button";
    if (ex.en) { btn.textContent = ex.en; btn.onclick = () => loadExample(ex.en, "en_ar"); }
    else { btn.textContent = ex.ar; btn.onclick = () => loadExample(ex.ar, "ar_en"); }
    wrap.appendChild(btn);
  }
}

/* ---------------- init ---------------- */
async function init() {
  try {
    const res = await fetch("data.json");
    if (!res.ok) throw new Error("data.json " + res.status);
    DATA = await res.json();
  } catch (e) {
    $("outputText").textContent = "تعذّر تحميل بيانات التطبيق (data.json). شغّل التطبيق عبر خادم ويب.";
    return;
  }
  buildMaps();
  renderExperiments();
  renderLexicon();
  renderExamples();

  $("dirEnAr").onclick = () => setDirection("en_ar");
  $("dirArEn").onclick = () => setDirection("ar_en");
  $("translateBtn").onclick = doTranslate;
  $("inputText").addEventListener("keydown", (e) => {
    if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) doTranslate();
  });
  $("lexiconSearch").addEventListener("input", (e) => renderLexicon(e.target.value));
  document.querySelectorAll("[data-example]").forEach(el => {
    el.addEventListener("click", () => loadExample(el.dataset.example, el.dataset.dir));
  });

  // مثال افتراضي عند الفتح
  $("inputText").value = "the big cat runs fast in the garden today";
  doTranslate();
}
init();
