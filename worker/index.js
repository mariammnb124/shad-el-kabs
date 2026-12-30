// شد الكبس — control panel worker
// KV binding: WAQTI   |   secret: SESSION_SECRET

const APK_URL =
  "https://github.com/mariammnb124/shad-el-kabs/releases/latest/download/shad-el-kabs.apk";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const p = url.pathname;
    try {
      if (p === "/" || p === "/download") return pageDownload();
      if (p === "/admin") return pageAdmin();
      if (p === "/api/claim" && request.method === "POST") return apiClaim(request, env);
      if (p === "/api/login" && request.method === "POST") return apiLogin(request, env);
      if (p === "/api/logout") return apiLogout();
      if (p === "/api/me") return apiMe(request, env);
      if (p === "/api/config" && request.method === "GET") return apiGetConfig(url, env);
      if (p === "/api/config" && request.method === "POST") return apiSetConfig(request, env);
      if (p === "/api/report" && request.method === "POST") return apiReport(request, env);
      return new Response("Not found", { status: 404 });
    } catch (e) {
      return json({ ok: false, error: "server-error" }, 500);
    }
  },
};

/* ---------------- helpers ---------------- */

const enc = new TextEncoder();

function json(obj, status, cookie) {
  const headers = { "content-type": "application/json; charset=utf-8" };
  if (cookie) headers["set-cookie"] = cookie;
  return new Response(JSON.stringify(obj), { status: status || 200, headers });
}

function html(body) {
  return new Response(body, {
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" },
  });
}

function bytesToHex(b) {
  let s = "";
  for (let i = 0; i < b.length; i++) s += b[i].toString(16).padStart(2, "0");
  return s;
}

function hexToBytes(h) {
  const a = new Uint8Array(h.length / 2);
  for (let i = 0; i < a.length; i++) a[i] = parseInt(h.substr(i * 2, 2), 16);
  return a;
}

function randomHex(n) {
  const b = new Uint8Array(n);
  crypto.getRandomValues(b);
  return bytesToHex(b);
}

async function pbkdf2(password, saltHex) {
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, [
    "deriveBits",
  ]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt: hexToBytes(saltHex), iterations: 120000, hash: "SHA-256" },
    key,
    256
  );
  return bytesToHex(new Uint8Array(bits));
}

async function hmac(data, secret) {
  const key = await crypto.subtle.importKey(
    "raw",
    enc.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  return bytesToHex(new Uint8Array(sig)).slice(0, 32);
}

async function makeSession(email, env) {
  const exp = Date.now() + 30 * 86400000;
  const data = email + "|" + exp;
  const sig = await hmac(data, env.SESSION_SECRET || "dev-secret");
  const value = btoa(data) + "." + sig;
  return "ws=" + value + "; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=2592000";
}

async function readSession(request, env) {
  const cookie = request.headers.get("cookie") || "";
  const m = cookie.match(/(?:^|;\s*)ws=([^;]+)/);
  if (!m) return null;
  const raw = decodeURIComponent(m[1]);
  const i = raw.lastIndexOf(".");
  if (i < 0) return null;
  let data;
  try {
    data = atob(raw.slice(0, i));
  } catch (e) {
    return null;
  }
  const sig = raw.slice(i + 1);
  const expected = await hmac(data, env.SESSION_SECRET || "dev-secret");
  if (sig !== expected) return null;
  const parts = data.split("|");
  if (parts.length !== 2) return null;
  if (Number(parts[1]) < Date.now()) return null;
  return parts[0];
}

async function getDev(env, id) {
  const raw = await env.WAQTI.get("dev:" + id);
  return raw ? JSON.parse(raw) : null;
}

async function putDev(env, id, obj) {
  await env.WAQTI.put("dev:" + id, JSON.stringify(obj));
}

async function getUser(env, email) {
  const raw = await env.WAQTI.get("user:" + email.toLowerCase());
  return raw ? JSON.parse(raw) : null;
}

async function putUser(env, email, obj) {
  await env.WAQTI.put("user:" + email.toLowerCase(), JSON.stringify(obj));
}

function clampInt(v, lo, hi) {
  const n = Math.round(Number(v));
  if (!isFinite(n)) return lo;
  return Math.max(lo, Math.min(hi, n));
}

function validTime(t) {
  if (typeof t !== "string") return false;
  return /^([01]?[0-9]|2[0-3]):[0-5][0-9]$/.test(t.trim());
}

function cleanConfig(c) {
  c = c || {};
  return {
    enabled: !!c.enabled,
    dailyLimitMinutes: clampInt(c.dailyLimitMinutes, 0, 1440),
    lockAt: validTime(c.lockAt) ? String(c.lockAt).trim() : "",
    unlockAt: validTime(c.unlockAt) ? String(c.unlockAt).trim() : "",
    essentials: Array.isArray(c.essentials)
      ? c.essentials.filter((x) => typeof x === "string").slice(0, 300)
      : [],
    eyeRestIntervalMin: clampInt(c.eyeRestIntervalMin, 0, 720),
    eyeRestSeconds: clampInt(c.eyeRestSeconds, 5, 120),
    remoteManaged: true,
  };
}

/* ---------------- api ---------------- */

async function apiClaim(request, env) {
  const b = await request.json();
  const code = String(b.code || "").trim().toUpperCase();
  const email = String(b.email || "").trim().toLowerCase();
  const password = String(b.password || "");
  if (!email.includes("@") || password.length < 6) return json({ ok: false, error: "bad-input" }, 400);
  const parts = code.split("-");
  if (parts.length !== 2) return json({ ok: false, error: "bad-code" }, 400);
  const deviceId = parts[0].trim();
  const deviceKey = parts[1].trim();
  if (!deviceId || !deviceKey) return json({ ok: false, error: "bad-code" }, 400);

  const existingUser = await getUser(env, email);
  if (existingUser) return json({ ok: false, error: "user-exists" }, 409);

  const dev = (await getDev(env, deviceId)) || {
    key: deviceKey,
    config: null,
    report: null,
    email: null,
  };
  if (dev.key !== deviceKey) return json({ ok: false, error: "bad-code" }, 400);
  if (dev.email && dev.email !== email) return json({ ok: false, error: "device-taken" }, 409);

  const salt = randomHex(16);
  const hash = await pbkdf2(password, salt);
  await putUser(env, email, {
    email: email,
    salt: salt,
    hash: hash,
    devices: [deviceId],
    createdAt: Date.now(),
  });
  dev.email = email;
  dev.claimedAt = Date.now();
  await putDev(env, deviceId, dev);

  const cookie = await makeSession(email, env);
  return json({ ok: true, email: email }, 200, cookie);
}

async function apiLogin(request, env) {
  const b = await request.json();
  const email = String(b.email || "").trim().toLowerCase();
  const password = String(b.password || "");
  const user = await getUser(env, email);
  if (!user) return json({ ok: false, error: "bad-login" }, 401);
  const hash = await pbkdf2(password, user.salt);
  if (hash !== user.hash) return json({ ok: false, error: "bad-login" }, 401);
  const cookie = await makeSession(email, env);
  return json({ ok: true, email: email }, 200, cookie);
}

function apiLogout() {
  return json({ ok: true }, 200, "ws=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0");
}

async function apiMe(request, env) {
  const email = await readSession(request, env);
  if (!email) return json({ ok: false, error: "no-session" }, 401);
  const user = await getUser(env, email);
  if (!user) return json({ ok: false, error: "no-session" }, 401);
  const devices = [];
  for (const id of user.devices || []) {
    const dev = await getDev(env, id);
    devices.push({
      id: id,
      config: dev ? dev.config : null,
      report: dev ? dev.report : null,
    });
  }
  return json({ ok: true, email: email, devices: devices });
}

async function apiGetConfig(url, env) {
  const d = url.searchParams.get("d") || "";
  const k = url.searchParams.get("k") || "";
  if (!d || !k) return json({ ok: false, error: "bad-request" }, 400);
  let dev = await getDev(env, d);
  if (!dev) {
    // first contact from the phone before anyone claimed it
    dev = { key: k, config: null, report: null, email: null, createdAt: Date.now() };
    await putDev(env, d, dev);
  }
  if (dev.key !== k) return json({ ok: false, error: "bad-key" }, 403);
  return json({ ok: true, config: dev.config || null });
}

async function apiReport(request, env) {
  const url = new URL(request.url);
  const d = url.searchParams.get("d") || "";
  const k = url.searchParams.get("k") || "";
  if (!d || !k) return json({ ok: false, error: "bad-request" }, 400);
  let dev = await getDev(env, d);
  if (!dev) {
    dev = { key: k, config: null, report: null, email: null, createdAt: Date.now() };
    await putDev(env, d, dev);
  }
  if (dev.key !== k) return json({ ok: false, error: "bad-key" }, 403);
  let body = {};
  try {
    body = await request.json();
  } catch (e) {
    body = {};
  }
  dev.report = {
    usedMinutes: clampInt(body.usedMinutes, 0, 100000),
    locked: !!body.locked,
    apps: Array.isArray(body.apps) ? body.apps.slice(0, 400) : dev.report ? dev.report.apps : [],
    version: String(body.version || ""),
    at: Date.now(),
  };
  dev.lastSeen = Date.now();
  await putDev(env, d, dev);
  return json({ ok: true });
}

async function apiSetConfig(request, env) {
  const email = await readSession(request, env);
  if (!email) return json({ ok: false, error: "no-session" }, 401);
  const user = await getUser(env, email);
  if (!user) return json({ ok: false, error: "no-session" }, 401);
  const b = await request.json();
  const deviceId = String(b.deviceId || "");
  if (!(user.devices || []).includes(deviceId)) return json({ ok: false, error: "not-yours" }, 403);
  const dev = await getDev(env, deviceId);
  if (!dev) return json({ ok: false, error: "unknown-device" }, 404);
  dev.config = cleanConfig(b.config);
  await putDev(env, deviceId, dev);
  return json({ ok: true, config: dev.config });
}

/* ---------------- pages ---------------- */

const STYLE = `
:root{--sage:#A3B18A;--sage-d:#7C8B63;--terra:#D4A373;--cream:#F5F3EE;--ink:#3D3A34;--soft:#6B665C}
*{box-sizing:border-box}
body{margin:0;background:var(--cream);color:var(--ink);font-family:-apple-system,"Segoe UI",Tahoma,sans-serif;line-height:1.6}
.wrap{max-width:640px;margin:0 auto;padding:24px 18px 60px}
h1{font-size:26px;margin:0 0 4px}
h2{font-size:18px;margin:26px 0 8px;color:var(--sage-d)}
p,li{font-size:15px;color:var(--soft)}
.card{background:#fff;border-radius:16px;padding:18px;margin-top:16px;box-shadow:0 1px 3px rgba(0,0,0,.06)}
label{display:block;font-size:14px;color:var(--soft);margin-top:12px}
input[type=text],input[type=email],input[type=password],input[type=number]{width:100%;padding:10px 12px;border:1px solid #ddd8cd;border-radius:10px;font-size:16px;background:#fff;color:var(--ink)}
.row{display:flex;gap:10px}
.row>*{flex:1}
button{margin-top:16px;width:100%;padding:13px;border:0;border-radius:12px;background:var(--sage);color:var(--ink);font-size:16px;font-weight:600}
button.terra{background:var(--terra)}
button.ghost{background:transparent;border:1px solid #ddd8cd;color:var(--soft);font-weight:500}
.btn-link{display:block;text-align:center;text-decoration:none;margin-top:18px;padding:14px;border-radius:12px;background:var(--sage);color:var(--ink);font-weight:700;font-size:17px}
.apps{max-height:340px;overflow:auto;margin-top:8px;border:1px solid #eee9de;border-radius:12px;padding:8px}
.app{display:flex;align-items:center;gap:10px;padding:6px 4px;font-size:15px}
.app input{width:20px;height:20px}
.muted{font-size:13px;color:var(--soft)}
.err{color:#B3552F;font-size:14px;margin-top:10px}
.ok{color:#4F7A45;font-size:14px;margin-top:10px}
.pill{display:inline-block;padding:3px 10px;border-radius:99px;background:#EFEDE5;font-size:13px;color:var(--soft);margin-inline-start:6px}
`;

function pageDownload() {
  return html(`<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>شد الكبس</title><style>${STYLE}</style></head>
<body><div class="wrap">
<h1>شد الكبس</h1>
<p>تطبيق يحدد وقت الموبايل: يقيس الاستخدام، ويقفل الأبلكيشنز اللي مش أساسية لما الحد يخلص أو الساعة تعدّي، ويفكرك ترتاح شوية كل فترة.</p>
<a class="btn-link" href="${APK_URL}">نزّل التطبيق (APK)</a>
<div class="card">
<h2>التركيب</h2>
<ol>
<li>نزّلي الملف وافتحيه، ولو ظهر تحذير اختاري «السماح بالتسطيب من المصدر ده».</li>
<li>افتحي «شد الكبس» وادّي إذن «الوصول للاستخدام» من الزرار اللي جواه.</li>
<li>ادّي إذن «الرسم فوق الأبلكيشنز» (مهم عشان شاشة القفل تظهر).</li>
<li>فعّلي «خدمة إمكانية الوصول» من إعدادات الجهاز، واستثني التطبيق من توفير البطارية.</li>
<li>اختاري الأساسيات واضغطي «شغّلي الحماية»، وبعدها اكتبي كود الجهاز في صفحة التحكم.</li>
</ol>
<p class="muted">التطبيق مش قفل كامل للنظام: بيقفل الأبلكيشنز ويغطي الشاشة، والمكالمات والطوارئ شغالة دايمًا.</p>
</div>
<p class="muted" style="margin-top:22px"><a href="/admin">صفحة التحكم عن بعد</a></p>
</div></body></html>`);
}

function pageAdmin() {
  return html(`<!doctype html>
<html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>شد الكبس — التحكم</title><style>${STYLE}</style></head>
<body><div class="wrap">
<h1>شد الكبس</h1>
<p class="muted">صفحة الشخص اللي بيتحكم في الحدود عن بعد.</p>
<div id="app"></div>
</div>
<script>
var state = { me: null, device: null, apps: [] };

function el(id) { return document.getElementById(id); }

function post(path, body) {
  return fetch(path, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body)
  }).then(function (r) { return r.json(); });
}

function boot() {
  fetch('/api/me').then(function (r) { return r.json(); }).then(function (me) {
    if (me && me.ok) { state.me = me; renderPanel(); } else { renderAuth(); }
  });
}

function renderAuth() {
  el('app').innerHTML =
    '<div class="card">' +
      '<h2>أول مرة</h2>' +
      '<p class="muted">اكتب كود الجهاز اللي ظاهر في التطبيق، وإيميلك، وباسورد تختاره.</p>' +
      '<label>كود الجهاز</label><input type="text" id="c_code" placeholder="ABC123-XY7K9Q">' +
      '<label>الإيميل</label><input type="email" id="c_email">' +
      '<label>الباسورد (٦ حروف على الأقل)</label><input type="password" id="c_pass">' +
      '<button onclick="doClaim()">اربط الجهاز</button>' +
      '<div id="c_err" class="err"></div>' +
    '</div>' +
    '<div class="card">' +
      '<h2>دخول</h2>' +
      '<label>الإيميل</label><input type="email" id="l_email">' +
      '<label>الباسورد</label><input type="password" id="l_pass">' +
      '<button class="ghost" onclick="doLogin()">دخول</button>' +
      '<div id="l_err" class="err"></div>' +
    '</div>';
}

function doClaim() {
  post('/api/claim', {
    code: el('c_code').value, email: el('c_email').value, password: el('c_pass').value
  }).then(function (r) {
    if (r.ok) { boot(); } else { el('c_err').textContent = msg(r.error); }
  });
}

function doLogin() {
  post('/api/login', { email: el('l_email').value, password: el('l_pass').value })
    .then(function (r) {
      if (r.ok) { boot(); } else { el('l_err').textContent = msg(r.error); }
    });
}

function msg(code) {
  var m = {
    'bad-code': 'كود الجهاز مش صح.',
    'device-taken': 'الجهاز ده مربوط بحساب تاني.',
    'user-exists': 'الإيميل ده متسجل قبل كده، استخدم الدخول.',
    'bad-login': 'الإيميل أو الباسورد مش صح.',
    'bad-input': 'راجع البيانات.',
    'no-session': 'لازم تدخل تاني.'
  };
  return m[code] || 'حصل خطأ، جرب تاني.';
}

function renderPanel() {
  var dev = state.me.devices && state.me.devices[0];
  if (!dev) { el('app').innerHTML = '<div class="card">مفيش جهاز مربوط.</div>'; return; }
  state.device = dev;
  var c = dev.config || { enabled: false, dailyLimitMinutes: 0, lockAt: '', unlockAt: '', essentials: [], eyeRestIntervalMin: 0, eyeRestSeconds: 20 };
  var rep = dev.report || null;
  var apps = (rep && rep.apps) ? rep.apps : [];
  state.apps = apps;

  var h = '';
  h += '<div class="card">';
  h += '<div><b>' + state.me.email + '</b><span class="pill">' + dev.id + '</span></div>';
  if (rep) {
    h += '<p>استخدم النهاردة: <b>' + rep.usedMinutes + ' دقيقة</b>' + (rep.locked ? ' — <b>مقفول دلوقتي</b>' : '') + '</p>';
    h += '<p class="muted">آخر تحديث من الموبايل: ' + new Date(rep.at).toLocaleString('ar-EG') + '</p>';
  } else {
    h += '<p class="muted">الموبايل لسه ما بعتش بيانات. اتأكد إن التطبيق شغال ومتصل بالنت.</p>';
  }
  h += '<button class="ghost" onclick="doLogout()">خروج</button>';
  h += '</div>';

  h += '<div class="card">';
  h += '<h2>الحدود</h2>';
  h += '<label>الحد اليومي (ساعات ودقايق) — صفر يعني مقفول</label>';
  h += '<div class="row"><input type="number" id="f_h" min="0" max="24" value="' + Math.floor(c.dailyLimitMinutes / 60) + '">';
  h += '<input type="number" id="f_m" min="0" max="59" value="' + (c.dailyLimitMinutes % 60) + '"></div>';
  h += '<label>قفل من الساعة (فاضي = مقفول)</label><input type="text" id="f_lock" placeholder="22:30" value="' + (c.lockAt || '') + '">';
  h += '<label>فتح الساعة</label><input type="text" id="f_unlock" placeholder="07:00" value="' + (c.unlockAt || '') + '">';
  h += '<label>استراحة العين كل كام دقيقة (صفر = مقفولة)</label><input type="number" id="f_ri" min="0" max="720" value="' + (c.eyeRestIntervalMin || 0) + '">';
  h += '<label>مدة الاستراحة بالثواني</label><input type="number" id="f_rs" min="5" max="120" value="' + (c.eyeRestSeconds || 20) + '">';
  h += '<label style="margin-top:18px">الحماية شغالة</label>';
  h += '<div class="app"><input type="checkbox" id="f_on"' + (c.enabled ? ' checked' : '') + '><span>شغّل القفل على الموبايل</span></div>';
  h += '</div>';

  h += '<div class="card">';
  h += '<h2>الأساسيات</h2>';
  h += '<p class="muted">اللي مش متعلم عليه بيتقفل لما الحد يخلص. المكالمات والطوارئ مسموحة دايمًا.</p>';
  if (!apps.length) {
    h += '<p class="muted">قايمة الأبلكيشنز هتظهر أول ما الموبايل يبعت تحديث.</p>';
  } else {
    h += '<div class="apps" id="appsBox">';
    for (var i = 0; i < apps.length; i++) {
      var a = apps[i];
      var checked = c.essentials.indexOf(a.pkg) >= 0 ? ' checked' : '';
      h += '<label class="app"><input type="checkbox" class="appchk" value="' + a.pkg + '"' + checked + '><span>' + a.label + '</span></label>';
    }
    h += '</div>';
  }
  h += '</div>';

  h += '<button class="terra" onclick="doSave()">حفظ الحدود</button>';
  h += '<div id="s_res" class="ok"></div>';
  el('app').innerHTML = h;
}

function doSave() {
  var boxes = document.querySelectorAll('.appchk');
  var essentials = [];
  for (var i = 0; i < boxes.length; i++) if (boxes[i].checked) essentials.push(boxes[i].value);
  var cfg = {
    enabled: el('f_on').checked,
    dailyLimitMinutes: (parseInt(el('f_h').value || '0', 10) * 60) + parseInt(el('f_m').value || '0', 10),
    lockAt: el('f_lock').value.trim(),
    unlockAt: el('f_unlock').value.trim(),
    eyeRestIntervalMin: parseInt(el('f_ri').value || '0', 10),
    eyeRestSeconds: parseInt(el('f_rs').value || '20', 10),
    essentials: essentials
  };
  post('/api/config', { deviceId: state.device.id, config: cfg }).then(function (r) {
    if (r.ok) {
      el('s_res').textContent = 'اتحفظ. الموبايل هياخده في خلال ٥ دقايق.';
      state.device.config = r.config;
    } else {
      el('s_res').textContent = msg(r.error);
    }
  });
}

function doLogout() {
  fetch('/api/logout').then(function () { location.reload(); });
}

boot();
</script>
</body></html>`);
}
