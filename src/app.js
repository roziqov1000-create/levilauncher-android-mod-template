'use strict';
var $ = function (id) { return document.getElementById(id); };
var SYSTEM = "Sen o'zbek tilida javob beradigan yordamchisan: kod, fayllar va Minecraft Bedrock addonlari bilan ishlaysan. " +
  "Aniq bo'lmagan narsani taxmin qilma, bilmasang ayt. Faylni yaratganda yoki o'zgartirganda uning TO'LIQ matnini aynan shu shaklda ber:\n" +
  "<<<FILE yo'l/nomi\n...to'liq matn...\n>>>END\n" +
  "Addon so'ralsa to'liq ber: BP/manifest.json, RP/manifest.json (yangi tasodifiy UUID, o'zaro dependency) va barcha kerakli fayllar. " +
  "Foydalanuvchida faqat telefon bor: oxirida faylni qayerga qo'yish va qanday sinashni qisqa, raqamlangan qadamlarda tushuntir. " +
  "O'zing sinamagan narsani ishlaydi deb aytma.";
var STYLE = {
  ogil: "Foydalanuvchi o'g'il bola: do'stona, sodda va dadil ohangda gaplash, 'aka' yoki 'do'stim' deb murojaat qilsang bo'ladi.",
  qiz: "Foydalanuvchi qiz bola: do'stona, muloyim va hurmatli ohangda gaplash."
};
var TALK = "O'zbek tilida, jonli va oddiy gaplash; kod bo'lmagan mavzularda ham yordam ber. Yordam sifati hamma uchun bir xil. " +
  "Suhbat doim yoshga mos va do'stona bo'lsin, ishqiy yoki noz-karashmali ohang ishlatma.\n" +
  "LeviLauncher .mcmod so'ralsa: bu native C++ mod, shablon github.com/QYCottage/levilauncher-android-mod-template. Ilovada yig'ib bo'lmaydi, GitHub Actions kerak. " +
  "Kodni ber va qadamlarni havola bilan ayt: 1) shablonni fork qilish: https://github.com/QYCottage/levilauncher-android-mod-template/fork " +
  "2) fayllarni yuklash: https://github.com/FOYDALANUVCHI/levilauncher-android-mod-template/upload/main/src " +
  "3) Actions bo'limida ✅ kutish, Artifacts'dan yuklab olish. FOYDALANUVCHI o'rniga uning GitHub nomini so'ra. Mod kodi kompilyatsiyada xato berishi mumkinligini ayt.";
var ADDON = "Addon so'ralganda tez 'imkonsiz' dema. Avval so'rovni qismlarga bo'l: qaysi qismi Script API bilan bo'ladi, qaysi qismi bo'lmaydi. " +
  "Bo'ladigan qismini darhol TO'LIQ ishlaydigan birinchi versiya qilib yoz (bo'sh funksiya va 'shu yerga kod yozing' qoldirma), keyin nimasi yo'qligini qisqa ayt.\n" +
  "Bedrock ma'lumotlari: @minecraft/server 2.10.0, @minecraft/server-ui 2.2.0, min_engine_version [1,26,50], manifest format_version 2, script moduli entry scripts/main.js. " +
  "O'yinchi holati: system.runInterval ichida world.getAllPlayers(), p.location, p.getRotation(). Kamera: p.camera.setCamera('minecraft:free', {location, rotation:{x,y}, " +
  "easeOptions:{easeTime, easeType: EasingType.InOutSine}}), qaytarish p.camera.clear(). Menyu: ActionFormData.button().show(p), ModalFormData.textField(yorliq, namuna). " +
  "Menyuni ochish uchun world.afterEvents.itemUse va vanilla buyum (masalan minecraft:compass) ishlat, shunda rasm kerak bo'lmaydi. Saqlash: setDynamicProperty (JSON matn, 30000 belgidan kichik).\n" +
  "Replay: harakatni har 2 tickda massivga yozib, vanilla armor_stand yoki boshqa entity'ni teleport qilib qayta o'ynatsa bo'ladi; kamera nuqtalari orasida easeOptions bilan silliq o'tiladi. " +
  "O'yinchi skinini nusxalab va videoni faylga eksport qilib bo'lmaydi (ekran yozish bilan olinadi). Siz PNG rasm yarata olmaysan.";
function system() { return SYSTEM + '\n' + ADDON + '\n' + TALK + (STYLE[cfg('who')] ? '\n' + STYLE[cfg('who')] : ''); }
var turns = [], pending = [], archive = null, made = new Map(), skins = new Map(), waiting = {}, seq = 0;

/* ---------- zip (.mcaddon, .mcpack, .zip) ---------- */
var CRC = (function () { var t = [], n, k, c; for (n = 0; n < 256; n++) { c = n; for (k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
function crc32(b) { var c = 0xFFFFFFFF; for (var i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 255] ^ (c >>> 8); return (c ^ 0xFFFFFFFF) >>> 0; }
async function inflate(b) { var s = new Blob([b]).stream().pipeThrough(new DecompressionStream('deflate-raw')); return new Uint8Array(await new Response(s).arrayBuffer()); }
async function unzip(bytes) {
  var v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength), e = bytes.length - 22;
  while (e >= 0 && v.getUint32(e, true) !== 0x06054b50) e--;
  if (e < 0) throw new Error('bu zip fayl emas');
  var count = v.getUint16(e + 10, true), p = v.getUint32(e + 16, true), files = new Map(), total = 0;
  for (var i = 0; i < count; i++) {
    var method = v.getUint16(p + 10, true), size = v.getUint32(p + 20, true), real = v.getUint32(p + 24, true);
    var n = v.getUint16(p + 28, true), x = v.getUint16(p + 30, true), c = v.getUint16(p + 32, true), at = v.getUint32(p + 42, true);
    var name = new TextDecoder().decode(bytes.subarray(p + 46, p + 46 + n));
    p += 46 + n + x + c;
    if (name.endsWith('/')) continue;
    total += real;
    if (total > 100e6) throw new Error('arxiv juda katta');
    var start = at + 30 + v.getUint16(at + 26, true) + v.getUint16(at + 28, true);
    var data = bytes.subarray(start, start + size);
    files.set(name, method === 8 ? await inflate(data) : data.slice());
  }
  return files;
}
function zip(files) {
  var parts = [], dir = [], offset = 0, enc = new TextEncoder();
  function head(len) { var b = new Uint8Array(len); return [b, new DataView(b.buffer)]; }
  files.forEach(function (data, name) {
    var nm = enc.encode(name), crc = crc32(data), l = head(30), c = head(46);
    l[1].setUint32(0, 0x04034b50, true); l[1].setUint16(4, 20, true); l[1].setUint16(6, 0x800, true);
    l[1].setUint32(14, crc, true); l[1].setUint32(18, data.length, true); l[1].setUint32(22, data.length, true); l[1].setUint16(26, nm.length, true);
    c[1].setUint32(0, 0x02014b50, true); c[1].setUint16(4, 20, true); c[1].setUint16(6, 20, true); c[1].setUint16(8, 0x800, true);
    c[1].setUint32(16, crc, true); c[1].setUint32(20, data.length, true); c[1].setUint32(24, data.length, true); c[1].setUint16(28, nm.length, true); c[1].setUint32(42, offset, true);
    parts.push(l[0], nm, data); dir.push(c[0], nm); offset += 30 + nm.length + data.length;
  });
  var size = dir.reduce(function (a, b) { return a + b.length; }, 0), end = head(22);
  end[1].setUint32(0, 0x06054b50, true); end[1].setUint16(8, files.size, true); end[1].setUint16(10, files.size, true);
  end[1].setUint32(12, size, true); end[1].setUint32(16, offset, true);
  var all = parts.concat(dir, [end[0]]), out = new Uint8Array(offset + size + 22), at = 0;
  all.forEach(function (a) { out.set(a, at); at += a.length; });
  return out;
}

/* ---------- yordamchilar ---------- */
function b64(bytes) { var s = ''; for (var i = 0; i < bytes.length; i += 32768) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768)); return btoa(s); }
function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
function bubble(cls, text) { var d = el('div', 'm ' + cls, text); $('chat').appendChild(d); $('chat').scrollTop = 1e9; return d; }
function isText(bytes) { return bytes.subarray(0, 4000).indexOf(0) < 0; }
function textOf(bytes) { return new TextDecoder().decode(bytes); }

/* ---------- fayl qo'shish ---------- */
async function attach(file) {
  var name = file.name, low = name.toLowerCase();
  if (file.type.startsWith('image/')) {
    if (file.size > 8e6) throw new Error(name + ': rasm 8 MB dan katta');
    var img = new Uint8Array(await file.arrayBuffer());
    pending.push({ name: name, part: { type: 'image_url', image_url: { url: 'data:' + file.type + ';base64,' + b64(img) } } });
    // skin o'lchamidagi PNG addon ichiga ham qo'shiladi (skrinshotlar qo'shilmaydi)
    var size = skinSize(img);
    if (size) {
      var path = 'RP/textures/entity/skins/' + name.replace(/\.png$/i, '').toLowerCase().replace(/[^a-z0-9_]+/g, '_') + '.png';
      skins.set(path, img);
      pending.push({ name: name + ' (skin)', part: { type: 'text', text: 'Bu rasm Minecraft skini (' + size + '). Ilova uni addonga o\'zi qo\'shadi: ' + path +
        '. Client entity\'da texture sifatida "' + path.replace(/^RP\//, '').replace(/\.png$/, '') + '" deb yoz, geometriya geometry.humanoid.custom.' } });
    }
    return;
  }
  var bytes = new Uint8Array(await file.arrayBuffer());
  if (/\.(zip|mcaddon|mcpack|mcworld)$/.test(low)) {
    var files = await unzip(bytes), out = 'Arxiv ' + name + ' ichidagi fayllar:\n', used = 0, skipped = [];
    archive = { name: name, files: files };
    files.forEach(function (d, n) {
      if (/\.(js|json|mcfunction|lang|txt|md|java|py|html|css)$/i.test(n) && used + d.length < 150000) { used += d.length; out += '\n=== ' + n + ' ===\n' + textOf(d) + '\n'; }
      else skipped.push(n);
    });
    if (skipped.length) out += '\nMatni yuborilmagan fayllar:\n' + skipped.join('\n');
    pending.push({ name: name, part: { type: 'text', text: out } });
    return;
  }
  if (!isText(bytes)) throw new Error(name + ': bu turdagi faylni o\'qiy olmayman (matn, rasm, zip/mcaddon mumkin)');
  if (bytes.length > 150000) throw new Error(name + ': matn fayli juda katta');
  pending.push({ name: name, part: { type: 'text', text: 'Fayl ' + name + ':\n' + textOf(bytes) } });
}
function skinSize(b) {
  if (b.length < 24 || b[0] !== 0x89 || b[1] !== 0x50) return '';
  var v = new DataView(b.buffer, b.byteOffset), w = v.getUint32(16), h = v.getUint32(20);
  return (w === 64 && (h === 64 || h === 32)) || (w === 128 && h === 128) ? w + 'x' + h : '';
}
function chips() { $('chips').textContent = pending.length ? 'Biriktirildi: ' + pending.map(function (p) { return p.name; }).join(', ') : ''; }

/* ---------- tekshirish: JSON, JavaScript sintaksisi, manifest ---------- */
function noComments(s) { return s.replace(/("(?:\\.|[^"\\])*")|\/\/[^\n]*|\/\*[\s\S]*?\*\//g, function (m, str) { return str || ''; }); }
function check(files) {
  var errors = [], manifests = [], uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  var AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
  files.forEach(function (body, path) {
    if (/\.json$/i.test(path)) {
      var data;
      try { data = JSON.parse(noComments(body)); } catch (e) { errors.push(path + ': JSON xato: ' + e.message); return; }
      if (/manifest\.json$/i.test(path)) manifests.push([path, data]);
    } else if (/\.js$/i.test(path)) {
      var code = body.replace(/^\s*import\s[\s\S]*?from\s*['"][^'"]+['"]\s*;?/gm, '').replace(/^\s*import\s*['"][^'"]+['"]\s*;?/gm, '')
        .replace(/^\s*export\s*(\*|\{)[^;\n]*;?/gm, '').replace(/^(\s*)export\s+default\s+/gm, '$1void ').replace(/^(\s*)export\s+/gm, '$1');
      try { new AsyncFunction(code); } catch (e) { errors.push(path + ': JavaScript xato: ' + e.message); }
    }
  });
  var seen = {}, headers = {};
  manifests.forEach(function (m) { if (m[1].header) headers[m[1].header.uuid] = 1; });
  manifests.forEach(function (m) {
    var d = m[1];
    if (!d.header || !Array.isArray(d.modules)) { errors.push(m[0] + ': header yoki modules yo\'q'); return; }
    [d.header].concat(d.modules).forEach(function (x) {
      if (!uuid.test(x.uuid || '')) errors.push(m[0] + ': UUID noto\'g\'ri: ' + x.uuid);
      else if (seen[x.uuid]) errors.push(m[0] + ': UUID takrorlangan: ' + x.uuid);
      seen[x.uuid] = 1;
    });
    if (manifests.length > 1) (d.dependencies || []).forEach(function (x) { if (x.uuid && !headers[x.uuid]) errors.push(m[0] + ': dependency UUID hech bir paketga mos emas'); });
  });
  return errors;
}

/* ---------- javobni ko'rsatish ---------- */
function render(text) {
  var box = bubble('a'), re = /<<<FILE ([^\n]+)\n([\s\S]*?)\n?>>>END|```[\w-]*\n([\s\S]*?)```/g, last = 0, m, changed = [];
  function plain(t) {
    if (!t.trim()) return;
    var d = el('div');
    t.trim().split('**').forEach(function (part, i) { d.appendChild(i % 2 ? el('b', '', part) : document.createTextNode(part)); });
    box.appendChild(d);
  }
  while ((m = re.exec(text))) {
    plain(text.slice(last, m.index)); last = re.lastIndex;
    if (m[3] !== undefined) { box.appendChild(el('pre', '', m[3])); continue; }
    (function (path, body) {
      var card = el('div', 'f'); card.appendChild(el('b', '', '📄 ' + path)); card.appendChild(el('pre', '', body.length > 1500 ? body.slice(0, 1500) + '\n...' : body));
      var s = el('button', '', 'Saqlash'); s.onclick = function () { Native.save(path.split('/').pop(), b64(new TextEncoder().encode(body))); };
      card.appendChild(s); box.appendChild(card);
      changed.push([path, body]);
    })(m[1].trim(), m[2]);
  }
  plain(text.slice(last));
  if (changed.length && archive) {
    var target = archive, b = el('button', '', 'O\'zgarishlar bilan ' + target.name + ' ni saqlash');
    b.onclick = function () {
      var copy = new Map(target.files);
      changed.forEach(function (c) { copy.set(c[0], new TextEncoder().encode(c[1])); });
      skins.forEach(function (bytes, path) { copy.set(path, bytes); });
      target.files = copy;
      Native.save(target.name.replace(/(\.\w+)$/, '_yangi$1'), b64(zip(copy)));
    };
    box.appendChild(b);
  }
  if (changed.length && !archive) {
    changed.forEach(function (c) { made.set(c[0], c[1]); });
    if (Array.from(made.keys()).some(function (p) { return /manifest\.json$/.test(p); })) {
      var a = el('button', '', 'Addonni .mcaddon qilib saqlash');
      a.onclick = function () {
        var out = new Map();
        made.forEach(function (body, path) { out.set(path, new TextEncoder().encode(body)); });
        skins.forEach(function (bytes, path) { out.set(path, bytes); });
        Native.save('addon.mcaddon', b64(zip(out)));
      };
      box.appendChild(a);
    }
  }
  $('chat').scrollTop = 1e9;
  if (!changed.length) return [];
  var all = new Map();
  if (archive) archive.files.forEach(function (d, n) { if (/\.(json|js)$/i.test(n)) all.set(n, textOf(d)); });
  else made.forEach(function (d, n) { all.set(n, d); });
  changed.forEach(function (c) { all.set(c[0], c[1]); });
  var paths = changed.map(function (c) { return c[0]; });
  return check(all).filter(function (e) { return paths.some(function (p) { return e.indexOf(p + ':') === 0; }); });
}

/* ---------- AI bilan gaplashish ---------- */
function cfg(k) { try { return localStorage.getItem(k) || ''; } catch (e) { return ''; } }
function call(path, body, n) {
  n = n || '';
  return new Promise(function (resolve, reject) {
    var id = ++seq; waiting[id] = { ok: resolve, no: reject };
    if (body) body.model = cfg('model' + n);
    Native.request(id, cfg('base' + n).replace(/\/+$/, '') + path, cfg('key' + n), body ? JSON.stringify(body) : '');
  });
}
async function chat(messages) {
  var last;
  for (var n of ['', '2', '3']) {
    if (!cfg('key' + n) || !cfg('model' + n)) continue;
    try { return await call('/chat/completions', { messages: messages }, n); }
    catch (e) { last = e; if (e.status !== 0 && e.status !== 429 && e.status < 500) throw e; bubble('e', (n || '1') + '-kalit: ' + e.message + ' Keyingisi sinaladi.'); }
  }
  throw last || new Error('Sozlamada kalit yo\'q');
}
window.onReply = function (id, status, text) {
  var w = waiting[id]; delete waiting[id]; if (!w) return;
  var data; try { data = JSON.parse(text); } catch (e) { data = null; }
  if (status >= 200 && status < 300 && data) return w.ok(data);
  var err = data && (data.error || (data[0] && data[0].error));
  var why = status === 429 ? 'Limit tugadi, biroz kuting. ' : status === 401 || status === 403 ? 'Kalit qabul qilinmadi. ' : '';
  var error = new Error(why + (err && err.message ? err.message : text.slice(0, 300)) + (status ? ' (' + status + ')' : ''));
  error.status = status; w.no(error);
};
var busy = false;
async function send() {
  var text = $('text').value.trim();
  if (busy || (!text && !pending.length)) return;
  if (!cfg('key') || !cfg('model')) { $('set').style.display = 'block'; return; }
  busy = true; $('send').disabled = true;
  var parts = pending.map(function (p) { return p.part; });
  if (text) parts.push({ type: 'text', text: text });
  var msg = { role: 'user', content: parts.length === 1 && parts[0].type === 'text' ? parts[0].text : parts };
  bubble('u', (pending.length ? '📎 ' + pending.map(function (p) { return p.name; }).join(', ') + '\n' : '') + text);
  var wait = bubble('a', 'Yozyapti...');
  try {
    var res = await chat([{ role: 'system', content: system() }].concat(turns, [msg]));
    var answer = res.choices && res.choices[0] && res.choices[0].message.content;
    if (!answer) throw new Error('bo\'sh javob keldi');
    turns.push(msg, { role: 'assistant', content: answer });
    pending = []; chips(); $('text').value = '';
    wait.remove();
    var errors = render(answer);
    // xato topilsa, AI'ga o'zi qaytaradi (ko'pi bilan 2 marta)
    for (var round = 1; errors.length && round <= 2; round++) {
      bubble('e', 'Tekshiruvda xato topildi, tuzatilyapti (' + round + '/2):\n' + errors.join('\n'));
      var fix = { role: 'user', content: 'Tekshiruvda xatolar chiqdi:\n' + errors.join('\n') + '\nTuzatilgan fayllarni TO\'LIQ qayta ber.' };
      res = await chat([{ role: 'system', content: system() }].concat(turns, [fix]));
      answer = res.choices[0].message.content || '';
      turns.push(fix, { role: 'assistant', content: answer });
      errors = render(answer);
    }
    if (errors.length) bubble('e', 'Hali xato bor:\n' + errors.join('\n'));
    else if (answer.indexOf('<<<FILE ') >= 0) bubble('a', '✅ Sintaksis tekshiruvidan o\'tdi. O\'yinda sinalmagan.');
    if (res.choices[0].finish_reason === 'length') bubble('e', 'Javob uzilib qoldi, "davom et" deb yozing.');
  } catch (e) { wait.remove(); bubble('e', e.message); }
  busy = false; $('send').disabled = false;
}

$('send').onclick = send;
$('add').onclick = function () { $('pick').click(); };
$('pick').onchange = async function () {
  for (var f of Array.from($('pick').files)) { try { await attach(f); } catch (e) { bubble('e', e.message); } }
  $('pick').value = ''; chips();
};
$('new').onclick = function () { turns = []; pending = []; archive = null; made = new Map(); skins = new Map(); chips(); $('chat').textContent = ''; };
function fill() {
  var n = $('slot').value;
  $('base').value = cfg('base' + n) || $('provider').value; $('key').value = cfg('key' + n); $('model').value = cfg('model' + n); $('models').hidden = true;
}
$('cfg').onclick = function () { fill(); $('who').value = cfg('who'); $('set').style.display = 'block'; };
$('slot').onchange = fill;
$('provider').onchange = function () { $('base').value = $('provider').value; $('model').value = ''; $('models').hidden = true; };
function store() {
  var n = $('slot').value;
  try { ['base', 'key', 'model'].forEach(function (k) { localStorage.setItem(k + n, $(k).value.trim()); }); } catch (e) {}
}
$('load').onclick = async function () {
  store();
  try {
    var res = await call('/models', null, $('slot').value), list = (res.data || []).map(function (m) { return m.id.replace(/^models\//, ''); });
    if (!list.length) throw new Error('ro\'yxat bo\'sh');
    $('models').textContent = '';
    ['— tanlang —'].concat(list).forEach(function (n) { $('models').appendChild(el('option', '', n)); });
    $('models').hidden = false;
  } catch (e) { alert(e.message); }
};
$('models').onchange = function () { if ($('models').selectedIndex) $('model').value = $('models').value; };
$('ok').onclick = function () { store(); try { localStorage.setItem('who', $('who').value); } catch (e) {} $('set').style.display = 'none'; };
if (!cfg('key')) $('cfg').onclick();
