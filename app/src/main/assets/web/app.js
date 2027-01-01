'use strict';
/* IPAndroidTV alpha — fait par Eyemane — aymane.one */
/* Textes : voir i18n.js (fonction t). */

const N = window.Native || {
  play: j => console.log('play', j), progress: () => '0', progressAll: () => '{}', clearProgress: () => {},
  showKeyboard: () => {}, hideKeyboard: () => {}, exit: () => {}, buildNumber: () => 0, versionName: () => 'dev',
  device: () => 'tv', installUpdate: u => window.open(u), openUrl: u => window.open(u),
  pairStart: () => '{"ok":false,"err":"fail"}', pairStop: () => {}, pairStatus: () => {}, deletePlaylist: () => {}
};
const has = f => typeof N[f] === 'function';
const REPO = 'eyemanee/IPAndroidTV';
const COLORS = ['#e50914', '#2f7de1', '#f2a516', '#1fa463', '#8b4fd8'];
const FREE = ['login', 'welcome', 'olang', 'otheme', 'ohow', 'pair']; // pages accessibles sans compte
const NOHDR = ['login', 'profiles', 'pedit', 'accounts', 'welcome', 'olang', 'otheme', 'ohow', 'pair'];
const MAX_PROFILES = 5;
const MOB = document.documentElement.classList.contains('mob'); // édition mobile

/* ---------- Utilitaires ---------- */
const $ = (s, r) => (r || document).querySelector(s);
const $$ = (s, r) => Array.prototype.slice.call((r || document).querySelectorAll(s));
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const cssu = s => String(s || '').replace(/["'()\s]/g, c => '%' + ('0' + c.charCodeAt(0).toString(16).toUpperCase()).slice(-2));
const norm = s => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
const pad = n => (n < 10 ? '0' : '') + n;
const hm = ts => { const d = new Date(ts); return pad(d.getHours()) + ':' + pad(d.getMinutes()); };
const fmtT = ms => { const m = Math.floor(ms / 60000); return m >= 60 ? Math.floor(m / 60) + ' h ' + pad(m % 60) : m + ' min'; };
const initial = n => (String(n || '').trim()[0] || '?').toUpperCase();
const hash = s => { let h = 0; for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return (h >>> 0).toString(36); };
const b64 = s => { try { return decodeURIComponent(escape(atob(s))); } catch (e) { return s || ''; } };
const colon = () => (LANG === 'fr' ? ' : ' : ': ');

const LS = {
  get(k, d) { try { const v = localStorage.getItem('v3.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('v3.' + k, JSON.stringify(v)); } catch (e) { toast(t('storage_full')); } },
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
  if (!r.ok) throw new Error(t('err_http', { c: r.status }));
  return r.text();
}
async function getJSON(u) {
  const tx = await getText(u);
  try { return JSON.parse(tx); } catch (e) { throw new Error(t('err_json')); }
}
// Playlist importée depuis le téléphone (stockée dans l'appli)
async function localText(id) {
  const r = await fetch('/localfile?id=' + encodeURIComponent(id));
  if (!r.ok) throw new Error(t('file_missing'));
  return r.text();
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

function parseM3U(txt) {
  const out = { live: [], vod: [], series: [] };
  let cur = null;
  txt.split(/\r?\n/).forEach(raw => {
    const l = raw.trim();
    if (!l) return;
    if (l.indexOf('#EXTINF') === 0) {
      const at = k => { const m = l.match(new RegExp(k + '="([^"]*)"', 'i')); return m ? m[1] : ''; };
      const q = l.lastIndexOf('"'), c = l.indexOf(',', q + 1);
      cur = { title: (c >= 0 ? l.slice(c + 1) : '').trim() || at('tvg-name') || t('no_name'), poster: at('tvg-logo'), cat: at('group-title') || t('others') };
    } else if (l[0] !== '#' && cur) {
      const type = /\/(movie|series)\//i.test(l) || /\.(mp4|mkv|avi)(\?|$)/i.test(l) ? 'vod' : 'live';
      out[type].push({ id: type + ':m' + hash(l), type, title: cur.title, poster: cur.poster, cat: cur.cat, url: l });
      cur = null;
    }
  });
  return out;
}
const m3u = () => cached('m3u', () => { const a = acc(); return (a.file ? localText(a.file) : getText(a.url)).then(parseM3U); });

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
  toast(t(on ? 'fav_off' : 'fav_on'));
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
// Décalage d'une rangée, calculé avec les largeurs finales : l'affiche quittée est encore en train de rétrécir
function rowX(line, el) {
  const wide = line.closest('.blk.big') ? 200 : 150;
  let x = 0;
  for (const c of $('.f', line)) {
    if (c === el) break;
    x += (c.classList.contains('ch') ? 210 : c.classList.contains('ep') ? 280 : wide) + 14;
  }
  return x;
}
function focus(el) {
  if (!el) return;
  if (cur && cur !== el) cur.classList.remove('focus');
  cur = el;
  el.classList.add('focus');
  const line = el.closest('.line');
  if (line && line.classList.contains('track')) {
    line._last = el;
    if (!MOB) line.style.transform = 'translateX(' + (-rowX(line, el)) + 'px)';
  }
  if (el.classList.contains('card') && !MOB) showInfo(el);
  else if (el.closest('#view')) $$('.blk.act').forEach(b => b.classList.remove('act'));
  const sc = el.closest('.scroller');
  if (sc && !MOB) { const b = el.closest('.blk'); if (b && sc._onRow) sc._onRow(b); vscroll(sc, el); }
}
function offTop(e, sc) { let y = 0; while (e && e !== sc) { y += e.offsetTop; e = e.offsetParent; } return y; }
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
  if (!cur || !document.body.contains(cur)) {
    // Rien de sélectionné (page en chargement) : on part de l'onglet actif
    const on = $('.nb.on'), L = lines();
    const hdr = !modalOpen() && on && on.offsetParent !== null ? on : null;
    if (dir === 'down' || !hdr) {
      const l = L.find(x => x.closest('#view')) || (hdr ? null : L[0]);
      if (l) focus($('.f', l));
      return;
    }
    if (dir === 'up') { focus(hdr); return; }
    cur = hdr;
  }
  const line = cur.closest('.line');
  if (dir === 'left' || dir === 'right') {
    if (!line) return;
    const list = $$('.f', line);
    const n = list[list.indexOf(cur) + (dir === 'right' ? 1 : -1)];
    if (n) focus(n);
    return;
  }
  const L = lines();
  const tl = L[L.indexOf(line) + (dir === 'down' ? 1 : -1)];
  if (!tl) return;
  let el = null;
  if (tl.classList.contains('track')) el = (tl._last && tl.contains(tl._last)) ? tl._last : $('.f', tl);
  else {
    const r = cur.getBoundingClientRect(), cx = r.left + r.width / 2;
    let bd = 1e9;
    $$('.f', tl).forEach(e => { const b = e.getBoundingClientRect(); const d = Math.abs(b.left + b.width / 2 - cx); if (d < bd) { bd = d; el = e; } });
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
  if (page && page.name === 'pair' && name !== 'pair' && has('pairStop')) N.pairStop(); // serveur local arrêté dès qu'on quitte l'écran
  if (!acc() && FREE.indexOf(name) < 0) { name = 'login'; arg = null; }
  else if (acc() && !S.profId && NOHDR.indexOf(name) < 0) { name = 'profiles'; arg = null; }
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
  v.innerHTML = '<div class="msg">' + esc(t('loading')) + '</div>';
  Promise.resolve().then(() => PAGES[name](v, arg))
    .catch(e => { if (alive()) v.innerHTML = '<div class="msg">' + esc(e.message || e) + '<br><br><small>' + esc(t('check_conn')) + '</small></div>'; })
    .then(() => {
      if (!alive()) return;
      if (cur && !modalOpen() && cur.closest('#top')) return; // déjà en train de se déplacer dans le menu
      const tg = (k && $$('.f', v).find(x => x.dataset.k === k)) || $('.ob .f.sel', v) || $('.f', v) || $('.nb.on') || $('#me');
      if (modalOpen()) $('#modal')._prev = tg; else focus(tg);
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
  modal(t('quit_q'), '', [[t('quit'), () => N.exit()], [t('cancel')]]);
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
      '<p>' + (n ? esc(n.title) + (nx ? ' <span class="nx">· ' + esc(t('next')) + ' ' + hm(nx.start) + colon() + esc(nx.title) + '</span>' : '') : esc(t('live_now'))) + '</p>' +
      '<div class="hint">' + esc(t('hint_live')) + '</div>';
  }
  const m = metaLine(it);
  return '<div class="meta"><b>' + esc(it.title) + '</b>' + (m ? '<span class="dot">•</span>' + m : '') + '</div><p>' + esc(it.plot || '') + '</p>' +
    (it.type === 'ep' ? '' : '<div class="hint">' + esc(t('hint_fav')) + '</div>');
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
  const tr = $('.track', b);
  tr.innerHTML = ''; tr.style.transform = ''; tr._last = null;
  const max = opts.max || 60;
  items.slice(0, max).forEach(it => tr.appendChild(card(it, items)));
  if (items.length > max && opts.more) {
    const m = document.createElement('div');
    m.className = 'f card more';
    m.innerHTML = esc(t('see_all')) + '<small>' + esc(t('n_titles', { n: items.length })) + '</small>';
    m._act = () => go('grid', opts.more);
    tr.appendChild(m);
  }
}
function phRow(b, txt, retry) {
  const tr = $('.track', b);
  tr.innerHTML = '';
  const p = document.createElement('div');
  const ld = txt === t('loading');
  p.className = 'f card ph' + (ld ? ' ld' : '');
  p.textContent = txt;
  if (retry) p._act = retry;
  tr.appendChild(p);
  // Cartes « squelettes » animées pendant le chargement (non sélectionnables)
  if (ld) for (let i = 0; i < 7; i++) {
    const s = document.createElement('div');
    s.className = 'card sk';
    s.style.animationDelay = (i * 0.08) + 's';
    tr.appendChild(s);
  }
}
function lazyRows(sc, defs) {
  const blks = defs.map(d => {
    const b = rowBlk(d.title, d.opts);
    b._d = d;
    sc.appendChild(b);
    if (d.items) { fillRow(b, d.items, d.opts); b._s = 2; } else phRow(b, t('loading'));
    return b;
  });
  const load = b => {
    if (b._s) return;
    b._s = 1;
    b._d.load().then(items => {
      b._s = 2;
      const had = cur && b.contains(cur);
      if (!items.length) { if (had) { phRow(b, t('no_content')); focus($('.f', b)); } else b.remove(); return; }
      fillRow(b, items, b._d.opts);
      if (had) focus($('.f', b));
    }).catch(() => {
      b._s = 0;
      phRow(b, t('err_retry'), () => load(b));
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
  const r = await Promise.all(['vod', 'series', 'live'].map(ty => cats(ty).catch(() => [])));
  const vc = r[0], scs = r[1], lc = r[2];
  const sc = mkScroller(v, 'top');
  const defs = [];
  const feat = vc[0] ? ['vod', vc[0]] : (scs[0] ? ['series', scs[0]] : null);
  if (feat) defs.push({ title: t('featured') + ' · ' + feat[1].name, load: () => streams(feat[0], feat[1].id).then(l => l.slice().sort((a, b) => b.added - a.added)),
    opts: { big: true, more: { type: feat[0], cat: feat[1].id, title: feat[1].name } } });
  const cont = continueItems(); if (cont.length) defs.push({ title: t('continue_w'), items: cont });
  const f = favs(); if (f.length) defs.push({ title: t('nav_mylist'), items: f });
  const rl = hist().filter(h => h.type === 'live').slice(0, 20); if (rl.length) defs.push({ title: t('recent_ch'), items: rl });
  for (let i = 0; i < 5; i++) {
    [['vod', vc[i]], ['series', scs[i]]].forEach(p => {
      const ty = p[0], c = p[1];
      if (!c || (feat && feat[0] === ty && feat[1].id === c.id)) return;
      defs.push({ title: t(ty === 'vod' ? 'nav_movies' : 'nav_series') + ' · ' + c.name, load: () => streams(ty, c.id), opts: { more: { type: ty, cat: c.id, title: c.name } } });
    });
  }
  if (!vc.length && !scs.length) lc.slice(0, 10).forEach(c => defs.push({ title: c.name, load: () => streams('live', c.id), opts: { more: { type: 'live', cat: c.id, title: c.name } } }));
  if (!defs.length) { v.innerHTML = '<div class="msg">' + esc(t('empty_acc')) + '</div>'; return; }
  lazyRows(sc, defs);
};

/* Films / Séries / TV en direct */
async function catPage(v, type) {
  const cs = await cats(type);
  const sc = mkScroller(v, 'top');
  const defs = [];
  if (type === 'live') {
    const fl = favs().filter(x => x.type === 'live'); if (fl.length) defs.push({ title: t('fav_ch'), items: fl });
    const rl = hist().filter(h => h.type === 'live').slice(0, 20); if (rl.length) defs.push({ title: t('recent'), items: rl });
  }
  cs.forEach((c, i) => defs.push({ title: c.name, load: () => streams(type, c.id),
    opts: { big: type !== 'live' && i === 0, more: { type: type, cat: c.id, title: c.name } } }));
  if (!defs.length) throw new Error(t('no_cat'));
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
const TYPE_NAMES = () => ({ vod: t('nav_movies'), series: t('nav_series'), live: t('channels') });
PAGES.mylist = async v => {
  const f = favs();
  const sc = mkScroller(v, 'fit', '<h1 class="ph1">' + esc(t('nav_mylist')) + '</h1>');
  if (!f.length) { sc.insertAdjacentHTML('beforeend', '<div class="msg">' + esc(t('list_empty')) + '<br>' + esc(t(MOB ? 'list_how_mob' : 'list_how_tv')) + '</div>'); return; }
  const tn = TYPE_NAMES();
  ['vod', 'series', 'live'].forEach(ty => {
    const l = f.filter(x => x.type === ty);
    if (!l.length) return;
    sc.insertAdjacentHTML('beforeend', '<h2 class="ph1" style="font-size:22px">' + esc(tn[ty]) + '</h2>');
    gridInto(sc, l);
  });
};

/* Recherche */
PAGES.search = async v => {
  const sc = mkScroller(v, 'fit', '<section class="blk"><h2>' + esc(t('nav_search')) + '</h2><div class="line"><input class="f in" id="q" placeholder="' + esc(t('search_ph')) + '"></div></section><div id="res"></div>');
  const q = $('#q', sc);
  let tm = null;
  q.addEventListener('input', () => { clearTimeout(tm); tm = setTimeout(() => doSearch(q.value), 500); });
};
async function doSearch(s) {
  const res = $('#res');
  if (!res) return;
  s = norm(s).trim();
  if (s.length < 2) { res.innerHTML = ''; return; }
  res.innerHTML = '<div class="msg">' + esc(t('searching')) + '</div>';
  const out = [], tn = TYPE_NAMES();
  for (const type of ['vod', 'series', 'live']) {
    try {
      const allowed = {};
      (await cats(type)).forEach(c => { allowed[c.id] = 1; });
      const m = (await streams(type)).filter(i => allowed[i.cat] && norm(i.title).indexOf(s) >= 0).slice(0, 40);
      if (m.length) out.push([tn[type], m]);
    } catch (e) { }
  }
  if (!document.body.contains(res)) return;
  res.innerHTML = '';
  if (!out.length) { res.innerHTML = '<div class="msg">' + esc(t('no_result')) + '</div>'; return; }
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
    '<p class="plot">' + esc(d.plot || '') + '</p>' + (d.cast ? '<p class="cast">' + esc(t('cast', { x: d.cast })) + '</p>' : '') +
    '<div class="line btns"></div></section></div></div>';
  const sc = $('.scroller', v), bl = $('.btns', v), all = progAll();

  if (it.type === 'vod') {
    const pr = all[progKey(it.id)];
    const can = pr && pr.p > 15000 && pr.p < pr.d * 0.95;
    const b = btn('▶  ' + (can ? t('resume_t', { t: fmtT(pr.p) }) : t('play')), () => playVod(d, true));
    b.dataset.k = 'play'; bl.appendChild(b);
    if (can) bl.appendChild(btn('↺  ' + t('from_start'), () => playVod(d, false)));
  } else if (it.type === 'series') {
    if (!eps.length) sc.insertAdjacentHTML('beforeend', '<div class="msg">' + esc(t('no_eps')) + '</div>');
    const h = hist().find(x => x.id === it.id);
    let si = h && h.ep ? eps.findIndex(e => String(e.id) === String(h.ep)) : -1;
    if (si >= 0) { const pr = all[progKey('ep:' + eps[si].id)]; if (pr && pr.d > 0 && pr.p > pr.d * 0.95 && si < eps.length - 1) si++; }
    const e0 = eps[Math.max(0, si)];
    if (e0) {
      const b = btn('▶  ' + t(si >= 0 ? 'resume_ep' : 'play_ep', { s: e0.season, e: e0.num }), () => playEp(d, eps, eps.indexOf(e0), true));
      b.dataset.k = 'play'; bl.appendChild(b);
    }
    if (eps.length) {
      const seasons = [];
      eps.forEach(e => { if (seasons.indexOf(e.season) < 0) seasons.push(e.season); });
      const sb = document.createElement('section');
      sb.className = 'blk seas';
      sb.innerHTML = '<div class="line"></div>';
      const eb = rowBlk(t('episodes'));
      const showSeason = s => {
        const list = eps.filter(e => e.season === s);
        const tr = $('.track', eb);
        tr.innerHTML = ''; tr.style.transform = ''; tr._last = null;
        list.forEach(e => {
          const pr = all[progKey('ep:' + e.id)];
          const item = { id: 'ep:' + e.id, type: 'ep', title: e.num + '. ' + (e.title || t('episode', { n: e.num })), poster: e.img || d.backdrop || d.poster,
            plot: e.plot, dur: e.dur, genre: 'S' + e.season + ' E' + e.num, prog: pr && pr.d > 0 ? Math.max(3, Math.min(100, (pr.p / pr.d * 100) | 0)) : 0 };
          const c = card(item);
          c.classList.add('ep');
          c._act = () => playEp(d, eps, eps.indexOf(e), true);
          c._long = null;
          tr.appendChild(c);
        });
        $$('.btn', sb).forEach(b => b.classList.toggle('sel', +b.dataset.s === s));
      };
      seasons.forEach(s => {
        const b = btn(t('season', { n: s }), () => { showSeason(s); focus($('.card', eb)); });
        b.dataset.s = s; b.dataset.k = 'season:' + s;
        $('.line', sb).appendChild(b);
      });
      if (seasons.length > 1) sc.appendChild(sb);
      sc.appendChild(eb);
      showSeason(e0 ? e0.season : seasons[0]);
    }
  }
  const fb = btn('', () => { toggleFav(d); fu(); });
  const fu = () => { fb.textContent = (isFav(d.id) ? '✓' : '＋') + '  ' + t('nav_mylist'); };
  fu();
  bl.appendChild(fb);
};

/* Profils (5 max par compte) */
PAGES.profiles = async (v, a) => {
  const manage = !!(a && a.manage), ps = profiles();
  v.innerHTML = '<div class="page prof"><h1>' + esc(t(manage ? 'manage_prof' : 'who')) + '</h1>' +
    '<div class="line plist"></div><div class="line pbtm"></div><div class="accn">' + esc(acc().name) + ' · ' + esc(t('n_prof', { n: ps.length, m: MAX_PROFILES })) + '</div></div>';
  const l = $('.plist', v);
  ps.forEach(p => {
    const d = document.createElement('div');
    d.className = 'f ptile';
    d.dataset.k = 'prof:' + p.id;
    d.innerHTML = '<div class="pav" style="background:' + COLORS[p.color % COLORS.length] + '">' + esc(initial(p.name)) + (manage ? '<span class="pen">✎</span>' : '') + '</div>' +
      '<div class="pn">' + esc(p.name) + (p.kids ? '<br><small>' + esc(t('kid')) + '</small>' : '') + '</div>';
    d._act = () => manage ? go('pedit', { id: p.id }) : pickProfile(p.id);
    l.appendChild(d);
  });
  if (ps.length < MAX_PROFILES) {
    const d = document.createElement('div');
    d.className = 'f ptile';
    d.innerHTML = '<div class="pav add">+</div><div class="pn">' + esc(t('add')) + '</div>';
    d._act = () => go('pedit', {});
    l.appendChild(d);
  }
  const bb = $('.pbtm', v);
  bb.appendChild(btn(t(manage ? 'done' : 'manage_prof'), () => render('profiles', manage ? null : { manage: true })));
  bb.appendChild(btn(t('accounts'), () => go('accounts')));
};
function pickProfile(id) {
  S.profId = id;
  LS.set('lastProf:' + S.accId, id);
  stack.length = 0;
  updateMe();
  const tl = cur && cur.classList.contains('ptile') ? cur : null;
  if (tl && !S.prefs.lowfx) {
    // Animation : le profil choisi grossit et disparaît, les autres s'effacent
    tl.classList.add('pick');
    if (tl.parentNode) tl.parentNode.classList.add('picking');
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
  v.innerHTML = '<div class="page"><div class="scroller form" data-mode="fit"><h1>' + esc(t(p.id ? 'edit_prof' : 'new_prof')) + '</h1>' +
    '<section class="blk"><label>' + esc(t('name')) + '</label><div class="line"><input class="f in" id="pn" maxlength="20" value="' + esc(p.name) + '"></div></section>' +
    '<section class="blk"><label>' + esc(t('color')) + '</label><div class="line" id="cols"></div></section>' +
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
  const ku = () => { kb.textContent = t('kids_prof', { v: t(kids ? 'yes' : 'no') }); };
  ku();
  $('#kl', v).appendChild(kb);
  const actl = $('#act', v);
  actl.appendChild(btn(t('save'), () => {
    const name = $('#pn', v).value.trim() || t('profile');
    const list = profiles();
    if (p.id) list.forEach(x => { if (x.id === p.id) { x.name = name; x.color = color; x.kids = kids; } });
    else {
      if (list.length >= MAX_PROFILES) { $('#err', v).textContent = t('max_prof', { n: MAX_PROFILES }); return; }
      list.push({ id: 'p' + Date.now(), name: name, color: color, kids: kids });
    }
    saveProfiles(list);
    updateMe();
    back();
  }));
  actl.appendChild(btn(t('cancel'), () => back()));
  if (p.id && ps.length > 1) actl.appendChild(btn(t('del'), () => {
    modal(t('del_q', { n: p.name }), esc(t('del_prof_txt')), [[t('del'), () => {
      saveProfiles(profiles().filter(x => x.id !== p.id));
      LS.delPrefix('p:' + S.accId + ':' + p.id + ':');
      N.clearProgress(S.accId + ':' + p.id + ':');
      if (S.profId === p.id) S.profId = null;
      back();
    }], [t('cancel')]]);
  }, 'danger'));
};

/* Comptes */
const accKind = a => a.type === 'xtream' ? 'Xtream Codes' : t(a.file ? 'm3u_file' : 'm3u_link');
PAGES.accounts = async v => {
  const sc = mkScroller(v, 'fit', '<h1 class="ph1" style="margin-top:36px">' + esc(t('accounts')) + '</h1>');
  sc.parentNode.classList.add('set');
  S.accounts.forEach(a => {
    const b = document.createElement('section');
    b.className = 'blk';
    b.innerHTML = '<div class="line"></div>';
    const l = $('.line', b);
    l.appendChild(btn((a.id === S.accId ? '✓ ' : '') + a.name + ' · ' + accKind(a), () => switchAccount(a.id), a.id === S.accId ? 'sel' : ''));
    l.appendChild(btn(t('del'), () => modal(t('del_acc_q'), esc(a.name) + '\n' + esc(t('del_acc_txt')), [[t('del'), () => delAccount(a)], [t('cancel')]]), 'danger'));
    sc.appendChild(b);
  });
  const b = document.createElement('section');
  b.className = 'blk';
  b.innerHTML = '<div class="line"></div>';
  $('.line', b).appendChild(btn('+ ' + t('add_acc'), () => go('login')));
  sc.appendChild(b);
};
function switchAccount(id) {
  S.accId = id;
  LS.set('accId', id);
  S.cache = {};
  S.profId = null;
  if (!profiles().length) saveProfiles([{ id: 'p' + Date.now(), name: t('profile') + ' 1', color: 0, kids: false }]);
  stack.length = 0;
  render('profiles', null, 'prof:' + LS.get('lastProf:' + id, ''));
}
function addAccount(ac) {
  S.accounts.push(ac);
  LS.set('accounts', S.accounts);
  switchAccount(ac.id);
}
function delAccount(a) {
  S.accounts = S.accounts.filter(x => x.id !== a.id);
  LS.set('accounts', S.accounts);
  LS.del('profiles:' + a.id);
  LS.delPrefix('p:' + a.id + ':');
  N.clearProgress(a.id + ':');
  if (a.file && has('deletePlaylist')) N.deletePlaylist(a.file);
  if (S.accId === a.id) {
    S.accId = null; S.profId = null; S.cache = {}; stack.length = 0;
    if (S.accounts.length) switchAccount(S.accounts[0].id); else render('login');
  } else render('accounts');
}

/* Connexion / ajout d'un compte */
async function makeXtream(server, user, pass, name) {
  server = String(server || '').trim(); user = String(user || '').trim(); pass = String(pass || '');
  if (!server || !user) throw new Error(t('fill_xt'));
  if (!/^https?:\/\//i.test(server)) server = 'http://' + server;
  server = server.replace(/\/(player_api\.php|get\.php|panel_api\.php).*$/i, '').replace(/\/+$/, '');
  const r = await getJSON(server + '/player_api.php?username=' + encodeURIComponent(user) + '&password=' + encodeURIComponent(pass));
  if (!r || !r.user_info || String(r.user_info.auth) !== '1') throw new Error(t('refused'));
  return { id: 'a' + Date.now(), type: 'xtream', name: name || user + ' @ ' + server.replace(/^https?:\/\//, ''), server: server, user: user, pass: pass,
    exp: r.user_info.exp_date ? +r.user_info.exp_date : null };
}
async function m3uAccount(url, name) {
  url = String(url || '').trim();
  if (!/^https?:\/\//i.test(url)) throw new Error(t('bad_url'));
  const m = url.match(/^(https?:\/\/[^\/]+)\/get\.php\?(.*)$/i);
  const q = m ? new URLSearchParams(m[2]) : null;
  if (q && q.get('username')) return makeXtream(m[1], q.get('username'), q.get('password') || '', name); // lien Xtream détecté
  const tx = await getText(url);
  if (tx.indexOf('#EXTINF') < 0) throw new Error(t('not_m3u'));
  return { id: 'a' + Date.now(), type: 'm3u', name: name || 'M3U', url: url };
}
// Données reçues du téléphone : { type: 'xtream' | 'm3u' | 'file', ... }
async function accountFrom(d) {
  if (d.type === 'xtream') return makeXtream(d.server, d.user, d.pass, d.name);
  if (d.type === 'file') {
    const tx = await localText(d.id);
    if (tx.indexOf('#EXTINF') < 0) throw new Error(t('not_m3u_file'));
    return { id: 'a' + Date.now(), type: 'm3u', name: d.name || t('m3u_file'), file: d.id };
  }
  return m3uAccount(d.url, d.name);
}
PAGES.login = async (v, a) => {
  let type = (a && a.type) || 'xtream';
  const fld = (id, lab, ty) => '<section class="blk"><label>' + esc(lab) + '</label><div class="line"><input class="f in" id="i_' + id + '" type="' + (ty || 'text') + '" autocomplete="off"></div></section>';
  const draw = () => {
    v.innerHTML = '<div class="page"><div class="scroller form" data-mode="fit"><div class="logo">IPAndroidTV</div><h1>' + esc(t('add_acc')) + '</h1>' +
      '<section class="blk"><div class="line" id="types"></div></section>' +
      (type === 'xtream'
        ? fld('server', t('f_server')) + fld('user', t('f_user')) + fld('pass', t('f_pass'), 'password') + fld('name', t('f_name'))
        : fld('url', t('f_url')) + fld('name', t('f_name'))) +
      '<section class="blk"><div class="line" id="act"></div></section><div class="err" id="err"></div></div></div>';
    [['xtream', 'Xtream Codes'], ['m3u', t('m3u_link')]].forEach(p => {
      const b = btn(p[1], () => { type = p[0]; draw(); focus($('.btn.sel', v)); }, type === p[0] ? 'sel' : '');
      $('#types', v).appendChild(b);
    });
    $('#act', v).appendChild(btn(t('connect'), submit));
    if (!MOB) $('#act', v).appendChild(btn(t('use_phone'), () => go('pair')));
    if (S.accounts.length) $('#act', v).appendChild(btn(t('cancel'), () => back()));
  };
  const val = id => { const e = $('#i_' + id, v); return e ? e.value.trim() : ''; };
  const submit = async () => {
    const err = $('#err', v);
    err.textContent = t('connecting');
    try {
      addAccount(type === 'xtream' ? await makeXtream(val('server'), val('user'), val('pass'), val('name')) : await m3uAccount(val('url'), val('name')));
    } catch (e) { err.textContent = t('error', { m: e.message || e }); }
  };
  draw();
};

/* ---------- Premier lancement : bienvenue → langue → thème → ajout du compte ---------- */
let helloT = null;
PAGES.welcome = async v => {
  v.innerHTML = '<div class="ob welcome"><div class="wlogo">IPAndroidTV</div><div class="hello"></div><div class="line obb"></div></div>';
  const h = $('.hello', v), b = btn('', () => go('olang'), 'sel');
  $('.obb', v).appendChild(b);
  let i = Math.max(0, LANGS.findIndex(L => L.c === LANG));
  const show = () => {
    const L = LANGS[i];
    h.classList.remove('in');
    h.textContent = L.hi;
    h.dir = L.c === 'ar' ? 'rtl' : 'ltr';
    h.classList.toggle('long', L.hi.length > 11);
    void h.offsetWidth; // relance l'animation
    h.classList.add('in');
    b.textContent = (I18N[L.c] && I18N[L.c].start) || t('start');
  };
  show();
  clearInterval(helloT);
  helloT = setInterval(() => {
    if (!document.body.contains(h)) { clearInterval(helloT); return; }
    i = (i + 1) % LANGS.length;
    show();
  }, 2600);
};
PAGES.olang = async (v, a) => {
  const set = !!(a && a.settings);
  v.innerHTML = '<div class="ob"><h1 class="obt">' + esc(t('ob_lang')) + '</h1><div class="obgrid"></div></div>';
  const g = $('.obgrid', v);
  for (let r = 0; r < LANGS.length; r += 3) {
    const l = document.createElement('div');
    l.className = 'line';
    LANGS.slice(r, r + 3).forEach(L => {
      const b = btn(L.n, () => {
        setLang(L.c);
        applyLang();
        if (set) back(); else go('otheme');
      }, 'lbtn' + (L.c === LANG ? ' sel' : ''));
      b.dataset.k = 'lang:' + L.c;
      if (L.c === 'ar') b.dir = 'rtl';
      l.appendChild(b);
    });
    g.appendChild(l);
  }
};
function tile(k, top, title, sub, fn, sel) {
  const b = document.createElement('div');
  b.className = 'f tile' + (sel ? ' sel' : '');
  b.dataset.k = k;
  b.innerHTML = top + '<b>' + esc(title) + '</b>' + (sub ? '<small>' + esc(sub) + '</small>' : '');
  b._act = fn;
  return b;
}
PAGES.otheme = async (v, a) => {
  const set = !!(a && a.settings);
  v.innerHTML = '<div class="ob"><h1 class="obt">' + esc(t('ob_theme')) + '</h1><p class="obsub">' + esc(t('ob_theme_sub')) + '</p>' +
    '<div class="line obgrid"></div><div class="line obb"></div></div>';
  const l = $('.obgrid', v), now = S.prefs.theme === 'light' ? 'light' : 'dark';
  [['dark', 'dk'], ['light', 'lt']].forEach(p => {
    const b = tile('th:' + p[0], '<div class="pv ' + p[1] + '"><i></i><i></i><i></i></div>', t(p[0]), '', () => {
      S.prefs.theme = p[0];
      savePrefs();
      applyTheme(); // aperçu immédiat
      $$('.tile', l).forEach(x => x.classList.toggle('sel', x === b));
    }, now === p[0]);
    l.appendChild(b);
  });
  $('.obb', v).appendChild(btn(t('next_btn'), () => (set ? back() : finishOnboarding())));
};
const IC_PHONE = '<div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="6" y="2" width="12" height="20" rx="2.5"/><path d="M11 18h2"/></svg></div>';
const IC_REMOTE = '<div class="ic"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="7" y="2" width="10" height="20" rx="5"/><circle cx="12" cy="8" r="2"/><path d="M12 14v.01M12 17v.01"/></svg></div>';
PAGES.ohow = async v => {
  v.innerHTML = '<div class="ob"><h1 class="obt">' + esc(t('ob_how')) + '</h1><p class="obsub">' + esc(t('ob_how_sub')) + '</p><div class="line obgrid"></div></div>';
  const l = $('.obgrid', v);
  l.appendChild(tile('how:phone', IC_PHONE, t('ob_phone'), t('ob_phone_sub'), () => go('pair'), true));
  l.appendChild(tile('how:remote', IC_REMOTE, t('ob_remote'), '', () => go('login')));
};
function finishOnboarding() {
  LS.set('onboarded', true);
  stack.length = 0;
  if (acc()) switchAccount(S.accId);
  else render(MOB ? 'login' : 'ohow');
}

/* ---------- Ajout depuis le téléphone (serveur local, même Wi-Fi) ---------- */
function pairMsg(s, cls) {
  const e = $('.pst');
  if (!e) return;
  e.textContent = s;
  e.className = 'pst' + (cls ? ' ' + cls : '');
}
PAGES.pair = async v => {
  let r = {};
  try { r = JSON.parse(has('pairStart') ? N.pairStart(phonePage()) : '{}') || {}; } catch (e) { r = {}; }
  v.innerHTML = '<div class="ob pair"><h1 class="obt">' + esc(t('pair_title')) + '</h1>' +
    (r.ok
      ? '<div class="pl"><div class="pqr">' + (r.qr || '') + '</div><div class="pi"><ol><li>' + esc(t('pair_s1')) + '</li><li>' + esc(t('pair_s2')) +
        '<div class="purl">' + esc(r.url) + '</div></li><li>' + esc(t('pair_s3')) + '</li></ol><div class="pst"></div>' +
        '<p class="pnote">' + esc(t('pair_local')) + '</p></div></div>'
      : '<div class="pst"></div>') +
    '<div class="line obb"></div></div>';
  const bl = $('.obb', v);
  if (r.ok) pairMsg(t('pair_wait'), '');
  else {
    pairMsg(t(r.err === 'nonet' ? 'pair_nonet' : 'pair_fail'), 'err');
    bl.appendChild(btn(t('retry'), () => render('pair'), 'sel'));
  }
  bl.appendChild(btn(t('use_remote'), () => go('login')));
};
// Petite page autonome servie au téléphone (traduite dans la langue de la TV)
function phonePage() {
  const T = { ok: t('ph_ok'), net: t('ph_net'), big: t('ph_big'), pick: t('ph_pick'), sending: t('ph_sending'), check: t('pair_check'),
    notm3u: t('not_m3u_file'), bad: t('error', { m: 'HTTP 400' }) };
  const f = (id, lab, ty) => '<label>' + esc(lab) + '<input id="' + id + '" type="' + (ty || 'text') + '" autocomplete="off" autocapitalize="none" spellcheck="false"></label>';
  return '<!doctype html><html lang="' + LANG + '"' + (LANG === 'ar' ? ' dir="rtl"' : '') + '><head><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width,initial-scale=1"><title>IPAndroidTV</title><style>' +
    'body{margin:0;padding:24px 18px 40px;font:16px system-ui,-apple-system,sans-serif;background:#0b0b0f;color:#eee}' +
    'h1{margin:0 0 4px;font-size:15px;letter-spacing:.08em;color:#e50914}h2{margin:0 0 18px;font-size:24px}' +
    '.tabs{display:flex;gap:6px;margin-bottom:18px}.tabs button{flex:1;padding:10px 4px;border:1px solid #333;border-radius:10px;background:#16161c;color:#bbb;font:inherit;font-size:14px}' +
    '.tabs .on{background:#fff;color:#000;border-color:#fff}label{display:block;margin:0 0 14px;font-size:13px;color:#aaa}' +
    'input{display:block;box-sizing:border-box;width:100%;margin-top:6px;padding:12px;border:1px solid #333;border-radius:10px;background:#16161c;color:#fff;font:inherit}' +
    '#go{width:100%;margin-top:6px;padding:14px;border:0;border-radius:12px;background:#e50914;color:#fff;font:600 17px system-ui,sans-serif}#go:disabled{opacity:.5}' +
    '#msg{margin-top:16px;min-height:22px}.ok{color:#3ddc84}.err{color:#ff6b6b}.n{margin-top:28px;font-size:12px;color:#777}' +
    '</style></head><body><h1>IPANDROIDTV</h1><h2>' + esc(t('ph_title')) + '</h2>' +
    '<div class="tabs"><button id="t_xtream">Xtream Codes</button><button id="t_m3u">' + esc(t('m3u_link')) + '</button><button id="t_file">' + esc(t('m3u_file')) + '</button></div>' +
    '<div id="p_xtream">' + f('server', t('f_server'), 'url') + f('user', t('f_user')) + f('pass', t('f_pass'), 'password') + f('name', t('f_name')) + '</div>' +
    '<div id="p_m3u">' + f('url', t('f_url'), 'url') + f('name2', t('f_name')) + '</div>' +
    '<div id="p_file"><label>' + esc(t('ph_file')) + '<input id="file" type="file" accept=".m3u,.m3u8,audio/x-mpegurl,application/x-mpegurl,text/plain"></label></div>' +
    '<button id="go">' + esc(t('ph_send')) + '</button><div id="msg"></div><p class="n">' + esc(t('pair_local')) + '</p>' +
    '<script>(' + phoneScript.toString() + ')(' + JSON.stringify(T).replace(/</g, '\\u003c') + ');<\/script></body></html>';
}
// Exécuté dans le navigateur du téléphone (pas dans l'appli)
function phoneScript(T) {
  var P = location.pathname.replace(/\/+$/, ''), tab = 'xtream', busy = false;
  var el = function (i) { return document.getElementById(i); };
  var val = function (i) { return el(i).value.trim(); };
  function sel(x) {
    tab = x;
    ['xtream', 'm3u', 'file'].forEach(function (k) { el('t_' + k).className = k === x ? 'on' : ''; el('p_' + k).style.display = k === x ? '' : 'none'; });
  }
  function msg(s, c) { var m = el('msg'); m.textContent = s; m.className = c || ''; }
  function free() { busy = false; el('go').disabled = false; }
  function poll() {
    fetch(P + '/status', { cache: 'no-store' }).then(function (r) { return r.json(); }).then(function (s) {
      if (s.state === 'ok') { msg(T.ok, 'ok'); return; }
      if (s.state === 'error') { msg(s.msg || T.net, 'err'); free(); return; }
      setTimeout(poll, 1000);
    }).catch(function () { msg(T.net, 'err'); free(); });
  }
  function send() {
    if (busy) return;
    var req;
    if (tab === 'file') {
      var f = el('file').files[0];
      if (!f) { msg(T.pick, 'err'); return; }
      if (f.size > 52428800) { msg(T.big, 'err'); return; }
      req = fetch(P + '/upload?n=' + encodeURIComponent(f.name), { method: 'POST', body: f });
    } else {
      var d = tab === 'xtream'
        ? { type: 'xtream', server: val('server'), user: val('user'), pass: val('pass'), name: val('name') }
        : { type: 'm3u', url: val('url'), name: val('name2') };
      req = fetch(P + '/submit', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(d) });
    }
    busy = true; el('go').disabled = true; msg(T.sending, '');
    req.then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (j) {
        if (!r.ok) { free(); msg(j.err === 'big' ? T.big : j.err === 'notm3u' ? T.notm3u : T.bad, 'err'); return; }
        msg(T.check, '');
        setTimeout(poll, 800);
      });
    }).catch(function () { free(); msg(T.net, 'err'); });
  }
  ['xtream', 'm3u', 'file'].forEach(function (k) { el('t_' + k).onclick = function () { sel(k); }; });
  el('go').onclick = send;
  sel('xtream');
}

/* Réglages */
PAGES.settings = async v => {
  const a = acc(), p = prof();
  const sc = mkScroller(v, 'fit', '<h1 class="ph1">' + esc(t('nav_settings')) + '</h1>');
  sc.parentNode.classList.add('set');
  const sec = (title, btns, html) => {
    const b = document.createElement('section');
    b.className = 'blk';
    b.innerHTML = '<h2>' + esc(title) + '</h2>' + (html || '') + '<div class="line"></div>';
    btns.forEach(x => $('.line', b).appendChild(x));
    sc.appendChild(b);
  };
  sec(t('profile_x', { n: p.name }), [btn(t('switch_prof'), () => go('profiles')), btn(t('edit_this'), () => go('pedit', { id: p.id }))]);
  sec(t('account_x', { n: a.name }), [btn(t('manage_acc'), () => go('accounts')), btn(t('reload'), () => { S.cache = {}; toast(t('reloaded')); })],
    a.exp ? '<p class="about">' + esc(t('valid_until', { d: new Date(a.exp * 1000).toLocaleDateString(langInfo().loc) })) + '</p>' : '');
  sec(t('language'), [btn(langInfo().n, () => go('olang', { settings: true }))]);
  const fb = btn('', () => { S.prefs.fmt = S.prefs.fmt === 'ts' ? 'm3u8' : 'ts'; savePrefs(); pu(); });
  const ab = btn('', () => { S.prefs.adult = !S.prefs.adult; savePrefs(); pu(); });
  const pu = () => {
    fb.textContent = t('live_fmt', { v: S.prefs.fmt === 'ts' ? 'MPEG-TS' : 'HLS (m3u8)' });
    ab.textContent = t('adult', { v: t(S.prefs.adult ? 'visible' : 'hidden') });
  };
  pu();
  sec(t('sec_play'), [fb, ab], '<p class="about">' + esc(t('fmt_hint')) + (MOB ? '<br>' + esc(t('swipe_hint')) : '') + '</p>');
  const xb = btn('', () => { S.prefs.lowfx = !S.prefs.lowfx; savePrefs(); applyFx(); xu(); });
  const xu = () => { xb.textContent = t('anims', { v: t(S.prefs.lowfx ? 'reduced' : 'enabled') }); };
  xu();
  const tb = btn(t('theme') + colon() + t(S.prefs.theme === 'light' ? 'light' : 'dark'), () => go('otheme', { settings: true }));
  sec(t('display'), [tb, xb], '<p class="about">' + esc(t('anim_hint')) + '</p>');
  sec(t('prof_data'), [
    btn(t('clear_hist'), () => modal(t('clear_hist_q'), esc(t('clear_hist_txt')), [[t('clear'), () => { LS.del(pk('hist')); N.clearProgress(progPrefix()); toast(t('hist_cleared')); }], [t('cancel')]])),
    btn(t('empty_list'), () => modal(t('empty_list_q'), '', [[t('empty'), () => { LS.del(pk('fav')); toast(t('list_emptied')); }], [t('cancel')]]))
  ]);
  sec(t('updates'), [btn(t('check_upd'), () => checkUpdate(true))],
    '<p class="about">' + esc(t('installed', { v: N.versionName(), e: t(MOB ? 'ed_mob' : 'ed_tv') })) + '</p>');
  sec(t('about'), [btn('aymane.one', () => N.openUrl('https://aymane.one')), btn('GitHub', () => N.openUrl('https://github.com/' + REPO))],
    '<p class="about"><b>IPAndroidTV</b> · ' + esc(t('about_alpha')) + '<br>' + esc(t('made_by')) + ' <b>Eyemane</b><br>' +
    esc(t('portfolio')) + colon() + '<b>aymane.one</b><br>' + esc(t('source')) + colon() + '<b>github.com/' + REPO + '</b><br>' + esc(t('about_disc')) + '</p>');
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
      modal(t('new_ver'), esc(t('upd_txt', { l: latest, m: mine })) + (notes ? '\n\n' + esc(notes) : ''),
        [[t('update'), () => startInstall(url)], [t('later')], [t('skip'), () => LS.set('skipBuild', latest)]]);
    } else if (manual) modal(t('no_upd'), esc(t('latest', { m: mine })), [[t('ok')]]);
  } catch (e) {
    if (manual) modal(t('check_fail'), esc(e.message || e), [[t('ok')]]);
  }
}
function startInstall(url) {
  modal(t('upd'), '<div id="updtxt">' + esc(t('dl', { p: 0 })) + '</div><div class="bar"><i id="updbar"></i></div>', [[t('hide')]]);
  N.installUpdate(url);
}

/* ---------- Modale & toast ---------- */
function modal(title, html, buttons) {
  const m = $('#modal');
  if (!modalOpen()) m._prev = cur;
  m.innerHTML = '<div class="box"><h3>' + esc(title) + '</h3><div class="mb">' + (html || '') + '</div><div class="line mbtns"></div></div>';
  (buttons || [[t('ok')]]).forEach(p => {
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
function toast(txt) {
  const e = $('#toast');
  e.textContent = txt;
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
    const el = $('#updtxt'), b = $('#updbar');
    if (el) el.textContent = p >= 100 ? t('opening') : t('dl', { p: p });
    if (b) b.style.width = p + '%';
  },
  updError(msg) {
    modal(t('upd_fail'), esc(msg) + '\n\n' + esc(t('upd_dl')) + '\ngithub.com/' + REPO + '/releases/latest', [[t('ok')]]);
  },
  // Compte envoyé par le téléphone : on le vérifie, on prévient le téléphone, puis on l'ajoute
  onPair(s) {
    let d;
    try { d = JSON.parse(s); } catch (e) { return; }
    if (!page || page.name !== 'pair') { if (d.type === 'file' && has('deletePlaylist')) N.deletePlaylist(d.id); return; }
    pairMsg(t('pair_check'), '');
    accountFrom(d).then(ac => {
      if (has('pairStatus')) N.pairStatus(JSON.stringify({ state: 'ok' }));
      pairMsg('✓ ' + ac.name, 'ok');
      S.accounts.push(ac);
      LS.set('accounts', S.accounts);
      // laisse au téléphone le temps d'afficher la confirmation avant de couper le serveur
      setTimeout(() => { if (page && page.name === 'pair') switchAccount(ac.id); }, 2500);
    }).catch(e => {
      if (d.type === 'file' && has('deletePlaylist')) N.deletePlaylist(d.id);
      const m = t('error', { m: e.message || e });
      if (has('pairStatus')) N.pairStatus(JSON.stringify({ state: 'error', msg: m }));
      pairMsg(m, 'err');
    });
  }
};

/* ---------- Démarrage ---------- */
function applyFx() { document.body.classList.toggle('lowfx', !!S.prefs.lowfx); }
function applyTheme() { document.body.classList.toggle('light', S.prefs.theme === 'light'); }
function applyLang() {
  document.documentElement.lang = LANG;
  document.documentElement.classList.toggle('rtl', LANG === 'ar'); // textes arabes de droite à gauche
  $$('[data-i18n]').forEach(e => { e.textContent = t(e.dataset.i18n); });
}
function clock() { const d = new Date(); $('#clock').textContent = pad(d.getHours()) + ':' + pad(d.getMinutes()); }
function boot() {
  applyFx();
  applyTheme();
  applyLang();
  S.accounts = LS.get('accounts', []);
  S.accId = LS.get('accId', null);
  if (!acc() && S.accounts.length) S.accId = S.accounts[0].id;
  $$('.nb').forEach(n => { n._act = () => { stack.length = 0; render(n.dataset.page); }; });
  $('#me')._act = () => go('profiles');
  clock();
  setInterval(clock, 10000);
  // Mobile : l'en-tête devient opaque quand on fait défiler
  if (MOB) $('#view').addEventListener('scroll', e => $('#top').classList.toggle('solid', e.target.scrollTop > 20), { passive: true });
  // Premier lancement (ou première ouverture après cette mise à jour) : accueil façon « setup »
  if (!LS.get('onboarded', false)) { render('welcome'); return; }
  if (!acc()) render(MOB ? 'login' : 'ohow');
  else {
    if (!profiles().length) saveProfiles([{ id: 'p' + Date.now(), name: t('profile') + ' 1', color: 0, kids: false }]);
    render('profiles', null, 'prof:' + LS.get('lastProf:' + S.accId, ''));
  }
  setTimeout(() => checkUpdate(false), 3000);
}
boot();
