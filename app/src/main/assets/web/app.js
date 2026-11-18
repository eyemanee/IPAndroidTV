'use strict';
/* IPAndroidTV alpha — fait par Eyemane — aymane.one */

const N = window.Native || {
  play: j => console.log('play', j), progress: () => '0', progressAll: () => '{}', clearProgress: () => {},
  showKeyboard: () => {}, hideKeyboard: () => {}, exit: () => {}, buildNumber: () => 0, versionName: () => 'dev',
  device: () => 'tv', installUpdate: u => window.open(u), openUrl: u => window.open(u)
};
const REPO = 'eyemanee/IPAndroidTV';
const COLORS = ['#e50914', '#2f7de1', '#f2a516', '#1fa463', '#8b4fd8'];
const NOHDR = ['login', 'profiles', 'pedit', 'accounts'];
const MAX_PROFILES = 5;
const MOB = document.documentElement.classList.contains('mob'); // édition mobile

/* ---------- Utilitaires ---------- */
const $ = (s, r) => (r || document).querySelector(s);
const $$ = (s, r) => Array.prototype.slice.call((r || document).querySelectorAll(s));
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const cssu = s => String(s || '').replace(/["'()\s]/g, c => '%' + ('0' + c.charCodeAt(0).toString(16).toUpperCase()).slice(-2));
const norm = s => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
const pad = n => (n < 10 ? '0' : '') + n;
const hm = t => { const d = new Date(t); return pad(d.getHours()) + ':' + pad(d.getMinutes()); };
const fmtT = ms => { const m = Math.floor(ms / 60000); return m >= 60 ? Math.floor(m / 60) + ' h ' + pad(m % 60) : m + ' min'; };
const initial = n => (String(n || '').trim()[0] || '?').toUpperCase();
const hash = s => { let h = 0; for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return (h >>> 0).toString(36); };
const b64 = s => { try { return decodeURIComponent(escape(atob(s))); } catch (e) { return s || ''; } };

const LS = {
  get(k, d) { try { const v = localStorage.getItem('v3.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('v3.' + k, JSON.stringify(v)); } catch (e) { toast('Stockage plein'); } },
  del(k) { localStorage.removeItem('v3.' + k); },
  delPrefix(p) { Object.keys(localStorage).forEach(k => { if (k.indexOf('v3.' + p) === 0) localStorage.removeItem(k); }); }
};

/* ---------- État ---------- */
const S = { accounts: [], accId: null, profId: null, prefs: LS.get('prefs', { fmt: 'ts', adult: false }), cache: {} };
const acc = () => S.accounts.find(a => a.id === S.accId) || null;
const isX = () => { const a = acc(); return !!a && a.type === 'xtream'; };
const profiles = () => LS.get('profiles:' + S.accId, []);
const saveProfiles = p => LS.set('profiles:' + S.accId, p);
const prof = () => profiles().find(p => p.id === S.profId) || null;
const pk = k => 'p:' + S.accId + ':' + S.profId + ':' + k;
const progPrefix = () => S.accId + ':' + S.profId + ':';
const progKey = id => progPrefix() + id;
const progAll = () => { try { return JSON.parse(N.progressAll(progPrefix()) || '{}'); } catch (e) { return {}; } };
const favs = () => LS.get(pk('fav'), []);
const hist = () => LS.get(pk('hist'), []);
const savePrefs = () => LS.set('prefs', S.prefs);
const hideAdult = () => !S.prefs.adult || !!(prof() && prof().kids);
const ADULT = /adult|xxx|\+ ?18|18 ?\+|porn|érotique|erotic/i;

/* ---------- Réseau (via le proxy natif) ---------- */
const px = u => '/proxy?u=' + encodeURIComponent(u);
async function getText(u) {
  const r = await fetch(px(u));
  if (!r.ok) throw new Error('Serveur injoignable (HTTP ' + r.status + ')');
  return r.text();
}
async function getJSON(u) {
  const t = await getText(u);
  try { return JSON.parse(t); } catch (e) { throw new Error('Réponse invalide du serveur'); }
}
const base = a => a.server.replace(/\/+$/, '');
function api(action, params) {
  const a = acc();
  let u = base(a) + '/player_api.php?username=' + encodeURIComponent(a.user) + '&password=' + encodeURIComponent(a.pass);
  if (action) u += '&action=' + action;
  const p = params || {};
  for (const k in p) u += '&' + k + '=' + encodeURIComponent(p[k]);
  return getJSON(u);
}
function cached(key, fn) {
  if (!S.cache[key]) { const p = fn(); S.cache[key] = p; p.catch(() => { if (S.cache[key] === p) delete S.cache[key]; }); }
  return S.cache[key];
}

/* ---------- Normalisation des données ---------- */
const nVod = s => ({ id: 'vod:' + s.stream_id, type: 'vod', sid: s.stream_id, title: s.name || '', poster: s.stream_icon || '',
  rating: s.rating_5based ? (+s.rating_5based * 2).toFixed(1) : (s.rating || ''), ext: s.container_extension || 'mp4', cat: String(s.category_id), added: +s.added || 0 });
const nSer = s => ({ id: 'series:' + s.series_id, type: 'series', sid: s.series_id, title: s.name || '', poster: s.cover || '',
  backdrop: (Array.isArray(s.backdrop_path) ? s.backdrop_path[0] : s.backdrop_path) || '', plot: s.plot || '', genre: s.genre || '',
  year: String(s.releaseDate || s.release_date || '').slice(0, 4), rating: s.rating || '', cat: String(s.category_id), added: +s.last_modified || 0 });
const nLive = s => ({ id: 'live:' + s.stream_id, type: 'live', sid: s.stream_id, title: s.name || '', poster: s.stream_icon || '', cat: String(s.category_id) });

function parseM3U(t) {
  const out = { live: [], vod: [], series: [] };
  let cur = null;
  t.split(/\r?\n/).forEach(raw => {
    const l = raw.trim();
    if (!l) return;
    if (l.indexOf('#EXTINF') === 0) {
      const at = k => { const m = l.match(new RegExp(k + '="([^"]*)"', 'i')); return m ? m[1] : ''; };
      const q = l.lastIndexOf('"'), c = l.indexOf(',', q + 1);
      cur = { title: (c >= 0 ? l.slice(c + 1) : '').trim() || at('tvg-name') || 'Sans nom', poster: at('tvg-logo'), cat: at('group-title') || 'Autres' };
    } else if (l[0] !== '#' && cur) {
      const type = /\/(movie|series)\//i.test(l) || /\.(mp4|mkv|avi)(\?|$)/i.test(l) ? 'vod' : 'live';
      out[type].push({ id: type + ':m' + hash(l), type, title: cur.title, poster: cur.poster, cat: cur.cat, url: l });
      cur = null;
    }
  });
  return out;
}
const m3u = () => cached('m3u', () => getText(acc().url).then(parseM3U));

async function cats(type) {
  let list;
  if (isX()) {
    const act = { live: 'get_live_categories', vod: 'get_vod_categories', series: 'get_series_categories' }[type];
    const r = await cached('cat:' + type, () => api(act));
    list = (Array.isArray(r) ? r : []).map(x => ({ id: String(x.category_id), name: x.category_name || '' }));
  } else {
    const d = await m3u();
    const names = [];
    d[type].forEach(i => { if (names.indexOf(i.cat) < 0) names.push(i.cat); });
    list = names.map(n => ({ id: n, name: n }));
  }
  return hideAdult() ? list.filter(c => !ADULT.test(c.name)) : list;
}
async function streams(type, catId) {
  if (isX()) {
    const act = { live: 'get_live_streams', vod: 'get_vod_streams', series: 'get_series' }[type];
    const r = await cached('st:' + type + ':' + (catId || 'all'), () => api(act, catId ? { category_id: catId } : null));
    return (Array.isArray(r) ? r : []).map({ live: nLive, vod: nVod, series: nSer }[type]);
  }
  const d = await m3u();
  return d[type].filter(i => !catId || i.cat === catId);
}
function vodInfo(it) {
  return cached('vi:' + it.sid, async () => {
    const r = await api('get_vod_info', { vod_id: it.sid });
    const i = (r && r.info) || {}, m = (r && r.movie_data) || {};
    return {
      plot: i.plot || i.description || '', genre: i.genre || '', year: String(i.releasedate || i.release_date || '').slice(0, 4) || it.year || '',
      rating: i.rating || it.rating || '', backdrop: (Array.isArray(i.backdrop_path) ? i.backdrop_path[0] : i.backdrop_path) || '',
      poster: it.poster || i.movie_image || '', dur: i.duration || '', cast: i.cast || '', ext: m.container_extension || it.ext
    };
  });
}
const seriesInfo = it => cached('si:' + it.sid, () => api('get_series_info', { series_id: it.sid }));
function epgNow(it) {
  return cached('epg:' + it.sid + ':' + Math.floor(Date.now() / 600000), async () => {
    const r = await api('get_short_epg', { stream_id: it.sid, limit: 3 });
    return ((r && r.epg_listings) || []).map(e => ({ title: b64(e.title), start: +e.start_timestamp * 1000, end: +e.stop_timestamp * 1000 }));
  });
}
function enrich(it) {
  if (!isX()) return Promise.resolve({});
  if (it.type === 'vod') return vodInfo(it);
  if (it.type === 'live') return epgNow(it).then(e => ({ epgNow: e }));
  return Promise.resolve({});
}
function normEps(E) {
  const eps = [];
  const groups = Array.isArray(E) ? E : Object.keys(E || {}).map(k => E[k]);
  groups.forEach(g => (Array.isArray(g) ? g : [g]).forEach(e => {
    if (!e || !e.id) return;
    const inf = e.info || {};
    eps.push({ id: e.id, season: +(e.season || 0), num: +(e.episode_num || 0), title: e.title || '', ext: e.container_extension || 'mp4',
      img: inf.movie_image || inf.cover_big || '', plot: inf.plot || '', dur: inf.duration || '' });
  }));
  eps.sort((a, b) => a.season - b.season || a.num - b.num);
  return eps;
}

/* ---------- Historique, Ma liste ---------- */
const slim = it => ({ id: it.id, type: it.type, sid: it.sid, title: it.title, poster: it.poster, ext: it.ext, url: it.url,
  backdrop: it.backdrop, genre: it.genre, year: it.year, rating: it.rating, plot: String(it.plot || '').slice(0, 400), cat: it.cat });
function addHist(it, extra) {
  const h = hist().filter(x => x.id !== it.id);
  h.unshift(Object.assign(slim(it), extra || {}, { t: Date.now() }));
  LS.set(pk('hist'), h.slice(0, 80));
}
const isFav = id => favs().some(f => f.id === id);
function toggleFav(it) {
  const f = favs(), on = f.some(x => x.id === it.id);
  LS.set(pk('fav'), on ? f.filter(x => x.id !== it.id) : [slim(it)].concat(f));
  toast(on ? 'Retiré de Ma liste' : 'Ajouté à Ma liste');
}
function continueItems() {
  const all = progAll();
  return hist().filter(h => h.type !== 'live').map(h => {
    const pr = h.type === 'vod' ? all[progKey(h.id)] : (h.ep ? all[progKey('ep:' + h.ep)] : null);
    if (!pr || !(pr.d > 0)) return null;
    const pct = pr.p / pr.d * 100;
    if (h.type === 'vod' && pct > 95) return null;
    return Object.assign({}, h, { prog: Math.max(3, Math.min(100, pct | 0)) });
  }).filter(Boolean).slice(0, 20);
}

/* ---------- Lecture ---------- */
const acPath = a => base(a);
function vodUrl(it) { if (it.url) return it.url; const a = acc(); return acPath(a) + '/movie/' + a.user + '/' + a.pass + '/' + it.sid + '.' + (it.ext || 'mp4'); }
function epUrl(e) { const a = acc(); return acPath(a) + '/series/' + a.user + '/' + a.pass + '/' + e.id + '.' + (e.ext || 'mp4'); }
function liveUrl(it) { if (it.url) return it.url; const a = acc(); return acPath(a) + '/live/' + a.user + '/' + a.pass + '/' + it.sid + '.' + (S.prefs.fmt === 'm3u8' ? 'm3u8' : 'ts'); }
function playLive(it, list) {
  let l = (list || []).filter(x => x.type === 'live');
  let i = l.findIndex(x => x.id === it.id);
  if (i < 0) { l = [it]; i = 0; }
  addHist(it);
  N.play(JSON.stringify({ live: true, index: i, items: l.map(x => ({ url: liveUrl(x), title: x.title, sub: '', key: '' })) }));
}
function playVod(it, resume) {
  addHist(it);
  N.play(JSON.stringify({ live: false, resume: resume, index: 0, items: [{ url: vodUrl(it), title: it.title, sub: '', key: progKey(it.id) }] }));
}
function playEp(ser, eps, i, resume) {
  addHist(ser, { ep: eps[i].id });
  N.play(JSON.stringify({ live: false, resume: resume, index: i, items: eps.map(e => ({
    url: epUrl(e), title: ser.title, sub: 'S' + e.season + ' E' + e.num + (e.title ? ' · ' + e.title : ''), key: progKey('ep:' + e.id) })) }));
}
function openItem(it, list) { if (it.type === 'live') playLive(it, list); else go('detail', it); }

/* ---------- Navigation à la télécommande ---------- */
let page = null, cur = null;
const stack = [];
const modalOpen = () => !$('#modal').classList.contains('hidden');

function lines() {
  const m = modalOpen();
  return $$('.line').filter(l => (m ? l.closest('#modal') : !l.closest('#modal')) && l.offsetParent !== null && l.querySelector('.f'));
}
function focus(el) {
  if (!el) return;
  if (cur && cur !== el) cur.classList.remove('focus');
  cur = el;
  el.classList.add('focus');
  const line = el.closest('.line');
  if (line && line.classList.contains('track')) {
    line._last = el;
    if (!MOB) line.style.transform = 'translateX(' + (-Math.max(0, el.offsetLeft - 48)) + 'px)';
  }
  if (el.classList.contains('card') && !MOB) showInfo(el);
  else if (el.closest('#view')) $$('.blk.act').forEach(b => b.classList.remove('act'));
  const sc = el.closest('.scroller');
  if (sc && !MOB) { const b = el.closest('.blk'); if (b && sc._onRow) sc._onRow(b); vscroll(sc, el); }
}
function offTop(e, sc) { let t = 0; while (e && e !== sc) { t += e.offsetTop; e = e.offsetParent; } return t; }
function vscroll(sc, el) {
  const tgt = el.closest('.blk') || el.closest('.line') || el;
  const vh = sc.parentNode.clientHeight;
  let y = sc._y || 0;
  const top = offTop(tgt, sc), bot = top + tgt.offsetHeight;
  if (sc.dataset.mode === 'top') y = top - 8;
  else if (top - 24 < y) y = top - 24;
  else if (bot + 24 > y + vh) y = bot + 24 - vh;
  y = Math.max(0, y);
  if (y !== sc._y) { sc._y = y; sc.style.transform = 'translateY(' + (-y) + 'px)'; }
}
function move(dir) {
  if (!cur || !document.body.contains(cur)) { const L = lines(); if (L[0]) focus($('.f', L[0])); return; }
  const line = cur.closest('.line');
  if (dir === 'left' || dir === 'right') {
    if (!line) return;
    const list = $$('.f', line);
    const n = list[list.indexOf(cur) + (dir === 'right' ? 1 : -1)];
    if (n) focus(n);
    return;
  }
  const L = lines();
  const t = L[L.indexOf(line) + (dir === 'down' ? 1 : -1)];
  if (!t) return;
  let el = null;
  if (t.classList.contains('track')) el = (t._last && t.contains(t._last)) ? t._last : $('.f', t);
  else {
    const r = cur.getBoundingClientRect(), cx = r.left + r.width / 2;
    let bd = 1e9;
    $$('.f', t).forEach(e => { const b = e.getBoundingClientRect(); const d = Math.abs(b.left + b.width / 2 - cx); if (d < bd) { bd = d; el = e; } });
  }
  focus(el);
}
function activate() {
  if (!cur) return;
  if (cur.tagName === 'INPUT') { cur.focus(); N.showKeyboard(); return; }
  if (cur._act) cur._act();
}

let okDown = 0, longDone = false;
document.addEventListener('keydown', e => {
  const kc = e.keyCode, ae = document.activeElement;
  if (ae && ae.tagName === 'INPUT') {
    if (kc === 13 || kc === 38 || kc === 40) {
      e.preventDefault(); ae.blur(); N.hideKeyboard();
      move(kc === 38 ? 'up' : 'down');
    }
    return;
  }
  if (kc >= 37 && kc <= 40) { e.preventDefault(); move(['left', 'up', 'right', 'down'][kc - 37]); return; }
  if (kc === 13 || kc === 23) {
    e.preventDefault();
    if (!okDown) { okDown = Date.now(); longDone = false; }
    else if (!longDone && Date.now() - okDown > 650) { longDone = true; if (cur && cur._long) cur._long(); }
    return;
  }
  if (kc === 27) { e.preventDefault(); back(); }
});
document.addEventListener('keyup', e => {
  if (e.keyCode === 13 || e.keyCode === 23) { if (okDown && !longDone) activate(); okDown = 0; longDone = false; }
});
document.addEventListener('click', e => { const f = e.target.closest('.f'); if (f) { focus(f); activate(); } });
// Mobile : appui long sur une affiche = ajouter/retirer de Ma liste
document.addEventListener('contextmenu', e => { const f = e.target.closest('.f'); if (f && f._long) { e.preventDefault(); f._long(); } });

/* ---------- Pages ---------- */
function render(name, arg, k) {
  if (!acc() && name !== 'login') { name = 'login'; arg = null; }
  else if (!S.profId && NOHDR.indexOf(name) < 0) { name = 'profiles'; arg = null; }
  page = { name: name, arg: arg };
  setAmb('');
  document.body.classList.toggle('nohdr', NOHDR.indexOf(name) >= 0 || !S.profId);
  $$('.nb').forEach(n => n.classList.toggle('on', n.dataset.page === name));
  const view = $('#view');
  view.innerHTML = '';
  view.scrollTop = 0;
  const v = document.createElement('div');
  v.className = 'pg';
  view.appendChild(v);
  if (cur) cur.classList.remove('focus');
  cur = null;
  const alive = () => v.parentNode === view;
  v.innerHTML = '<div class="msg">Chargement…</div>';
  Promise.resolve().then(() => PAGES[name](v, arg))
    .catch(e => { if (alive()) v.innerHTML = '<div class="msg">' + esc(e.message || e) + '<br><br><small>Vérifie ta connexion ou ton compte dans Réglages.</small></div>'; })
    .then(() => {
      if (!alive()) return;
      const t = (k && $$('.f', v).find(x => x.dataset.k === k)) || $('.f', v) || $('.nb.on') || $('#me');
      if (modalOpen()) $('#modal')._prev = t; else focus(t);
    });
}
function go(name, arg) {
  if (page) stack.push({ name: page.name, arg: page.arg, k: cur && cur.dataset.k });
  render(name, arg);
}
function back() {
  const ae = document.activeElement;
  if (ae && ae.tagName === 'INPUT') { ae.blur(); N.hideKeyboard(); return true; }
  if (modalOpen()) { closeModal(); return true; }
  if (stack.length) { const s = stack.pop(); render(s.name, s.arg, s.k); return true; }
  if (page && page.name === 'profiles' && page.arg && page.arg.manage) { render('profiles'); return true; }
  if (page && ['home', 'profiles', 'login'].indexOf(page.name) < 0 && S.profId) { render('home'); return true; }
  if (!MOB && page && page.name === 'home' && cur && !cur.closest('#top')) { focus($('.nb.on')); return true; }
  modal('Quitter IPAndroidTV ?', '', [['Quitter', () => N.exit()], ['Annuler']]);
  return true;
}
function mkScroller(v, mode, html) {
  v.innerHTML = '<div class="page"><div class="scroller" data-mode="' + mode + '">' + (html || '') + '</div></div>';
  return $('.scroller', v);
}
function btn(label, fn, cls) {
  const b = document.createElement('div');
  b.className = 'f btn' + (cls ? ' ' + cls : '');
  b.textContent = label;
  b._act = fn;
  return b;
}

/* ---------- Cartes & rangées ---------- */
function card(it, list) {
  const c = document.createElement('div');
  c.className = 'f card' + (it.type === 'live' ? ' ch' : '') + (it.poster ? '' : ' nopo');
  c.dataset.k = it.id;
  c._it = it;
  c.innerHTML = (it.poster ? '<img class="po" loading="lazy" src="' + esc(it.poster) + '" onerror="this.parentNode.classList.add(\'nopo\');this.remove()">' : '') +
    '<div class="bd"></div><div class="tt">' + esc(it.title) + '</div>' +
    (it.prog ? '<div class="pb"><i style="width:' + it.prog + '%"></i></div>' : '');
  c._act = () => openItem(it, list);
  c._long = () => toggleFav(it);
  return c;
}
const metaLine = d => [d.genre, d.year, d.rating && +d.rating > 0 ? '★ ' + d.rating : '', d.dur].filter(Boolean).map(esc).join('<span class="dot">•</span>');
function infoHTML(it) {
  if (it.type === 'live') {
    const e = (it.epgNow || []).filter(x => x.end > Date.now());
    const n = e[0], nx = e[1];
    return '<div class="meta">' + esc(it.title) + (n ? '<span class="dot">•</span>' + hm(n.start) + ' – ' + hm(n.end) : '') + '</div>' +
      '<p>' + (n ? esc(n.title) + (nx ? ' <span class="nx">· Ensuite ' + hm(nx.start) + ' : ' + esc(nx.title) + '</span>' : '') : 'En direct') + '</p>' +
      '<div class="hint">OK : regarder · Appui long sur OK : favori</div>';
  }
  const m = metaLine(it);
  return '<div class="meta"><b>' + esc(it.title) + '</b>' + (m ? '<span class="dot">•</span>' + m : '') + '</div><p>' + esc(it.plot || '') + '</p>' +
    (it.type === 'ep' ? '' : '<div class="hint">Appui long sur OK : ajouter à Ma liste</div>');
}
const isWide = c => !!c.closest('.track') && !/\b(ch|ep|more|ph)\b/.test(c.className);
function setBd(c, it) {
  const bd = $('.bd', c);
  if (!bd || c.classList.contains('hasbd')) return;
  if (it.poster && !c.classList.contains('blur')) { bd.style.backgroundImage = 'url("' + cssu(it.poster) + '")'; c.classList.add('blur'); }
  if (it.backdrop && !c._bdTry) {
    c._bdTry = 1;
    const im = new Image();
    im.onload = () => { bd.style.backgroundImage = 'url("' + cssu(it.backdrop) + '")'; c.classList.remove('blur'); c.classList.add('hasbd'); };
    im.src = it.backdrop;
  }
}
/* Fond d'ambiance (image du titre sélectionné derrière l'interface) */
let ambT = null, ambU = '';
const ambOf = it => (it && (it.type === 'vod' || it.type === 'series') && it.backdrop) || '';
function setAmb(u) {
  const a = $('#amb');
  if (!a || u === ambU) return;
  ambU = u;
  clearTimeout(ambT);
  a.classList.remove('on');
  if (!u) return;
  ambT = setTimeout(() => {
    const im = new Image();
    im.onload = () => { if (ambU !== u) return; $('.ai', a).style.backgroundImage = 'url("' + cssu(u) + '")'; a.classList.add('on'); };
    im.src = u;
  }, 350);
}

let infoT = null;
function showInfo(c) {
  const b = c.closest('.blk');
  $$('.blk.act').forEach(x => { if (x !== b) x.classList.remove('act'); });
  if (!b) return;
  b.classList.add('act');
  const it = c._it, ri = $('.rinfo', b);
  if (!it || !ri) return;
  ri._h = infoHTML(it);
  ri.innerHTML = ri._h;
  ri.classList.remove('upd');
  if (isWide(c)) setBd(c, it);
  setAmb(ambOf(it));
  clearTimeout(infoT);
  infoT = setTimeout(() => {
    enrich(it).then(x => {
      Object.assign(it, x);
      if (cur !== c) return;
      const h2 = infoHTML(it);
      if (h2 !== ri._h) { ri._h = h2; ri.innerHTML = h2; ri.classList.add('upd'); }
      if (isWide(c)) setBd(c, it);
      setAmb(ambOf(it));
    }).catch(() => {});
  }, 350);
}
function rowBlk(title, opts) {
  const b = document.createElement('section');
  b.className = 'blk' + (opts && opts.big ? ' big' : '');
  b.innerHTML = '<h2>' + esc(title) + '</h2><div class="line track"></div><div class="rinfo"></div>';
  return b;
}
function fillRow(b, items, opts) {
  opts = opts || {};
  const t = $('.track', b);
  t.innerHTML = ''; t.style.transform = ''; t._last = null;
  const max = opts.max || 60;
  items.slice(0, max).forEach(it => t.appendChild(card(it, items)));
  if (items.length > max && opts.more) {
    const m = document.createElement('div');
    m.className = 'f card more';
    m.innerHTML = 'Voir tout<small>' + items.length + ' titres</small>';
    m._act = () => go('grid', opts.more);
    t.appendChild(m);
  }
}
function phRow(b, txt, retry) {
  const t = $('.track', b);
  t.innerHTML = '';
  const p = document.createElement('div');
  const ld = txt === 'Chargement…';
  p.className = 'f card ph' + (ld ? ' ld' : '');
  p.textContent = txt;
  if (retry) p._act = retry;
  t.appendChild(p);
  // Cartes « squelettes » animées pendant le chargement (non sélectionnables)
  if (ld) for (let i = 0; i < 7; i++) {
    const s = document.createElement('div');
    s.className = 'card sk';
    s.style.animationDelay = (i * 0.08) + 's';
    t.appendChild(s);
  }
}
function lazyRows(sc, defs) {
  const blks = defs.map(d => {
    const b = rowBlk(d.title, d.opts);
    b._d = d;
    sc.appendChild(b);
    if (d.items) { fillRow(b, d.items, d.opts); b._s = 2; } else phRow(b, 'Chargement…');
    return b;
  });
  const load = b => {
    if (b._s) return;
    b._s = 1;
    b._d.load().then(items => {
      b._s = 2;
      const had = cur && b.contains(cur);
      if (!items.length) { if (had) { phRow(b, 'Aucun contenu'); focus($('.f', b)); } else b.remove(); return; }
      fillRow(b, items, b._d.opts);
      if (had) focus($('.f', b));
    }).catch(() => {
      b._s = 0;
      phRow(b, 'Erreur — OK pour réessayer', () => load(b));
      if (cur && b.contains(cur)) focus($('.f', b));
    });
  };
  sc._onRow = b => { const i = blks.indexOf(b); if (i < 0) return; for (let j = Math.max(0, i - 1); j < Math.min(blks.length, i + 4); j++) load(blks[j]); };
  for (let j = 0; j < Math.min(4, blks.length); j++) load(blks[j]);
  // Mobile : on charge les rangées quand elles approchent de l'écran pendant le défilement
  if (MOB && window.IntersectionObserver) {
    const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { load(e.target); io.unobserve(e.target); } }),
      { root: $('#view'), rootMargin: '600px 0px' });
    blks.forEach(b => io.observe(b));
  } else if (MOB) blks.forEach(load);
}
function gridInto(sc, items) {
  const lv = items[0] && items[0].type === 'live';
  const per = MOB ? (lv ? 2 : 3) : (lv ? 5 : 7);
  for (let i = 0; i < items.length; i += per) {
    const l = document.createElement('div');
    l.className = 'line gline';
    items.slice(i, i + per).forEach(it => l.appendChild(card(it, items)));
    sc.appendChild(l);
  }
}

const PAGES = {};

/* Accueil */
PAGES.home = async v => {
  const r = await Promise.all(['vod', 'series', 'live'].map(t => cats(t).catch(() => [])));
  const vc = r[0], scs = r[1], lc = r[2];
  const sc = mkScroller(v, 'top');
  const defs = [];
  const feat = vc[0] ? ['vod', vc[0]] : (scs[0] ? ['series', scs[0]] : null);
  if (feat) defs.push({ title: 'À la une · ' + feat[1].name, load: () => streams(feat[0], feat[1].id).then(l => l.slice().sort((a, b) => b.added - a.added)),
    opts: { big: true, more: { type: feat[0], cat: feat[1].id, title: feat[1].name } } });
  const cont = continueItems(); if (cont.length) defs.push({ title: 'Reprendre la lecture', items: cont });
  const f = favs(); if (f.length) defs.push({ title: 'Ma liste', items: f });
  const rl = hist().filter(h => h.type === 'live').slice(0, 20); if (rl.length) defs.push({ title: 'Chaînes regardées récemment', items: rl });
  for (let i = 0; i < 5; i++) {
    [['vod', vc[i]], ['series', scs[i]]].forEach(p => {
      const t = p[0], c = p[1];
      if (!c || (feat && feat[0] === t && feat[1].id === c.id)) return;
      defs.push({ title: (t === 'vod' ? 'Films · ' : 'Séries · ') + c.name, load: () => streams(t, c.id), opts: { more: { type: t, cat: c.id, title: c.name } } });
    });
  }
  if (!vc.length && !scs.length) lc.slice(0, 10).forEach(c => defs.push({ title: c.name, load: () => streams('live', c.id), opts: { more: { type: 'live', cat: c.id, title: c.name } } }));
  if (!defs.length) { v.innerHTML = '<div class="msg">Aucun contenu trouvé sur ce compte.</div>'; return; }
  lazyRows(sc, defs);
};

/* Films / Séries / TV en direct */
async function catPage(v, type) {
  const cs = await cats(type);
  const sc = mkScroller(v, 'top');
  const defs = [];
  if (type === 'live') {
    const fl = favs().filter(x => x.type === 'live'); if (fl.length) defs.push({ title: 'Chaînes favorites', items: fl });
    const rl = hist().filter(h => h.type === 'live').slice(0, 20); if (rl.length) defs.push({ title: 'Regardées récemment', items: rl });
  }
  cs.forEach((c, i) => defs.push({ title: c.name, load: () => streams(type, c.id),
    opts: { big: type !== 'live' && i === 0, more: { type: type, cat: c.id, title: c.name } } }));
  if (!defs.length) throw new Error('Aucune catégorie disponible.');
  lazyRows(sc, defs);
}
PAGES.movies = v => catPage(v, 'vod');
PAGES.series = v => catPage(v, 'series');
PAGES.live = v => catPage(v, 'live');

/* Grille « Voir tout » */
PAGES.grid = async (v, a) => {
  const items = await streams(a.type, a.cat);
  const sc = mkScroller(v, 'fit', '<h1 class="ph1">' + esc(a.title) + '</h1>');
  gridInto(sc, items);
};

/* Ma liste */
PAGES.mylist = async v => {
  const f = favs();
  const sc = mkScroller(v, 'fit', '<h1 class="ph1">Ma liste</h1>');
  if (!f.length) { sc.insertAdjacentHTML('beforeend', '<div class="msg">Ta liste est vide.<br>' + (MOB ? 'Appuie longuement sur une affiche' : 'Fais un appui long sur OK sur un film, une série ou une chaîne') + ' pour l’ajouter.</div>'); return; }
  [['vod', 'Films'], ['series', 'Séries'], ['live', 'Chaînes']].forEach(p => {
    const l = f.filter(x => x.type === p[0]);
    if (!l.length) return;
    sc.insertAdjacentHTML('beforeend', '<h2 class="ph1" style="font-size:22px">' + p[1] + '</h2>');
    gridInto(sc, l);
  });
};

/* Recherche */
PAGES.search = async v => {
  const sc = mkScroller(v, 'fit', '<section class="blk"><h2>Recherche</h2><div class="line"><input class="f in" id="q" placeholder="Titre d’un film, d’une série ou d’une chaîne…"></div></section><div id="res"></div>');
  const q = $('#q', sc);
  let t = null;
  q.addEventListener('input', () => { clearTimeout(t); t = setTimeout(() => doSearch(q.value), 500); });
};
async function doSearch(s) {
  const res = $('#res');
  if (!res) return;
  s = norm(s).trim();
  if (s.length < 2) { res.innerHTML = ''; return; }
  res.innerHTML = '<div class="msg">Recherche…</div>';
  const out = [];
  for (const type of ['vod', 'series', 'live']) {
    try {
      const allowed = {};
      (await cats(type)).forEach(c => { allowed[c.id] = 1; });
      const m = (await streams(type)).filter(i => allowed[i.cat] && norm(i.title).indexOf(s) >= 0).slice(0, 40);
      if (m.length) out.push([{ vod: 'Films', series: 'Séries', live: 'Chaînes' }[type], m]);
    } catch (e) { }
  }
  if (!document.body.contains(res)) return;
  res.innerHTML = '';
  if (!out.length) { res.innerHTML = '<div class="msg">Aucun résultat</div>'; return; }
  out.forEach(p => { const b = rowBlk(p[0]); fillRow(b, p[1]); res.appendChild(b); });
}

/* Fiche détail film / série */
PAGES.detail = async (v, it) => {
  let d = Object.assign({}, it), eps = [];
  if (isX() && it.type === 'vod') Object.assign(d, await vodInfo(it).catch(() => ({})));
  if (isX() && it.type === 'series') {
    const r = await seriesInfo(it);
    const i = (r && r.info) || {};
    Object.assign(d, { plot: i.plot || it.plot, genre: i.genre || it.genre, year: String(i.releaseDate || i.release_date || it.year || '').slice(0, 4),
      rating: i.rating || it.rating, backdrop: (Array.isArray(i.backdrop_path) ? i.backdrop_path[0] : i.backdrop_path) || it.backdrop, cast: i.cast || '' });
    eps = normEps(r && r.episodes);
  }
  const bg = d.backdrop || d.poster;
  v.innerHTML = '<div class="page det"><div class="dbg" style="background-image:url(\'' + cssu(bg) + '\')"></div><div class="dshade"></div>' +
    '<div class="scroller" data-mode="fit"><section class="blk dhead"><h1>' + esc(d.title) + '</h1><div class="meta">' + metaLine(d) + '</div>' +
    '<p class="plot">' + esc(d.plot || '') + '</p>' + (d.cast ? '<p class="cast">Avec : ' + esc(d.cast) + '</p>' : '') +
    '<div class="line btns"></div></section></div></div>';
  const sc = $('.scroller', v), bl = $('.btns', v), all = progAll();

  if (it.type === 'vod') {
    const pr = all[progKey(it.id)];
    const can = pr && pr.p > 15000 && pr.p < pr.d * 0.95;
    const b = btn(can ? '▶  Reprendre (' + fmtT(pr.p) + ')' : '▶  Lecture', () => playVod(d, true));
    b.dataset.k = 'play'; bl.appendChild(b);
    if (can) bl.appendChild(btn('↺  Depuis le début', () => playVod(d, false)));
  } else if (it.type === 'series') {
    if (!eps.length) sc.insertAdjacentHTML('beforeend', '<div class="msg">Aucun épisode disponible.</div>');
    const h = hist().find(x => x.id === it.id);
    let si = h && h.ep ? eps.findIndex(e => String(e.id) === String(h.ep)) : -1;
    if (si >= 0) { const pr = all[progKey('ep:' + eps[si].id)]; if (pr && pr.d > 0 && pr.p > pr.d * 0.95 && si < eps.length - 1) si++; }
    const e0 = eps[Math.max(0, si)];
    if (e0) {
      const b = btn((si >= 0 ? '▶  Reprendre S' : '▶  Lecture S') + e0.season + ' E' + e0.num, () => playEp(d, eps, eps.indexOf(e0), true));
      b.dataset.k = 'play'; bl.appendChild(b);
    }
    if (eps.length) {
      const seasons = [];
      eps.forEach(e => { if (seasons.indexOf(e.season) < 0) seasons.push(e.season); });
      const sb = document.createElement('section');
      sb.className = 'blk seas';
      sb.innerHTML = '<div class="line"></div>';
      const eb = rowBlk('Épisodes');
      const showSeason = s => {
        const list = eps.filter(e => e.season === s);
        const t = $('.track', eb);
        t.innerHTML = ''; t.style.transform = ''; t._last = null;
        list.forEach(e => {
          const pr = all[progKey('ep:' + e.id)];
          const item = { id: 'ep:' + e.id, type: 'ep', title: e.num + '. ' + (e.title || 'Épisode ' + e.num), poster: e.img || d.backdrop || d.poster,
            plot: e.plot, dur: e.dur, genre: 'S' + e.season + ' E' + e.num, prog: pr && pr.d > 0 ? Math.max(3, Math.min(100, (pr.p / pr.d * 100) | 0)) : 0 };
          const c = card(item);
          c.classList.add('ep');
          c._act = () => playEp(d, eps, eps.indexOf(e), true);
          c._long = null;
          t.appendChild(c);
        });
        $$('.btn', sb).forEach(b => b.classList.toggle('sel', +b.dataset.s === s));
      };
      seasons.forEach(s => {
        const b = btn('Saison ' + s, () => { showSeason(s); focus($('.card', eb)); });
        b.dataset.s = s; b.dataset.k = 'season:' + s;
        $('.line', sb).appendChild(b);
      });
      if (seasons.length > 1) sc.appendChild(sb);
      sc.appendChild(eb);
      showSeason(e0 ? e0.season : seasons[0]);
    }
  }
  const fb = btn('', () => { toggleFav(d); fu(); });
  const fu = () => { fb.textContent = (isFav(d.id) ? '✓' : '＋') + '  Ma liste'; };
  fu();
  bl.appendChild(fb);
};

/* Profils (5 max par compte) */
PAGES.profiles = async (v, a) => {
  const manage = !!(a && a.manage), ps = profiles();
  v.innerHTML = '<div class="page prof"><h1>' + (manage ? 'Gérer les profils' : 'Qui regarde ?') + '</h1>' +
    '<div class="line plist"></div><div class="line pbtm"></div><div class="accn">' + esc(acc().name) + ' · ' + ps.length + '/' + MAX_PROFILES + ' profils</div></div>';
  const l = $('.plist', v);
  ps.forEach(p => {
    const d = document.createElement('div');
    d.className = 'f ptile';
    d.dataset.k = 'prof:' + p.id;
    d.innerHTML = '<div class="pav" style="background:' + COLORS[p.color % COLORS.length] + '">' + esc(initial(p.name)) + (manage ? '<span class="pen">✎</span>' : '') + '</div>' +
      '<div class="pn">' + esc(p.name) + (p.kids ? '<br><small>Enfant</small>' : '') + '</div>';
    d._act = () => manage ? go('pedit', { id: p.id }) : pickProfile(p.id);
    l.appendChild(d);
  });
  if (ps.length < MAX_PROFILES) {
    const d = document.createElement('div');
    d.className = 'f ptile';
    d.innerHTML = '<div class="pav add">+</div><div class="pn">Ajouter</div>';
    d._act = () => go('pedit', {});
    l.appendChild(d);
  }
  const bb = $('.pbtm', v);
  bb.appendChild(btn(manage ? 'Terminé' : 'Gérer les profils', () => render('profiles', manage ? null : { manage: true })));
  bb.appendChild(btn('Comptes', () => go('accounts')));
};
function pickProfile(id) {
  S.profId = id;
  LS.set('lastProf:' + S.accId, id);
  stack.length = 0;
  updateMe();
  const t = cur && cur.classList.contains('ptile') ? cur : null;
  if (t && !S.prefs.lowfx) {
    // Animation : le profil choisi grossit et disparaît, les autres s'effacent
    t.classList.add('pick');
    if (t.parentNode) t.parentNode.classList.add('picking');
    setTimeout(() => render('home'), 380);
  } else render('home');
}
function updateMe() {
  const p = prof(), av = $('#me .av');
  if (!p || !av) return;
  av.style.background = COLORS[p.color % COLORS.length];
  av.textContent = initial(p.name);
}

/* Création / modification d'un profil */
PAGES.pedit = async (v, a) => {
  const ps = profiles();
  const p = ps.find(x => x.id === (a && a.id)) || { id: null, name: '', color: ps.length % COLORS.length, kids: false };
  let color = p.color, kids = !!p.kids;
  v.innerHTML = '<div class="page"><div class="scroller form" data-mode="fit"><h1>' + (p.id ? 'Modifier le profil' : 'Nouveau profil') + '</h1>' +
    '<section class="blk"><label>Nom</label><div class="line"><input class="f in" id="pn" maxlength="20" value="' + esc(p.name) + '"></div></section>' +
    '<section class="blk"><label>Couleur</label><div class="line" id="cols"></div></section>' +
    '<section class="blk"><div class="line" id="kl"></div></section>' +
    '<section class="blk"><div class="line" id="act"></div></section><div class="err" id="err"></div></div></div>';
  const cols = $('#cols', v);
  COLORS.forEach((c, i) => {
    const s = document.createElement('div');
    s.className = 'f sw' + (i === color ? ' sel' : '');
    s.style.background = c;
    s._act = () => { color = i; $$('.sw', cols).forEach((x, j) => x.classList.toggle('sel', j === i)); };
    cols.appendChild(s);
  });
  const kb = btn('', () => { kids = !kids; ku(); });
  const ku = () => { kb.textContent = 'Profil enfant (masque les catégories adultes) : ' + (kids ? 'Oui' : 'Non'); };
  ku();
  $('#kl', v).appendChild(kb);
  const actl = $('#act', v);
  actl.appendChild(btn('Enregistrer', () => {
    const name = $('#pn', v).value.trim() || 'Profil';
    const list = profiles();
    if (p.id) list.forEach(x => { if (x.id === p.id) { x.name = name; x.color = color; x.kids = kids; } });
    else {
      if (list.length >= MAX_PROFILES) { $('#err', v).textContent = MAX_PROFILES + ' profils maximum par compte.'; return; }
      list.push({ id: 'p' + Date.now(), name: name, color: color, kids: kids });
    }
    saveProfiles(list);
    updateMe();
    back();
  }));
  actl.appendChild(btn('Annuler', () => back()));
  if (p.id && ps.length > 1) actl.appendChild(btn('Supprimer', () => {
    modal('Supprimer « ' + p.name + ' » ?', 'Sa liste, son historique et ses reprises de lecture seront effacés.', [['Supprimer', () => {
      saveProfiles(profiles().filter(x => x.id !== p.id));
      LS.delPrefix('p:' + S.accId + ':' + p.id + ':');
      N.clearProgress(S.accId + ':' + p.id + ':');
      if (S.profId === p.id) S.profId = null;
      back();
    }], ['Annuler']]);
  }, 'danger'));
};

/* Comptes */
PAGES.accounts = async v => {
  const sc = mkScroller(v, 'fit', '<h1 class="ph1" style="margin-top:36px">Comptes</h1>');
  sc.parentNode.classList.add('set');
  S.accounts.forEach(a => {
    const b = document.createElement('section');
    b.className = 'blk';
    b.innerHTML = '<div class="line"></div>';
    const l = $('.line', b);
    l.appendChild(btn((a.id === S.accId ? '✓ ' : '') + a.name + ' · ' + (a.type === 'xtream' ? 'Xtream Codes' : 'M3U'), () => switchAccount(a.id), a.id === S.accId ? 'sel' : ''));
    l.appendChild(btn('Supprimer', () => modal('Supprimer ce compte ?', a.name + '\nSes profils et leurs données seront effacés.', [['Supprimer', () => delAccount(a)], ['Annuler']]), 'danger'));
    sc.appendChild(b);
  });
  const b = document.createElement('section');
  b.className = 'blk';
  b.innerHTML = '<div class="line"></div>';
  $('.line', b).appendChild(btn('+ Ajouter un compte', () => go('login')));
  sc.appendChild(b);
};
function switchAccount(id) {
  S.accId = id;
  LS.set('accId', id);
  S.cache = {};
  S.profId = null;
  if (!profiles().length) saveProfiles([{ id: 'p' + Date.now(), name: 'Profil 1', color: 0, kids: false }]);
  stack.length = 0;
  render('profiles', null, 'prof:' + LS.get('lastProf:' + id, ''));
}
function delAccount(a) {
  S.accounts = S.accounts.filter(x => x.id !== a.id);
  LS.set('accounts', S.accounts);
  LS.del('profiles:' + a.id);
  LS.delPrefix('p:' + a.id + ':');
  N.clearProgress(a.id + ':');
  if (S.accId === a.id) {
    S.accId = null; S.profId = null; S.cache = {}; stack.length = 0;
    if (S.accounts.length) switchAccount(S.accounts[0].id); else render('login');
  } else render('accounts');
}

/* Connexion / ajout d'un compte */
async function makeXtream(server, user, pass, name) {
  if (!server || !user) throw new Error('Remplis le serveur et le nom d’utilisateur.');
  if (!/^https?:\/\//i.test(server)) server = 'http://' + server;
  server = server.replace(/\/(player_api\.php|get\.php|panel_api\.php).*$/i, '').replace(/\/+$/, '');
  const r = await getJSON(server + '/player_api.php?username=' + encodeURIComponent(user) + '&password=' + encodeURIComponent(pass));
  if (!r || !r.user_info || String(r.user_info.auth) !== '1') throw new Error('Identifiants refusés par le serveur.');
  return { id: 'a' + Date.now(), type: 'xtream', name: name || user + ' @ ' + server.replace(/^https?:\/\//, ''), server: server, user: user, pass: pass,
    exp: r.user_info.exp_date ? +r.user_info.exp_date : null };
}
PAGES.login = async (v, a) => {
  let type = (a && a.type) || 'xtream';
  const fld = (id, lab, t) => '<section class="blk"><label>' + lab + '</label><div class="line"><input class="f in" id="i_' + id + '" type="' + (t || 'text') + '" autocomplete="off"></div></section>';
  const draw = () => {
    v.innerHTML = '<div class="page"><div class="scroller form" data-mode="fit"><div class="logo">IPAndroidTV</div><h1>Ajouter un compte</h1>' +
      '<section class="blk"><div class="line" id="types"></div></section>' +
      (type === 'xtream'
        ? fld('server', 'Serveur (ex. http://exemple.com:8080)') + fld('user', 'Nom d’utilisateur') + fld('pass', 'Mot de passe', 'password') + fld('name', 'Nom du compte (facultatif)')
        : fld('url', 'Lien de la playlist M3U') + fld('name', 'Nom (facultatif)')) +
      '<section class="blk"><div class="line" id="act"></div></section><div class="err" id="err"></div></div></div>';
    [['xtream', 'Xtream Codes'], ['m3u', 'Lien M3U']].forEach(p => {
      const b = btn(p[1], () => { type = p[0]; draw(); focus($('.btn.sel', v)); }, type === p[0] ? 'sel' : '');
      $('#types', v).appendChild(b);
    });
    $('#act', v).appendChild(btn('Se connecter', submit));
    if (S.accounts.length) $('#act', v).appendChild(btn('Annuler', () => back()));
  };
  const val = id => { const e = $('#i_' + id, v); return e ? e.value.trim() : ''; };
  const submit = async () => {
    const err = $('#err', v);
    err.textContent = 'Connexion…';
    try {
      let ac;
      if (type === 'xtream') ac = await makeXtream(val('server'), val('user'), val('pass'), val('name'));
      else {
        const url = val('url');
        if (!/^https?:\/\//i.test(url)) throw new Error('Le lien doit commencer par http:// ou https://');
        const m = url.match(/^(https?:\/\/[^\/]+)\/get\.php\?(.*)$/i);
        const q = m ? new URLSearchParams(m[2]) : null;
        if (q && q.get('username')) ac = await makeXtream(m[1], q.get('username'), q.get('password') || '', val('name')); // lien Xtream détecté
        else {
          const t = await getText(url);
          if (t.indexOf('#EXTINF') < 0) throw new Error('Ce lien ne ressemble pas à une playlist M3U.');
          ac = { id: 'a' + Date.now(), type: 'm3u', name: val('name') || 'Playlist M3U', url: url };
        }
      }
      S.accounts.push(ac);
      LS.set('accounts', S.accounts);
      switchAccount(ac.id);
    } catch (e) { err.textContent = 'Erreur : ' + (e.message || e); }
  };
  draw();
};

/* Réglages */
PAGES.settings = async v => {
  const a = acc(), p = prof();
  const sc = mkScroller(v, 'fit', '<h1 class="ph1">Réglages</h1>');
  sc.parentNode.classList.add('set');
  const sec = (title, btns, html) => {
    const b = document.createElement('section');
    b.className = 'blk';
    b.innerHTML = '<h2>' + esc(title) + '</h2>' + (html || '') + '<div class="line"></div>';
    btns.forEach(x => $('.line', b).appendChild(x));
    sc.appendChild(b);
  };
  sec('Profil : ' + p.name, [btn('Changer de profil', () => go('profiles')), btn('Modifier ce profil', () => go('pedit', { id: p.id }))]);
  sec('Compte : ' + a.name, [btn('Gérer les comptes', () => go('accounts')), btn('Recharger les listes', () => { S.cache = {}; toast('Les listes seront rechargées'); })],
    a.exp ? '<p class="about">Abonnement valable jusqu’au ' + new Date(a.exp * 1000).toLocaleDateString('fr-FR') + '</p>' : '');
  const fb = btn('', () => { S.prefs.fmt = S.prefs.fmt === 'ts' ? 'm3u8' : 'ts'; savePrefs(); pu(); });
  const ab = btn('', () => { S.prefs.adult = !S.prefs.adult; savePrefs(); pu(); });
  const pu = () => {
    fb.textContent = 'Flux direct : ' + (S.prefs.fmt === 'ts' ? 'MPEG-TS' : 'HLS (m3u8)');
    ab.textContent = 'Catégories adultes : ' + (S.prefs.adult ? 'visibles' : 'masquées');
  };
  pu();
  sec('Lecture', [fb, ab], '<p class="about">Si une chaîne ne démarre pas, essaie l’autre format de flux direct.' + (MOB ? '<br>En direct : glisse vers le haut ou le bas pour changer de chaîne.' : '') + '</p>');
  const xb = btn('', () => { S.prefs.lowfx = !S.prefs.lowfx; savePrefs(); applyFx(); xu(); });
  const xu = () => { xb.textContent = 'Animations : ' + (S.prefs.lowfx ? 'réduites' : 'activées'); };
  xu();
  sec('Affichage', [xb], '<p class="about">Réduis les animations si ton appareil rame.</p>');
  sec('Données du profil', [
    btn('Effacer l’historique', () => modal('Effacer l’historique ?', 'Les reprises de lecture de ce profil seront aussi effacées.', [['Effacer', () => { LS.del(pk('hist')); N.clearProgress(progPrefix()); toast('Historique effacé'); }], ['Annuler']])),
    btn('Vider Ma liste', () => modal('Vider Ma liste ?', '', [['Vider', () => { LS.del(pk('fav')); toast('Ma liste est vide'); }], ['Annuler']]))
  ]);
  sec('Mises à jour', [btn('Rechercher des mises à jour', () => checkUpdate(true))],
    '<p class="about">Version installée : ' + esc(N.versionName()) + ' · ' + (MOB ? 'édition mobile' : 'édition Android TV') + '</p>');
  sec('À propos', [btn('aymane.one', () => N.openUrl('https://aymane.one')), btn('GitHub', () => N.openUrl('https://github.com/' + REPO))],
    '<p class="about"><b>IPAndroidTV</b> · version alpha (usage privé)<br>Fait par <b>Eyemane</b><br>Portfolio : <b>aymane.one</b><br>Code source : <b>github.com/' + REPO + '</b><br>' +
    'Lecteur IPTV uniquement : aucune chaîne ni aucun contenu n’est fourni.</p>');
};

/* ---------- Mises à jour (GitHub Releases) ---------- */
async function checkUpdate(manual) {
  try {
    const j = await getJSON('https://api.github.com/repos/' + REPO + '/releases/latest');
    const latest = parseInt(String(j.tag_name || '').replace(/\D+/g, ''), 10) || 0;
    const mine = +N.buildNumber() || 0;
    // Chaque édition télécharge SON APK : TV = IPAndroidTV.apk, mobile = IPAndroidTV-mobile.apk
    const want = MOB ? 'IPAndroidTV-mobile.apk' : 'IPAndroidTV.apk';
    const asset = (j.assets || []).find(x => x.name === want);
    const url = asset ? asset.browser_download_url : 'https://github.com/' + REPO + '/releases/latest/download/' + want;
    if (latest > mine) {
      if (!manual && LS.get('skipBuild', 0) === latest) return;
      const notes = String(j.body || j.name || '').slice(0, 400);
      modal('Nouvelle version disponible', 'Alpha ' + latest + ' (installée : alpha ' + mine + ')' + (notes ? '\n\n' + esc(notes) : ''),
        [['Mettre à jour', () => startInstall(url)], ['Plus tard'], ['Ignorer cette version', () => LS.set('skipBuild', latest)]]);
    } else if (manual) modal('Aucune mise à jour', 'Tu as déjà la dernière version (alpha ' + mine + ').', [['OK']]);
  } catch (e) {
    if (manual) modal('Vérification impossible', esc(e.message || e), [['OK']]);
  }
}
function startInstall(url) {
  modal('Mise à jour', '<div id="updtxt">Téléchargement… 0 %</div><div class="bar"><i id="updbar"></i></div>', [['Masquer']]);
  N.installUpdate(url);
}

/* ---------- Modale & toast ---------- */
function modal(title, html, buttons) {
  const m = $('#modal');
  if (!modalOpen()) m._prev = cur;
  m.innerHTML = '<div class="box"><h3>' + esc(title) + '</h3><div class="mb">' + (html || '') + '</div><div class="line mbtns"></div></div>';
  (buttons || [['OK']]).forEach(p => {
    const b = btn(p[0], () => { closeModal(); if (p[1]) p[1](); });
    $('.mbtns', m).appendChild(b);
  });
  m.classList.remove('hidden');
  focus($('.f', m));
}
function closeModal() {
  const m = $('#modal');
  if (!modalOpen()) return;
  m.classList.add('hidden');
  m.innerHTML = '';
  const p = m._prev;
  m._prev = null;
  if (p && document.body.contains(p)) focus(p);
  else { const f = $('.f', $('#view')); if (f) focus(f); }
}
let toastT = null;
function toast(t) {
  const e = $('#toast');
  e.textContent = t;
  e.classList.add('on');
  clearTimeout(toastT);
  toastT = setTimeout(() => e.classList.remove('on'), 2200);
}

/* ---------- API appelée par le code natif ---------- */
window.App = {
  back: () => back(),
  onResume() {
    if (!page || modalOpen() || !S.profId) return;
    if (page.name === 'home' || page.name === 'detail') render(page.name, page.arg, cur && cur.dataset.k);
  },
  updProgress(p) {
    const t = $('#updtxt'), b = $('#updbar');
    if (t) t.textContent = p >= 100 ? 'Ouverture de l’installateur…' : 'Téléchargement… ' + p + ' %';
    if (b) b.style.width = p + '%';
  },
  updError(msg) {
    modal('Mise à jour impossible', esc(msg) + '\n\nTu peux aussi télécharger l’APK avec l’app Downloader :\ngithub.com/' + REPO + '/releases/latest', [['OK']]);
  }
};

/* ---------- Démarrage ---------- */
function applyFx() { document.body.classList.toggle('lowfx', !!S.prefs.lowfx); }
function clock() { const d = new Date(); $('#clock').textContent = pad(d.getHours()) + ':' + pad(d.getMinutes()); }
function boot() {
  applyFx();
  S.accounts = LS.get('accounts', []);
  S.accId = LS.get('accId', null);
  if (!acc() && S.accounts.length) S.accId = S.accounts[0].id;
  $$('.nb').forEach(n => { n._act = () => { stack.length = 0; render(n.dataset.page); }; });
  $('#me')._act = () => go('profiles');
  clock();
  setInterval(clock, 10000);
  // Mobile : l'en-tête devient opaque quand on fait défiler
  if (MOB) $('#view').addEventListener('scroll', e => $('#top').classList.toggle('solid', e.target.scrollTop > 20), { passive: true });
  if (!acc()) render('login');
  else {
    if (!profiles().length) saveProfiles([{ id: 'p' + Date.now(), name: 'Profil 1', color: 0, kids: false }]);
    render('profiles', null, 'prof:' + LS.get('lastProf:' + S.accId, ''));
  }
  setTimeout(() => checkUpdate(false), 3000);
}
boot();
