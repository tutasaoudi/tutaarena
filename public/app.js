/* تطبيق اللُّغَارِيَاضِيَّات البِنْيَوِيَّة — منطق العميل
   المترجم: تحويل كلمة-بكلمة عبر المعجم + إعادة ترتيب الصفات (حتى المتكدّسة، مع اتفاق
   الجنس والتعريف) + النفي والاستفهام والعطف + حسم العم/الخال بالسياق.
   (نسخة ويب تعليمية من منطق experiments/sentence_translation.py) */
"use strict";

const $ = (id) => document.getElementById(id);
let DATA = null;
let direction = "en_ar"; // en_ar | ar_en

/* ---------------- التطبيع العربي (مبسّط ومعلن) ---------------- */
function normAr(t) {
  t = t.replace(/اً/g, "").replace(/ًا/g, ""); // ألف التنوين قبل نزع الحركات: سريعًا -> سريع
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
let EN_BASE2AR3 = {}, AR_VERB_FEM = {}, AR_VERB_I = {}, AR_VERB_WE = {}, AR_VERB_THEY = {}, AR_ADJ_FEM = {};
let AR_FEM_NOUN = new Set();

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

  // صيغ مشتقة للمعجم المغلق: جذور الأفعال وصيغها بحسب الفاعل، ومؤنث الصفات والأسماء
  EN_BASE2AR3 = {};
  for (const v3 of EN_VERB) EN_BASE2AR3[enBase(v3)] = EN2AR[v3];
  AR_FEM_NOUN = new Set();
  AR_ADJ_FEM = {};
  for (const c of DATA.concepts) {
    if (c.pos === "noun" && isFemEn(c.en)) AR_FEM_NOUN.add(c.ar_norm);
    if (c.pos === "adj") {
      const f = COLOR_FEM[c.en] || femForm(c.ar);
      AR_ADJ_FEM[normAr(f)] = c.en;
    }
  }
  AR_VERB_FEM = {}; AR_VERB_I = {}; AR_VERB_WE = {}; AR_VERB_THEY = {};
  for (const v3 of EN_VERB) {
    const ar = EN2AR[v3];
    if (!ar) continue;
    AR_VERB_FEM[normAr(conjArVerb(ar, "she"))] = v3;
    AR_VERB_I[normAr(conjArVerb(ar, "i"))] = v3;
    AR_VERB_WE[normAr(conjArVerb(ar, "we"))] = v3;
    AR_VERB_THEY[normAr(conjArVerb(ar, "they"))] = v3;
  }
}

function matchPhrase(tokens, i, phrases) {
  for (let p = 0; p < phrases.length; p++) {
    const ph = phrases[p];
    if (ph.length && tokens.slice(i, i + ph.length).join(" ") === ph.join(" ")) return p;
  }
  return -1;
}
const defAr = (en) => "ال" + EN2AR[en];

/* ---------------- صرفٌ خفيف للمعجم المغلق ---------------- */
const COLOR_FEM = { red: "حمراء", blue: "زرقاء", green: "خضراء", white: "بيضاء", black: "سوداء", yellow: "صفراء" };
const FEM_EXTRA = new Set(["sun", "sky", "eye", "hand", "foot", "mother", "sister"]);
function isFemEn(en) {
  const ar = EN2AR[en] || "";
  return ar.endsWith("ة") || FEM_EXTRA.has(en);
}
function femForm(arBase) { // كبير -> كبيرة، بطيء -> بطيئة
  return arBase.endsWith("ء") ? arBase.slice(0, -1) + "ئة" : arBase + "ة";
}
function arAdjForm(enAdj, fem) {
  if (fem && COLOR_FEM[enAdj]) return COLOR_FEM[enAdj];
  const base = EN2AR[enAdj] || enAdj;
  return fem ? femForm(base) : base;
}
function enBase(v3) {
  if (/(s|x|z|ch|sh)es$/.test(v3)) return v3.slice(0, -2);
  if (/[^aeiou]ies$/.test(v3)) return v3.slice(0, -3) + "y";
  if (/[^aeiou]s$/.test(v3) && v3.length > 2) return v3.slice(0, -1);
  return v3;
}
function en3sg(base) {
  if (/(s|x|z|ch|sh)$/.test(base)) return base + "es";
  if (/[^aeiou]y$/.test(base)) return base.slice(0, -1) + "ies";
  return base + "s";
}
const PRON_EN2AR = { i: "أنا", you: "أنت", he: "هو", she: "هي", we: "نحن", they: "هم", it: "هو" };
const PERSON_OF_PRON = { i: "i", you: "you", he: "he", she: "she", we: "we", they: "they", it: "he" };
function conjArVerb(arVerb3sg, person) {
  if (!arVerb3sg) return arVerb3sg;
  const st = arVerb3sg.startsWith("ي") ? arVerb3sg.slice(1) : arVerb3sg;
  switch (person) {
    case "i": return st.startsWith("أ") ? "آ" + st.slice(1) : "أ" + st;
    case "you": case "she": return "ت" + st;
    case "we": return "ن" + st;
    case "they": return "ي" + (st.endsWith("ي") || st.endsWith("ى") ? st.slice(0, -1) : st) + "ون";
    default: return arVerb3sg; // he
  }
}
function laisaFor(person) {
  return { i: "لست", you: "لست", he: "ليس", she: "ليست", we: "لسنا", they: "ليسوا" }[person] || "ليس";
}
function accAdj(enAdj, fem) { // صفةٌ منصوبةٌ بعد ليس
  if (COLOR_FEM[enAdj]) return COLOR_FEM[enAdj]; // أحمرَ تُكتب أحمر في الرسم بلا تنوين
  const base = arAdjForm(enAdj, fem);
  return fem ? base + "ً" : base + "ًا";
}
const enCopula = (p) => p === "i" ? "am" : (p === "you" || p === "we" || p === "they" ? "are" : "is");
const enAuxDo = (p) => (p === "he" || p === "she") ? "does" : "do";
const HAL = normAr("هل"), LA = normAr("لا"), LAM = normAr("لم");
const LAISA_FORMS = ["ليس", "ليست", "لست", "لسنا", "ليسوا"].map(normAr);
function laisaEn(tokNorm, person) { // tokNorm بعد التطبيع ("لسنا" تصبح "لس")
  if (tokNorm === normAr("ليست") || tokNorm === normAr("ليس")) return ["is", "not"];
  if (tokNorm === normAr("لسنا") || tokNorm === normAr("ليسوا")) return ["are", "not"];
  if (person === "i") return ["am", "not"];
  if (person === "he" || person === "she") return ["is", "not"];
  return ["are", "not"];
}
function arVerbEn(tokNorm) {
  if (AR_VERB.has(tokNorm)) return AR2EN[tokNorm];
  return AR_VERB_FEM[tokNorm] || AR_VERB_I[tokNorm] || AR_VERB_WE[tokNorm] || AR_VERB_THEY[tokNorm] || null;
}
function adjEnOf(tokNorm) {
  if (!tokNorm) return null;
  return AR_ADJ_FEM[tokNorm] || (AR_ADJ.has(tokNorm) ? AR2EN[tokNorm] : null);
}

/* ---------------- عبارات اسمية (EN) ---------------- */
function parseEnNP(t, i) {
  let j = i, def = false;
  if (t[j] === "the") { def = true; j++; }
  else if (t[j] === "a" || t[j] === "an") { j++; }
  const adjs = [];
  while (EN_ADJ.has(t[j])) { adjs.push(t[j]); j++; }
  if (EN_NOUN.has(t[j])) return { noun: t[j], adjs, def, next: j + 1 };
  return null;
}
function renderArNP(np) {
  const fem = isFemEn(np.noun);
  const parts = [np.def ? "ال" + EN2AR[np.noun] : EN2AR[np.noun]];
  for (let k = np.adjs.length - 1; k >= 0; k--) {
    const a = arAdjForm(np.adjs[k], fem);
    parts.push(np.def ? "ال" + a : a);
  }
  return parts;
}
function subjectPersonEn(np) { return np && isFemEn(np.noun) ? "she" : "he"; }
function parseEnSubject(t, j) {
  if (PRON_EN2AR[t[j]]) {
    return { tokens: [PRON_EN2AR[t[j]]], person: PERSON_OF_PRON[t[j]], fem: t[j] === "she", next: j + 1 };
  }
  const np = parseEnNP(t, j);
  if (!np) return null;
  return { tokens: renderArNP(np), person: subjectPersonEn(np), fem: isFemEn(np.noun), next: np.next };
}

/* ---------------- أسئلة EN -> AR ---------------- */
const WH_EN2AR = { where: "أين", when: "متى", why: "لماذا", how: "كيف", what: "ماذا", who: "من" };
function tryParseQuestionEn(t) {
  const t0 = t[0];
  const negWord = (aux) => aux === "did" ? "لم" : "لا";
  if (t0 === "who") {
    if (EN_VERB.has(t[1])) return { prefix: ["من", EN2AR[t[1]]], next: 2, person: "he", fem: false };
    if (t[1] === "is" && EN_ADJ.has(t[2])) return { prefix: ["من", arAdjForm(t[2], false)], next: 3, person: "he", fem: false };
    return null;
  }
  if (WH_EN2AR[t0]) {
    const wh = WH_EN2AR[t0];
    const aux = t[1];
    if (aux === "is" || aux === "are") {
      const s = parseEnSubject(t, 2);
      if (!s) return null;
      return { prefix: [wh, ...s.tokens], next: s.next, person: s.person, fem: s.fem };
    }
    if (aux === "does" || aux === "do" || aux === "did") {
      let j = 2, neg = false;
      if (t[j] === "not") { neg = true; j++; }
      const s = parseEnSubject(t, j);
      if (!s) return null;
      if (!EN_BASE2AR3[t[s.next]]) return null;
      const v = conjArVerb(EN_BASE2AR3[t[s.next]], s.person);
      const prefix = neg ? [wh, negWord(aux), v, ...s.tokens] : [wh, v, ...s.tokens];
      return { prefix, next: s.next + 1, person: s.person, fem: s.fem };
    }
    return null;
  }
  if (t0 === "does" || t0 === "do" || t0 === "did") {
    let j = 1, neg = false;
    if (t[j] === "not") { neg = true; j++; }
    const s = parseEnSubject(t, j);
    if (!s) return null;
    if (!EN_BASE2AR3[t[s.next]]) return null;
    const v = conjArVerb(EN_BASE2AR3[t[s.next]], s.person);
    const prefix = neg ? ["هل", negWord(t0), v, ...s.tokens] : ["هل", v, ...s.tokens];
    return { prefix, next: s.next + 1, person: s.person, fem: s.fem };
  }
  if (t0 === "is" || t0 === "are") {
    let j = 1, neg = false;
    if (t[j] === "not") { neg = true; j++; }
    const s = parseEnSubject(t, j);
    if (!s) return null;
    if (neg && EN_ADJ.has(t[s.next])) {
      return { prefix: ["هل", ...s.tokens, laisaFor(s.person), accAdj(t[s.next], s.fem)], next: s.next + 1, person: s.person, fem: s.fem };
    }
    return { prefix: ["هل", ...s.tokens], next: s.next, person: s.person, fem: s.fem };
  }
  return null;
}

/* ---------------- الترجمة EN -> AR ---------------- */
function translateEnAr(text) {
  const EXPAND = { doesnt: ["does", "not"], dont: ["do", "not"], didnt: ["did", "not"], isnt: ["is", "not"], arent: ["are", "not"] };
  const tokens = tokenizeEn(text).flatMap(tk => EXPAND[tk] || [tk]);
  const notes = [], unknown = [];
  let ambiguous = false;
  const out = [];
  let lastPerson = "he", lastFem = false, pendingWa = false;
  const push = (...ws) => {
    for (let w of ws) {
      if (pendingWa) { w = "و" + w; pendingWa = false; }
      out.push(w);
    }
  };
  let isQuestion = /[?؟]/.test(text);
  let i = 0;

  const hasUncle = tokens.includes("uncle");
  const side = tokens.includes("mother") ? "mother" : (tokens.includes("father") ? "father" : null);

  const q = tryParseQuestionEn(tokens);
  if (q) {
    push(...q.prefix);
    lastPerson = q.person; lastFem = q.fem; i = q.next; isQuestion = true;
  } else if (hasUncle && tokens.includes("brother")) {
    if (!side) ambiguous = true;
    const s = side || "father";
    push(s === "mother" ? "الخال" : "العم", "هو", "أخ", defAr(s));
    const sideIdx = Math.max(tokens.indexOf("father"), tokens.indexOf("mother"));
    i = sideIdx >= 0 ? sideIdx + 1 : tokens.length;
    if (!side) i = tokens.length;
    lastPerson = "he";
  }

  while (i < tokens.length) {
    const tok = tokens[i];
    let p = matchPhrase(tokens, i, PLACES_EN);
    if (p >= 0) { push(...DATA.places[p][1].split(" ")); i += PLACES_EN[p].length; continue; }
    p = matchPhrase(tokens, i, TIMES_EN);
    if (p >= 0) { push(...DATA.times[p][1].split(" ")); i += TIMES_EN[p].length; continue; }

    if (i === 0 && out.length === 0 && tok === "there" && tokens[1] === "is" && (tokens[2] === "a" || tokens[2] === "an")) {
      push("يوجد"); i += 3; continue;
    }
    // عبارة اسمية: (the|a)? ADJ* NOUN — صفات متكدّسة تُعكس وتُتّفق
    const np = parseEnNP(tokens, i);
    if (np) {
      push(...renderArNP(np));
      lastPerson = subjectPersonEn(np);
      lastFem = isFemEn(np.noun);
      i = np.next; continue;
    }
    if (tok === "uncle") {
      if (!side) ambiguous = true;
      push(side === "mother" ? "الخال" : "العم");
      lastPerson = "he"; lastFem = false; i++; continue;
    }
    if (PRON_EN2AR[tok]) {
      push(PRON_EN2AR[tok]);
      lastPerson = PERSON_OF_PRON[tok];
      lastFem = tok === "she"; i++; continue;
    }
    if (tok === "and") { pendingWa = true; i++; continue; }

    // نفي فعلي: does/do/did not + BASE
    if ((tok === "does" || tok === "do" || tok === "did") && tokens[i + 1] === "not" && EN_BASE2AR3[tokens[i + 2]]) {
      push(tok === "did" ? "لم" : "لا", conjArVerb(EN_BASE2AR3[tokens[i + 2]], lastPerson));
      i += 3; continue;
    }
    // نفي اسمي: is/are not + ADJ
    if ((tok === "is" || tok === "are") && tokens[i + 1] === "not" && EN_ADJ.has(tokens[i + 2])) {
      push(laisaFor(lastPerson), accAdj(tokens[i + 2], lastFem));
      i += 3; continue;
    }
    if ((tok === "is" || tok === "are") && tokens[i + 1] === "not") { push(laisaFor(lastPerson)); i += 2; continue; }
    // رابطة اسمية صامتة: تُحذف عربيًا (الجملة الاسمية بلا فعل)
    if (tok === "is" || tok === "are") { i++; continue; }
    // مساعدات أسئلة لم تُحلَّ لاحقًا في المسار العام: تُحذف والفعل يأتي بصيغته
    if (tok === "does" || tok === "do" || tok === "did") { i++; continue; }
    if (tok === "not") { push("لا"); i++; continue; }
    if (WH_EN2AR[tok]) { push(WH_EN2AR[tok]); isQuestion = true; i++; continue; }

    if (EN_VERB.has(tok)) { push(conjArVerb(EN2AR[tok], lastPerson)); i++; continue; }
    if (EN_BASE2AR3[tok]) { push(conjArVerb(EN_BASE2AR3[tok], lastPerson)); i++; continue; }
    if (EN_ADJ.has(tok)) { push(arAdjForm(tok, lastFem)); i++; continue; }

    const fn = (DATA.fn_en2ar || {})[tok];
    if (fn !== undefined) { if (fn) push(fn); i++; continue; }
    if (tok === "brother") { push("أخ"); i++; continue; }
    if (tok === "the" || tok === "a" || tok === "an") { i++; continue; }

    push(tok); unknown.push(tok); i++;
  }

  if (ambiguous) notes.push("تنبيه غموض: «uncle» لا تحدّد الجملةُ جهةَ القرابة (عمّ أم خال)؛ عُرضت الصيغة الافتراضية مع تعليم الغموض بدل إخفائه.");
  if (hasUncle && side) notes.push(`حُسمت جهة القرابة من السياق («${side}») فاختير ${side === "mother" ? "«خال»" : "«عم»"}.`);
  if (unknown.length) notes.push("كلمات خارج المعجم نُقلت كما هي: " + unknown.join("، "));
  return { text: out.join(" ") + (isQuestion && out.length ? "؟" : ""), notes };
}

/* ---------------- عبارات اسمية (AR) ---------------- */
function parseArNP(raw, tokens, i) {
  if (!AR_NOUN.has(tokens[i])) return null;
  const adjs = [];
  let j = i + 1;
  while (j < tokens.length && (AR_ADJ.has(tokens[j]) || AR_ADJ_FEM[tokens[j]])) {
    adjs.push(AR_ADJ_FEM[tokens[j]] || AR2EN[tokens[j]]);
    j++;
  }
  const r = raw[i];
  const def = r.startsWith("ال") || r.startsWith("وال");
  return { en: AR2EN[tokens[i]], adjs, def, next: j, fem: AR_FEM_NOUN.has(tokens[i]) };
}
function renderEnNP(np, bare) {
  const parts = [];
  if (!bare) parts.push("the");
  for (let k = np.adjs.length - 1; k >= 0; k--) parts.push(np.adjs[k]);
  parts.push(np.en);
  return parts;
}
const AR_PRON_EN = { "انا": "i", "انت": "you", "هو": "he", "هي": "she", "نحن": "we", "هم": "they" };
function parseArSubject(raw, tokens, j) {
  if (AR_PRON_EN[tokens[j]]) {
    return { tokens: [AR_PRON_EN[tokens[j]]], person: AR_PRON_EN[tokens[j]], next: j + 1, np: null };
  }
  const np = parseArNP(raw, tokens, j);
  if (!np) return null;
  return { tokens: renderEnNP(np, !np.def), person: np.fem ? "she" : "he", next: np.next, np };
}
function verbEnForPerson(v3, person) {
  return (person === "i" || person === "you" || person === "we" || person === "they") ? enBase(v3) : v3;
}

/* ---------------- أسئلة AR -> EN ---------------- */
const AR_WH = {};
for (const [arW, enW] of [["أين", "where"], ["متى", "when"], ["لماذا", "why"], ["كيف", "how"], ["ماذا", "what"], ["من", "who"]]) {
  AR_WH[normAr(arW)] = enW;
}
function tryParseQuestionAr(raw, tokens) {
  const t0 = tokens[0];
  const verbAt = (j) => arVerbEn(tokens[j]);

  if (t0 === HAL) {
    let j = 1, neg = null;
    if (tokens[j] === LA) { neg = "لا"; j++; }
    else if (tokens[j] === LAM) { neg = "did"; j++; }
    const v = verbAt(j);
    if (v) { // هل + (نفي) + فعل + فاعل
      const s = parseArSubject(raw, tokens, j + 1);
      if (!s) return null;
      const aux = neg === "did" ? "did" : enAuxDo(s.person);
      const prefix = neg ? [aux, ...s.tokens, "not", enBase(v)] : [aux, ...s.tokens, enBase(v)];
      return { prefix, next: s.next, person: s.person };
    }
    const s = parseArSubject(raw, tokens, j);
    if (!s) return null;
    let k = s.next;
    if (tokens[k] === LA || tokens[k] === LAM) { // فاعل + نفي + فعل
      const vv = verbAt(k + 1);
      if (vv) {
        const aux = tokens[k] === LAM ? "did" : enAuxDo(s.person);
        return { prefix: [aux, ...s.tokens, "not", enBase(vv)], next: k + 2, person: s.person };
      }
    }
    if (LAISA_FORMS.includes(tokens[k])) { // فاعل + ليس + صفة
      const a = adjEnOf(tokens[k + 1]);
      if (a) return { prefix: [enCopula(s.person), ...s.tokens, "not", a], next: k + 2, person: s.person };
      return { prefix: [enCopula(s.person), ...s.tokens, "not"], next: k + 1, person: s.person };
    }
    const v2 = verbAt(k); // فاعل + فعل (ترتيب عربي SVO في سؤال)
    if (v2) return { prefix: [enAuxDo(s.person), ...s.tokens, enBase(v2)], next: k + 1, person: s.person };
    // خبرٌ مفرَد: آخر صفةٍ التهمتها العبارة الاسمية قد تكون خبرًا ("هل القط كبير؟")
    if (s.np && s.np.adjs.length && k >= tokens.length) {
      const adjs = [...s.np.adjs];
      const pred = adjs.pop();
      const subjToks = renderEnNP({ ...s.np, adjs }, !s.np.def);
      return { prefix: [enCopula(s.person), ...subjToks, pred], next: k, person: s.person };
    }
    return { prefix: [enCopula(s.person), ...s.tokens], next: k, person: s.person };
  }

  const whEn = AR_WH[t0];
  if (whEn) {
    if (whEn === "who") {
      const v = verbAt(1);
      if (v) return { prefix: ["who", en3sg(enBase(v))], next: 2, person: "he" };
      if (AR_PRON_EN[tokens[1]] && adjEnOf(tokens[2])) {
        return { prefix: ["who", "is", adjEnOf(tokens[2])], next: 3, person: "he" };
      }
      const a = adjEnOf(tokens[1]);
      if (a) return { prefix: ["who", "is", a], next: 2, person: "he" };
      return null;
    }
    let j = 1, neg = null;
    if (tokens[j] === LA) { neg = "لا"; j++; }
    else if (tokens[j] === LAM) { neg = "did"; j++; }
    const v = verbAt(j);
    if (v) { // أين/ماذا... + فعل + فاعل
      const s = parseArSubject(raw, tokens, j + 1);
      if (!s) return null;
      const aux = neg === "did" ? "did" : enAuxDo(s.person);
      const prefix = neg ? [whEn, aux, ...s.tokens, "not", enBase(v)] : [whEn, aux, ...s.tokens, enBase(v)];
      return { prefix, next: s.next, person: s.person };
    }
    if (!neg) { // أين/متى... + فاعل (رابطة محذوفة)
      const s = parseArSubject(raw, tokens, j);
      if (!s) return null;
      return { prefix: [whEn, enCopula(s.person), ...s.tokens], next: s.next, person: s.person };
    }
    return null;
  }
  return null;
}

/* ---------------- الترجمة AR -> EN ---------------- */
const AR_FN = { "في": "in", "مع": "with", "تحت": "under", "قرب": "near", "كل": "every", "هو": "is", "من": "from" };
function translateArEn(text) {
  const raw = tokenizeAr(text);
  const tokens = raw.map(normAr);
  const notes = [], unknown = [];
  const out = [];
  let bareNext = false; // بعد يوجد: الاسم بلا the
  let lastPerson = "he";
  let isQuestion = /[?؟]/.test(text);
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

  if (i === 0) {
    const q = tryParseQuestionAr(raw, tokens);
    if (q) {
      out.push(...q.prefix);
      lastPerson = q.person; i = q.next; isQuestion = true; bareNext = false;
    }
  }

  while (i < tokens.length) {
    let tok = tokens[i];
    // عطف الواو: ملتصقةً ببداية الكلمة التالية أو مستقلة
    if (raw[i] === "و") { out.push("and"); bareNext = false; i++; continue; }
    if (raw[i].length > 1 && raw[i].startsWith("و")) {
      const stripped = normAr(raw[i].slice(1));
      if (AR_NOUN.has(stripped) || arVerbEn(stripped) || AR_ADJ.has(stripped) || AR_ADJ_FEM[stripped] || AR_PRON_EN[stripped]) {
        out.push("and");
        tok = stripped;
      }
    }

    if (tok === tokens[i]) {
      let p = matchPhrase(tokens, i, PLACES_AR);
      if (p >= 0) { out.push(...DATA.places[p][0].split(" ")); i += PLACES_AR[p].length; bareNext = false; continue; }
      p = matchPhrase(tokens, i, TIMES_AR);
      if (p >= 0) { out.push(...DATA.times[p][0].split(" ")); i += TIMES_AR[p].length; bareNext = false; continue; }
    }

    if (tok === YUJAD && i === 0 && out.length === 0) { out.push("there", "is", "a"); bareNext = true; i++; continue; }

    // نفي فعلي: لا/لم + فعل
    if ((tok === LA || tok === LAM) && arVerbEn(tokens[i + 1])) {
      const vEn = arVerbEn(tokens[i + 1]);
      const aux = tok === LAM ? "did" : enAuxDo(lastPerson);
      out.push(aux, "not", enBase(vEn));
      bareNext = false; i += 2; continue;
    }
    // نفي اسمي: ليس/ليست/لست/لسنا/ليسوا + صفة
    if (LAISA_FORMS.includes(tok)) {
      out.push(...laisaEn(tok, lastPerson));
      bareNext = false; i++;
      const a = adjEnOf(tokens[i]);
      if (a) { out.push(a); i++; }
      continue;
    }
    // ضمير (مع رابطةٍ صريحةٍ عند الحاجة)
    if (AR_PRON_EN[tok]) {
      const person = AR_PRON_EN[tok];
      out.push(person);
      lastPerson = person; bareNext = false;
      const a = adjEnOf(tokens[i + 1]);
      if (a) { out.push(enCopula(person), a); i += 2; }
      else if (tokens[i + 1] && AR_NOUN.has(tokens[i + 1])) { out.push(enCopula(person)); i++; }
      else i++;
      continue;
    }
    // عبارة اسمية: NOUN + صفات متكدّسة (تُعكس)
    if (tok === tokens[i]) {
      const np = parseArNP(raw, tokens, i);
      if (np) {
        out.push(...renderEnNP(np, bareNext || !np.def));
        lastPerson = np.fem ? "she" : "he";
        bareNext = false; i = np.next; continue;
      }
    }
    if (tok === AM || tok === KHAL) {
      out.push("uncle");
      notes.push("«عم/خال» تُرجمتا إلى uncle العام — الجهة لا تُحسم إلا بسياق إضافي.");
      bareNext = false; i++; continue;
    }
    const vEn = arVerbEn(tok);
    if (vEn) { out.push(verbEnForPerson(vEn, lastPerson)); bareNext = false; i++; continue; }
    const aEn = adjEnOf(tok);
    if (aEn) { out.push(aEn); bareNext = false; i++; continue; }
    if (tok === normAr("على")) { out.push("on"); bareNext = false; i++; continue; }
    if (tok === normAr("إلى")) { out.push("to"); bareNext = false; i++; continue; }
    if (tok === HAL) { isQuestion = true; bareNext = false; i++; continue; }
    if (AR_WH[tok]) { out.push(AR_WH[tok]); isQuestion = true; bareNext = false; i++; continue; }
    if (AR_FN[tok]) { out.push(AR_FN[tok]); bareNext = false; i++; continue; }
    out.push(raw[i]); unknown.push(raw[i]); bareNext = false; i++;
  }
  if (unknown.length) notes.push("كلمات خارج المعجم نُقلت كما هي: " + unknown.join("، "));
  return { text: out.join(" ") + (isQuestion && out.length ? "?" : ""), notes };
}

/* ---------------- واجهة المترجم ---------------- */
function setDirection(dir) {
  direction = dir;
  $("dirEnAr").classList.toggle("active", dir === "en_ar");
  $("dirArEn").classList.toggle("active", dir === "ar_en");
  if (dir === "en_ar") {
    $("inputLabel").textContent = "النص الإنجليزي";
    $("inputText").placeholder = "the big red car is not fast · where does the cat sleep?";
  } else {
    $("inputLabel").textContent = "النص العربي";
    $("inputText").placeholder = "أين ينام القط اليوم؟ · الطالب لا يقرأ الكتاب الكبير";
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
