/* IPAndroidTV — logique de l'interface (navigation télécommande, Xtream Codes, M3U, EPG, favoris, reprise). */
(function () {
'use strict';

/* ================= Utilitaires ================= */
const N = window.Native || null;
const IN_APP = location.host === 'appassets.androidplatform.net';
const $ = (s, r) => (r || document).querySelector(s);
const $$ = (s, r) => Array.prototype.slice.call((r || document).querySelectorAll(s));
const ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ESC[c]);
const cssq = s => String(s).replace(/["\\]/g, '\\$&');
const num = v => { const n = parseFloat(v); return isNaN(n) ? 0 : n; };
const arr = v => Array.isArray(v) ? v : (v && typeof v === 'object' ? Object.keys(v).map(k => v[k]) : []);
const first = v => Array.isArray(v) ? (v[0] || '') : (typeof v === 'string' ? v : '');
const yearOf = s => { const m = String(s || '').match(/\b(19|20)\d{2}\b/); return m ? m[0] : ''; };
const pad = n => (n < 10 ? '0' : '') + n;
const hhmm = ms => { const d = new Date(ms); return pad(d.getHours()) + ':' + pad(d.getMinutes()); };
const norm = s => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, ' ').trim();
const enc = encodeURIComponent;
const rem = () => window.innerWidth / 128;
const ADULT = /(adult|xxx|porn|\+ ?18|18 ?\+|erotic|for adults)/i;
const PLAY = '<svg viewBox="0 0 24 24"><path d="M7 4.5v15l13-7.5z"/></svg>';
const DAYS = ['dim.', 'lun.', 'mar.', 'mer.', 'jeu.', 'ven.', 'sam.'];

function hash(s) { let h = 5381; for (let i = 0; i < s.length; i++) h = ((h << 5) + h + s.charCodeAt(i)) | 0; return (h >>> 0).toString(36); }
function b64(s) {
  if (!s) return '';
  try {
    const bin = atob(s); const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder('utf-8').decode(bytes);
  } catch (e) { return String(s); }
}
function tsOf(ts, str) { if (num(ts)) return num(ts) * 1000; const t = Date.parse(String(str || '').replace(' ', 'T')); return isNaN(t) ? 0 : t; }
function dayLabel(ms) {
  const d = new Date(ms), t = new Date();
  const a = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const b = new Date(t.getFullYear(), t.getMonth(), t.getDate()).getTime();
  const diff = Math.round((b - a) / 86400000);
  if (diff === 0) return 'Aujourd’hui';
  if (diff === 1) return 'Hier';
  return DAYS[d.getDay()] + ' ' + d.getDate() + '/' + pad(d.getMonth() + 1);
}
function fmtTime(ms) { const s = Math.floor(ms / 1000), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60); return h ? h + ' h ' + pad(m) : m + ' min'; }
function hostOf(u) { try { return new URL(u).hostname; } catch (e) { return u; } }
function initials(n) { const w = String(n || '').replace(/[^\p{L}\p{N} ]/gu, ' ').trim().split(/\s+/); return ((w[0] || '').charAt(0) + (w[1] || '').charAt(0)).toUpperCase() || 'TV'; }

/* ================= Stockage ================= */
const S = {
  get(k, d) { try { const v = localStorage.getItem(k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* stockage plein */ } }
};
let accounts = S.get('accounts', []);
let acc = null;
const settings = Object.assign({ hideAdult: false, liveFmt: 'auto' }, S.get('settings', {}));
const saveSettings = () => S.set('settings', settings);

/* ================= Données ================= */
const D = {};
let epgCache = {};
const epgQ = [];
let epgBusy = 0;
let heroItem = null;
let section = '';
let hoverT = null;
let loading = false;

function resetData() {
  D.ready = false; D.info = null;
  D.live = []; D.vod = []; D.series = [];
  D.liveCats = []; D.vodCats = []; D.seriesCats = [];
  D.idx = {}; D.catNames = {}; D.hidden = {}; D.counts = {};
  D.vodRecent = []; D.seriesRecent = [];
  epgCache = {}; epgQ.length = 0;
}
const reg = it => (D.idx[it.kind + ':' + it.id] = it);
const getItem = (kind, id) => D.idx[kind + ':' + id];
const vis = list => settings.hideAdult ? list.filter(it => !D.hidden[it.sec + ':' + it.cat]) : list;
const visCats = (cats, sec) => settings.hideAdult ? cats.filter(c => !D.hidden[sec + ':' + c.id]) : cats;
const catName = it => D.catNames[it.sec + ':' + it.cat] || '';

/* ================= Réseau ================= */
const px = u => IN_APP ? '/proxy?u=' + enc(u) : u;
async function httpText(url) {
  let r;
  try { r = await fetch(px(url), { cache: 'no-store' }); }
  catch (e) { throw new Error('Serveur injoignable. Vérifiez l’adresse et la connexion Internet.'); }
  const t = await r.text();
  if (!r.ok) {
    if (r.status === 401 || r.status === 403) throw new Error('Accès refusé par le serveur (' + r.status + '). Vérifiez vos identifiants ou votre abonnement.');
    if (r.status === 502 && IN_APP) throw new Error('Serveur injoignable : ' + t.slice(0, 160));
    throw new Error('Le serveur a répondu avec l’erreur ' + r.status + '.');
  }
  return t;
}
async function httpJSON(url) {
  const t = (await httpText(url)).replace(/^\uFEFF/, '').trim();
  if (!t) return null;
  try { return JSON.parse(t); } catch (e) { throw new Error('Réponse illisible : ce serveur ne semble pas compatible Xtream Codes.'); }
}

/* ================= Xtream Codes ================= */
const xApi = () => acc.server + '/player_api.php?username=' + enc(acc.user) + '&password=' + enc(acc.pass);
const xUrl = (type, id, ext) => acc.server + '/' + type + '/' + enc(acc.user) + '/' + enc(acc.pass) + '/' + id + '.' + ext;
function liveExt() {
  if (settings.liveFmt === 'ts' || settings.liveFmt === 'm3u8') return settings.liveFmt;
  const f = D.info && D.info.allowed_output_formats;
  if (Array.isArray(f) && f.length && f.indexOf('ts') < 0 && f.indexOf('m3u8') >= 0) return 'm3u8';
  return 'ts';
}
function normServer(s) {
  s = String(s || '').trim();
  if (!s) return '';
  if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
  return s.replace(/\/(player_api|get|xmltv|panel_api)\.php.*$/i, '').replace(/\/+$/, '');
}
function fromGetPhp(u) {
  try {
    const x = new URL(/^https?:\/\//i.test(u) ? u : 'http://' + u);
    if (/\/get\.php$/i.test(x.pathname) && x.searchParams.get('username')) {
      return { server: x.origin + x.pathname.replace(/\/get\.php$/i, ''), user: x.searchParams.get('username'), pass: x.searchParams.get('password') || '' };
    }
  } catch (e) { /* pas une URL */ }
  return null;
}
async function loadXtream(step) {
  step('Connexion au serveur…');
  const auth = await httpJSON(xApi());
  if (!auth || typeof auth !== 'object' || !auth.user_info) throw new Error('Ce serveur ne répond pas comme un serveur Xtream Codes. Vérifiez l’adresse (avec le port).');
  if (String(auth.user_info.auth) === '0') throw new Error('Identifiant ou mot de passe incorrect.');
  D.info = auth.user_info;
  const q = a => httpJSON(xApi() + '&action=' + a).catch(() => null);
  step('Chargement des catégories…');
  const c = await Promise.all([q('get_live_categories'), q('get_vod_categories'), q('get_series_categories')]);
  step('Chargement des chaînes, films et séries…');
  const s = await Promise.all([q('get_live_streams'), q('get_vod_streams'), q('get_series')]);
  const cat = x => ({ id: String(x.category_id), name: x.category_name || 'Sans nom' });
  D.liveCats = arr(c[0]).filter(Boolean).map(cat);
  D.vodCats = arr(c[1]).filter(Boolean).map(cat);
  D.seriesCats = arr(c[2]).filter(Boolean).map(cat);
  D.live = arr(s[0]).filter(x => x && x.stream_id != null).map(x => reg({
    kind: 'live', sec: 'live', id: String(x.stream_id), num: num(x.num), name: String(x.name || ''), logo: x.stream_icon || '',
    cat: String(x.category_id), archive: num(x.tv_archive) > 0, archiveDays: num(x.tv_archive_duration)
  }));
  D.vod = arr(s[1]).filter(x => x && x.stream_id != null).map(x => reg({
    kind: 'vod', sec: 'vod', id: String(x.stream_id), name: String(x.name || ''), img: x.stream_icon || '', cat: String(x.category_id),
    rating: num(x.rating), added: num(x.added), ext: x.container_extension || 'mp4', year: yearOf(x.year || x.releaseDate || x.name), plot: x.plot || ''
  }));
  D.series = arr(s[2]).filter(x => x && x.series_id != null).map(x => reg({
    kind: 'series', sec: 'series', id: String(x.series_id), name: String(x.name || ''), img: x.cover || '', backdrop: first(x.backdrop_path),
    plot: x.plot || '', genre: x.genre || '', year: yearOf(x.releaseDate || x.release_date || x.year), rating: num(x.rating),
    cat: String(x.category_id), added: num(x.last_modified)
  }));
  if (!D.live.length && !D.vod.length && !D.series.length) throw new Error('Connexion réussie, mais aucun contenu n’a pu être chargé (serveur lent ou compte vide). Réessayez.');
}
async function vodInfo(m) {
  if (m._info || m.url || acc.type !== 'xtream') return m._info || null;
  const j = await httpJSON(xApi() + '&action=get_vod_info&vod_id=' + m.id).catch(() => null);
  const i = (j && j.info && typeof j.info === 'object') ? j.info : {};
  m._info = i;
  m.plot = m.plot || i.plot || i.description || '';
  m.backdrop = m.backdrop || first(i.backdrop_path) || '';
  m.genre = i.genre || m.genre || '';
  m.duration = i.duration || '';
  m.cast = i.cast || i.actors || '';
  m.director = i.director || '';
  if (!m.year) m.year = yearOf(i.releasedate || i.release_date);
  if (!m.rating && i.rating) m.rating = num(i.rating);
  if (j && j.movie_data && j.movie_data.container_extension) m.ext = j.movie_data.container_extension;
  if (!m.img && (i.movie_image || i.cover_big)) m.img = i.movie_image || i.cover_big;
  return i;
}
async function seriesInfo(s) {
  if (s._data) return s._data;
  const j = await httpJSON(xApi() + '&action=get_series_info&series_id=' + s.id);
  const info = (j && j.info && typeof j.info === 'object') ? j.info : {};
  if (!s.plot) s.plot = info.plot || '';
  if (!s.backdrop) s.backdrop = first(info.backdrop_path);
  if (!s.genre) s.genre = info.genre || '';
  s.cast = info.cast || ''; s.director = info.director || '';
  if (!s.year) s.year = yearOf(info.releaseDate || info.release_date);
  if (!s.img && info.cover) s.img = info.cover;
  const eps = {};
  const src = j && j.episodes;
  const keys = src && typeof src === 'object' ? Object.keys(src) : [];
  keys.forEach(k => arr(src[k]).forEach(e => {
    if (!e || e.id == null) return;
    const sn = (e.season != null && e.season !== '') ? num(e.season) : num(k);
    const inf = (e.info && typeof e.info === 'object') ? e.info : {};
    (eps[sn] = eps[sn] || []).push({
      id: String(e.id), season: sn, num: num(e.episode_num), title: String(e.title || ''), plot: inf.plot || '',
      img: inf.movie_image || inf.cover_big || '', dur: inf.duration || '', url: xUrl('series', e.id, e.container_extension || 'mp4')
    });
  }));
  const seasons = Object.keys(eps).map(Number).sort((a, b) => a - b);
  seasons.forEach(n => eps[n].sort((a, b) => a.num - b.num));
  s._data = { seasons, eps };
  return s._data;
}
async function shortEpg(id) {
  const c = epgCache[id];
  if (c && Date.now() - c.t < 600000) return c.list;
  if (!acc || acc.type !== 'xtream') return [];
  const j = await httpJSON(xApi() + '&action=get_short_epg&stream_id=' + id + '&limit=8').catch(() => null);
  const now = Date.now();
  const list = arr(j && j.epg_listings).filter(Boolean).map(p => ({
    title: b64(p.title), desc: b64(p.description), start: tsOf(p.start_timestamp, p.start), end: tsOf(p.stop_timestamp, p.end || p.stop)
  })).filter(p => p.end > now).sort((a, b) => a.start - b.start);
  epgCache[id] = { t: Date.now(), list };
  return list;
}
function queueEpg(id) { epgQ.push(id); setTimeout(pumpEpg, 0); }
function pumpEpg() {
  while (epgBusy < 4 && epgQ.length) {
    const id = epgQ.shift();
    epgBusy++;
    shortEpg(id).then(l => fillGuide(id, l), () => {}).then(() => { epgBusy--; pumpEpg(); });
  }
}

/* ================= M3U ================= */
function parseM3U(text) {
  const out = []; let cur = null;
  const lines = text.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const l = lines[i].trim();
    if (!l) continue;
    if (l.indexOf('#EXTINF') === 0) {
      let q = false, cut = -1;
      for (let j = 0; j < l.length; j++) {
        const ch = l[j];
        if (ch === '"') q = !q;
        else if (ch === ',' && !q) { cut = j; break; }
      }
      if (cut < 0) cut = l.lastIndexOf(',');
      const head = cut >= 0 ? l.slice(0, cut) : l;
      const attrs = {}; const re = /([\w-]+)="([^"]*)"/g; let m;
      while ((m = re.exec(head))) attrs[m[1].toLowerCase()] = m[2];
      cur = { attrs, name: cut >= 0 ? l.slice(cut + 1).trim() : '' };
    } else if (l.indexOf('#EXTGRP:') === 0) {
      if (cur && !cur.attrs['group-title']) cur.attrs['group-title'] = l.slice(8).trim();
    } else if (l[0] !== '#') {
      const it = cur || { attrs: {}, name: '' };
      it.url = l; out.push(it); cur = null;
    }
  }
  return out;
}
async function loadM3U(step) {
  step('Téléchargement de la playlist…');
  const text = await httpText(acc.url);
  if (text.indexOf('#EXTINF') < 0) throw new Error('Ce lien ne renvoie pas une playlist M3U valide.');
  step('Analyse de la playlist…');
  const list = parseM3U(text);
  const seen = { live: Object.create(null), vod: Object.create(null), series: Object.create(null) };
  const cats = { live: [], vod: [], series: [] };
  list.forEach(it => {
    const u = it.url;
    const sec = /\/series\//i.test(u) ? 'series' : ((/\/movie\//i.test(u) || /\.(mp4|mkv|avi|mov|m4v|wmv|webm)(\?|$)/i.test(u)) ? 'vod' : 'live');
    const g = it.attrs['group-title'] || 'Sans catégorie';
    if (!seen[sec][g]) { seen[sec][g] = 1; cats[sec].push({ id: g, name: g }); }
    const name = it.name || it.attrs['tvg-name'] || 'Sans nom';
    const logo = it.attrs['tvg-logo'] || '';
    const id = 'm' + hash(u);
    if (sec === 'live') D.live.push(reg({ kind: 'live', sec, id, num: D.live.length + 1, name, logo, cat: g, url: u }));
    else (sec === 'vod' ? D.vod : D.series).push(reg({ kind: 'vod', sec, id, name, img: logo, cat: g, rating: 0, added: 0, year: yearOf(name), plot: '', url: u }));
  });
  D.liveCats = cats.live; D.vodCats = cats.vod; D.seriesCats = cats.series;
  if (!D.live.length && !D.vod.length && !D.series.length) throw new Error('La playlist est vide.');
}
function finishLoad() {
  D.live.sort((a, b) => (a.num || 1e9) - (b.num || 1e9));
  [['live', D.liveCats], ['vod', D.vodCats], ['series', D.seriesCats]].forEach(p => p[1].forEach(c => {
    D.catNames[p[0] + ':' + c.id] = c.name;
    if (ADULT.test(c.name)) D.hidden[p[0] + ':' + c.id] = 1;
  }));
  [D.live, D.vod, D.series].forEach(list => list.forEach(it => { const k = it.sec + ':' + it.cat; D.counts[k] = (D.counts[k] || 0) + 1; }));
  D.vodRecent = D.vod.slice().sort((a, b) => b.added - a.added);
  D.seriesRecent = D.series.slice().sort((a, b) => b.added - a.added);
  D.ready = true;
  updateAvatar();
}

/* ================= Favoris, historique, progression ================= */
const favKey = () => 'fav:' + acc.id;
function favs() { const f = S.get(favKey(), {}) || {}; f.live = f.live || []; f.vod = f.vod || []; f.series = f.series || []; return f; }
const isFav = (kind, id) => favs()[kind].indexOf(id) >= 0;
function toggleFav(kind, id) {
  const f = favs(), a = f[kind], i = a.indexOf(id);
  if (i >= 0) a.splice(i, 1); else a.unshift(id);
  S.set(favKey(), f);
  toast(i >= 0 ? 'Retiré de vos favoris' : 'Ajouté à vos favoris');
  return i < 0;
}
const histKey = () => 'hist:' + acc.id;
function addHist(e) { e.t = Date.now(); const h = S.get(histKey(), []).filter(x => x.k !== e.k); h.unshift(e); S.set(histKey(), h.slice(0, 80)); }
const pkey = (kind, id) => acc.id + '|' + kind + '|' + id;
function progressMap() { try { return N && N.progress ? JSON.parse(N.progress()) : {}; } catch (e) { return {}; } }
function progOf(pm, key) { const p = pm[key]; return p && p.d > 0 ? Math.min(1, p.p / p.d) : 0; }
function resumable(p) { return p && p.p > 15000 && p.d > 0 && p.p / p.d < 0.95; }

/* ================= Lecture (lecteur natif) ================= */
function play(items, index) {
  if (!items.length) return;
  index = Math.max(0, Math.min(index || 0, items.length - 1));
  if (N && N.play) N.play(JSON.stringify({ items, index }));
  else window.open(items[index].url, '_blank');
}
const chUrl = c => c.url || xUrl('live', c.id, liveExt());
const movieUrl = m => m.url || xUrl('movie', m.id, m.ext || 'mp4');
function playChannels(list, idx) {
  const c = list[idx]; if (!c) return;
  addHist({ k: 'live:' + c.id, kind: 'live', id: c.id });
  play(list.map(x => ({ url: chUrl(x), title: (x.num ? x.num + '  ' : '') + x.name, subtitle: catName(x), key: '', live: true })), idx);
}
function playMovie(m, fromStart) {
  const key = pkey('vod', m.id);
  if (fromStart && N && N.clearProgress) N.clearProgress(key);
  addHist({ k: 'vod:' + m.id, kind: 'vod', id: m.id, title: m.name, img: m.backdrop || m.img, url: movieUrl(m), key });
  play([{ url: movieUrl(m), title: m.name, subtitle: m.year || '', key, live: false }], 0);
}
const epLabel = x => 'S' + x.season + ' · É' + x.num + (x.title ? ' — ' + cleanEp(x.title) : '');
function cleanEp(t) { const c = String(t || '').replace(/^.*?S\d+\s*E\d+\s*[-–:]?\s*/i, '').trim(); return c || String(t || ''); }
function playEpisodes(s, eps, idx, fromStart) {
  const e = eps[idx]; if (!e) return;
  const key = pkey('ep', e.id);
  if (fromStart && N && N.clearProgress) N.clearProgress(key);
  addHist({ k: 'ep:' + e.id, kind: 'ep', id: e.id, seriesId: s.id, title: s.name, sub: epLabel(e), img: e.img || s.backdrop || s.img, url: e.url, key, season: e.season, en: e.num });
  play(eps.map(x => ({ url: x.url, title: s.name, subtitle: epLabel(x), key: pkey('ep', x.id), live: false })), idx);
}

/* ================= Rendu HTML ================= */
const img = (src, name) => '<div class="ph">' + esc(name) + '</div>' + (src ? '<img loading="lazy" src="' + esc(src) + '" alt="" onerror="this.remove()">' : '');
const logo = c => '<span class="lg"><em>' + esc(initials(c.name)) + '</em>' + (c.logo ? '<img loading="lazy" src="' + esc(c.logo) + '" alt="" onerror="this.remove()">' : '') + '</span>';
const row = (title, inner, id) => inner ? '<section class="row"' + (id ? ' id="' + id + '"' : '') + '><h2>' + esc(title) + '</h2><div class="hrow">' + inner + '</div></section>' : '';
function poster(it, i, hover) {
  return '<div class="f card" tabindex="-1" data-act="open" data-k="' + it.kind + '" data-id="' + esc(it.id) + '"' +
    (i != null ? ' data-i="' + i + '"' : '') + (hover ? ' data-hover="hero"' : '') + '>' + img(it.img, it.name) +
    '<div class="cap">' + esc(it.name) + '</div></div>';
}
function chCard(c, hover) {
  return '<div class="f card ch" tabindex="-1" data-act="playOne" data-k="live" data-id="' + esc(c.id) + '"' + (hover ? ' data-hover="hero"' : '') + '>' +
    (c.logo ? '<img loading="lazy" src="' + esc(c.logo) + '" alt="" onerror="this.remove()">' : '') + '<div class="chname">' + esc(c.name) + '</div></div>';
}
function metaHtml(it) {
  const p = [];
  if (it.year) p.push(esc(it.year));
  if (it.rating) p.push('<span class="tag">★ ' + (Math.round(it.rating * 10) / 10) + '</span>');
  if (it.duration) p.push(esc(it.duration));
  p.push(it.kind === 'series' ? 'Série' : it.kind === 'live' ? 'Chaîne TV' : (it.sec === 'series' ? 'Épisode' : 'Film'));
  const g = it.genre || catName(it);
  if (g) p.push(esc(g));
  return '<div class="meta">' + p.join('<i>•</i>') + '</div>';
}
function setBg(it) {
  const bg = $('#bg');
  const url = it ? (it.backdrop || it.img || '') : '';
  if (!url) { bg.classList.remove('on'); return; }
  bg.classList.toggle('poster', !it.backdrop);
  $('#bgImg').style.backgroundImage = 'url("' + String(url).replace(/["\\\n\r]/g, '') + '")';
  bg.classList.add('on');
}
function lazy(c, items, render, batch) { c._lazy = { items, render, n: 0, batch: batch || 60 }; c.innerHTML = ''; lazyAppend(c); }
function lazyAppend(c) {
  const L = c._lazy;
  if (!L || L.n >= L.items.length) return;
  const end = Math.min(L.items.length, L.n + L.batch);
  let h = '';
  for (let i = L.n; i < end; i++) h += L.render(L.items[i], i);
  L.n = end;
  c.insertAdjacentHTML('beforeend', h);
}

/* ================= Pages (pile) ================= */
const pagesEl = $('#pages'), topEl = $('#top'), modalEl = $('#modal');
const topPage = () => pagesEl.lastElementChild;
function showPage(html, opts) {
  opts = opts || {};
  const cur = topPage();
  if (cur) { cur._focus = document.activeElement; cur.classList.add('under'); }
  const p = document.createElement('div');
  p.className = 'page';
  p.innerHTML = html;
  p._o = opts;
  pagesEl.appendChild(p);
  topEl.classList.toggle('hidden', !!opts.full);
  if (opts.mount) opts.mount(p);
  focusIn(p, opts.focus);
  return p;
}
function setRoot(html, opts) {
  $$('.page', pagesEl).forEach(p => p.remove());
  return showPage(html, opts);
}
function popPage() {
  if (pagesEl.children.length <= 1) return false;
  topPage().remove();
  const prev = topPage();
  prev.classList.remove('under');
  topEl.classList.toggle('hidden', !!prev._o.full);
  if (prev._o.show) prev._o.show(prev);
  const f = prev._focus;
  if (f && (prev.contains(f) || topEl.contains(f))) focusEl(f); else focusIn(prev);
  return true;
}
function focusEl(el) { if (!el || !el.focus) return; try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); } }
function focusIn(root, sel) { if (!root) return; focusEl((sel && $(sel, root)) || $('.f', root)); }

/* ================= Fenêtres, chargement, notifications ================= */
let modalPrev = null, modalYes = null;
const modalOpen = () => !modalEl.classList.contains('hidden');
function openModal(html, cls) { modalPrev = document.activeElement; modalEl.className = cls || ''; modalEl.innerHTML = '<div class="mbox">' + html + '</div>'; focusIn(modalEl); }
function closeModal() {
  if (!modalOpen()) return;
  modalEl.className = 'hidden'; modalEl.innerHTML = ''; modalYes = null;
  if (modalPrev && document.contains(modalPrev)) focusEl(modalPrev);
  modalPrev = null;
}
function confirmBox(text, yes, fn) {
  openModal('<h3>' + esc(text) + '</h3><div class="btns"><button class="f btn primary" data-act="mYes">' + esc(yes) + '</button><button class="f btn" data-act="mClose">Annuler</button></div>');
  modalYes = fn;
}
function loader(text) { loading = true; $('#loaderText').textContent = text; $('#loader').classList.remove('hidden'); }
function unloader() { loading = false; $('#loader').classList.add('hidden'); }
let toastT = null;
function toast(t) { const el = $('#toast'); el.textContent = t; el.classList.add('on'); clearTimeout(toastT); toastT = setTimeout(() => el.classList.remove('on'), 2600); }

/* ================= Navigation télécommande ================= */
function candidates() {
  if (modalOpen()) return $$('.f', modalEl);
  const p = topPage();
  let list = p ? $$('.f', p) : [];
  if (!topEl.classList.contains('hidden')) list = $$('.f', topEl).concat(list);
  return list;
}
function move(dir) {
  const cur = document.activeElement;
  const all = candidates();
  if (!cur || all.indexOf(cur) < 0) { focusIn(modalOpen() ? modalEl : topPage()); return; }
  const r = cur.getBoundingClientRect();
  const cx = r.left + r.width / 2, cy = r.top + r.height / 2;
  const H = dir === 'left' || dir === 'right';
  const rowEl = cur.closest('.hrow');
  let best = null, bs = Infinity;
  for (let i = 0; i < all.length; i++) {
    const el = all[i];
    if (el === cur) continue;
    if (H && rowEl && el.closest('.hrow') !== rowEl) continue;
    const e = el.getBoundingClientRect();
    if (!e.width || !e.height) continue;
    const ex = e.left + e.width / 2, ey = e.top + e.height / 2;
    let main, gap, off;
    if (dir === 'right') {
      if (ex <= cx + 1 || e.left < r.left + r.width * 0.5) continue;
      main = e.left - r.right; gap = Math.max(0, e.top - r.bottom, r.top - e.bottom); off = Math.abs(ey - cy);
    } else if (dir === 'left') {
      if (ex >= cx - 1 || e.right > r.right - r.width * 0.5) continue;
      main = r.left - e.right; gap = Math.max(0, e.top - r.bottom, r.top - e.bottom); off = Math.abs(ey - cy);
    } else if (dir === 'down') {
      if (ey <= cy + 1 || e.top < r.top + r.height * 0.5) continue;
      main = e.top - r.bottom; gap = Math.max(0, e.left - r.right, r.left - e.right); off = Math.abs(ex - cx);
    } else {
      if (ey >= cy - 1 || e.bottom > r.bottom - r.height * 0.5) continue;
      main = r.top - e.bottom; gap = Math.max(0, e.left - r.right, r.left - e.right); off = Math.abs(ex - cx);
    }
    const score = Math.max(0, main) + gap * (H ? 4 : 1.2) + off * 0.15;
    if (score < bs) { bs = score; best = el; }
  }
  if (best) focusEl(best);
}
function scrollInto(sc, el, axis) {
  const s = sc.getBoundingClientRect(), r = el.getBoundingClientRect(), u = rem();
  if (axis === 'x') {
    const padL = 6.4 * u, padR = 8 * u;
    if (r.left < s.left + padL) sc.scrollLeft += r.left - s.left - padL;
    else if (r.right > s.right - padR) sc.scrollLeft += r.right - s.right + padR;
  } else {
    const top = (sc.dataset.top ? num(sc.dataset.top) : 4) * u, bottom = 5 * u;
    if (r.top < s.top + top) sc.scrollTop += r.top - s.top - top;
    else if (r.bottom > s.bottom - bottom) sc.scrollTop += r.bottom - s.bottom + bottom;
  }
}
const HOVER = {};
const ACT = {};

document.addEventListener('focusin', e => {
  const el = e.target;
  if (!el || !el.classList || !el.classList.contains('f')) return;
  for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
    if (p.classList.contains('hrow')) scrollInto(p, el, 'x');
    else if (p.classList.contains('vs')) {
      if (el.hasAttribute('data-st')) p.scrollTop = 0; else scrollInto(p, el, 'y');
    }
  }
  const par = el.parentElement;
  if (par && par._lazy && el.dataset.i != null && num(el.dataset.i) >= par._lazy.n - 18) lazyAppend(par);
  clearTimeout(hoverT);
  const h = el.dataset.hover;
  if (h && HOVER[h]) hoverT = setTimeout(() => { if (document.activeElement === el) HOVER[h](el.dataset, el); }, 260);
});
document.addEventListener('focusout', e => { if (e.target) e.target._edit = false; });

function inputEnter(t) {
  if (!t._edit) { t._edit = true; if (N && N.showKeyboard) N.showKeyboard(); return; }
  t._edit = false;
  if (N && N.hideKeyboard) N.hideKeyboard();
  const a = t.dataset.enter;
  if (a && ACT[a]) ACT[a](t.dataset, t); else move('down');
}

document.addEventListener('keydown', e => {
  const kc = e.keyCode;
  if (loading) { e.preventDefault(); return; }
  const t = document.activeElement;
  const input = !!t && t.tagName === 'INPUT';
  const dir = kc === 37 ? 'left' : kc === 38 ? 'up' : kc === 39 ? 'right' : kc === 40 ? 'down' : null;
  if (dir) {
    if (input && (dir === 'left' || dir === 'right')) {
      let pos = null;
      try { pos = t.selectionStart; } catch (err) { pos = null; }
      const len = (t.value || '').length;
      if (pos != null && ((dir === 'left' && pos > 0) || (dir === 'right' && pos < len))) return;
    }
    e.preventDefault();
    move(dir);
    return;
  }
  if (kc === 13) {
    e.preventDefault();
    if (e.repeat) return;
    if (input) { inputEnter(t); return; }
    if (t && t.classList && t.classList.contains('f')) t.click();
    return;
  }
  if (kc === 27 || (kc === 8 && !input)) { e.preventDefault(); window.App.back(); }
});

document.addEventListener('click', e => {
  const el = e.target && e.target.closest ? e.target.closest('[data-act]') : null;
  if (!el) return;
  const f = ACT[el.dataset.act];
  if (f) f(el.dataset, el);
});

/* ================= En-tête ================= */
function tick() { const d = new Date(); $('#clock').textContent = pad(d.getHours()) + ':' + pad(d.getMinutes()); }
function updateAvatar() { $('#avatar').textContent = acc && acc.name ? acc.name.trim().charAt(0).toUpperCase() : '?'; }
function setNav(sec) { $$('#nav .tab').forEach(t => t.classList.toggle('active', t.dataset.v === sec)); }

function go(sec) {
  if (!D.ready && sec !== 'settings') { showLogin(acc); return; }
  if (!acc) { showLogin(null); return; }
  closeModal();
  epgQ.length = 0;
  clearTimeout(hoverT);
  section = sec;
  setNav(sec);
  setBg(null);
  if (sec === 'home') homePage();
  else if (sec === 'tv') tvPage();
  else if (sec === 'guide') guidePage();
  else if (sec === 'movies') gridPage('vod');
  else if (sec === 'series') gridPage('series');
  else if (sec === 'search') searchPage();
  else settingsPage();
}
ACT.go = d => go(d.v);

/* ================= Accueil ================= */
function heroInner(it) {
  if (!it) return '<h1>Bienvenue</h1><p class="plot">Aucun film ni série dans cette playlist. Vos chaînes sont dans l’onglet TV.</p>';
  return '<h1' + (it.name.length > 24 ? ' class="long"' : '') + '>' + esc(it.name) + '</h1>' + metaHtml(it) +
    '<p class="plot">' + esc(it.plot || '') + '</p>' +
    '<div class="btns"><button class="f btn primary" data-st="1" data-act="heroPlay">' + PLAY + 'Lecture</button>' +
    '<button class="f btn" data-st="1" data-act="open" data-k="' + it.kind + '" data-id="' + esc(it.id) + '">Plus d’infos</button></div>';
}
function renderHero() {
  const h = $('#hero');
  if (!h || h.closest('.under')) return;
  h.innerHTML = heroInner(heroItem);
  setBg(heroItem);
}
function contRow(pm, h) {
  const list = h.filter(x => (x.kind === 'vod' || x.kind === 'ep') && x.url && resumable(pm[x.key])).slice(0, 20);
  if (!list.length) return '<section class="row" id="rowCont"></section>';
  return row('Reprendre la lecture', list.map(x => {
    const pr = progOf(pm, x.key);
    return '<div class="f card wide" tabindex="-1" data-act="resume" data-h="' + esc(x.k) + '" data-hover="hero" data-hk="' + (x.kind === 'ep' ? 'series' : 'vod') + '" data-hid="' + esc(x.kind === 'ep' ? x.seriesId : x.id) + '">' +
      img(x.img, x.title) + '<div class="cap">' + esc(x.title) + (x.sub ? '<small>' + esc(x.sub) + '</small>' : '') + '</div>' +
      '<div class="bar"><i style="width:' + Math.round(pr * 100) + '%"></i></div></div>';
  }).join(''), 'rowCont');
}
function homePage() {
  const pm = progressMap(), h = S.get(histKey(), []), f = favs();
  const mine = f.vod.map(id => getItem('vod', id)).concat(f.series.map(id => getItem('series', id))).filter(Boolean);
  const favCh = f.live.map(id => getItem('live', id)).filter(Boolean);
  const recentCh = h.filter(x => x.kind === 'live').map(x => getItem('live', x.id)).filter(Boolean).slice(0, 20);
  const rv = vis(D.vodRecent).slice(0, 30);
  const rs = vis(D.seriesRecent).slice(0, 30);
  const top = vis(D.vod).filter(m => m.rating >= 7).sort((a, b) => b.rating - a.rating).slice(0, 30);
  const someCh = vis(D.live).slice(0, 30);
  heroItem = rs.filter(s => s.backdrop)[0] || rv[0] || rs[0] || favCh[0] || someCh[0] || null;
  const html = '<div class="vs home" data-top="15"><div class="hero" id="hero">' + heroInner(heroItem) + '</div>' +
    contRow(pm, h) +
    row('Ma liste', mine.map(x => poster(x, null, true)).join('')) +
    row('Chaînes favorites', favCh.map(c => chCard(c, true)).join('')) +
    row('Regardées récemment', recentCh.map(c => chCard(c, true)).join('')) +
    row(acc.type === 'xtream' ? 'Films récemment ajoutés' : 'Films', rv.map(x => poster(x, null, true)).join('')) +
    row(acc.type === 'xtream' ? 'Séries récemment mises à jour' : 'Séries', rs.map(x => poster(x, null, true)).join('')) +
    row('Les mieux notés', top.map(x => poster(x, null, true)).join('')) +
    (favCh.length ? '' : row('Chaînes', someCh.map(c => chCard(c, true)).join(''))) +
    '<div style="height:12rem"></div></div>';
  setRoot(html, {
    mount: () => setBg(heroItem),
    show: () => setBg(heroItem),
    resume: refreshCont,
    focus: '.hero .btn'
  });
}
function refreshCont(page) {
  const old = $('#rowCont', page);
  if (!old) return;
  const had = old.contains(document.activeElement);
  const tmp = document.createElement('div');
  tmp.innerHTML = contRow(progressMap(), S.get(histKey(), []));
  const fresh = tmp.firstChild;
  old.parentNode.replaceChild(fresh, old);
  if (had) focusIn(fresh.querySelector('.f') ? fresh : page, fresh.querySelector('.f') ? null : '.hero .btn');
}
HOVER.hero = d => {
  const hero = $('#hero');
  if (!hero || hero.closest('.under')) return;
  const it = getItem(d.hk || d.k, d.hid || d.id);
  if (!it || it === heroItem) return;
  heroItem = it;
  renderHero();
  if (it.kind === 'vod' && !it._info && !it.url && acc.type === 'xtream') vodInfo(it).then(() => { if (heroItem === it) renderHero(); });
};
ACT.heroPlay = () => {
  const it = heroItem; if (!it) return;
  if (it.kind === 'vod') playMovie(it);
  else if (it.kind === 'series') openSeries(it);
  else playChannels([it], 0);
};
ACT.open = d => {
  const it = getItem(d.k, d.id); if (!it) return;
  if (it.kind === 'series') openSeries(it);
  else if (it.kind === 'vod') openMovie(it);
  else playChannels([it], 0);
};
ACT.resume = d => {
  const e = S.get(histKey(), []).filter(x => x.k === d.h)[0];
  if (!e) return;
  if (e.kind === 'vod') { const m = getItem('vod', e.id); if (m) { playMovie(m); return; } }
  addHist(Object.assign({}, e));
  play([{ url: e.url, title: e.title, subtitle: e.sub || '', key: e.key, live: false }], 0);
};
ACT.playOne = (d, el) => {
  const list = $$('.f', el.parentElement).map(x => getItem('live', x.dataset.id)).filter(Boolean);
  const i = list.findIndex(c => c.id === d.id);
  playChannels(list, Math.max(0, i));
};

/* ================= TV en direct ================= */
const tv = { items: [], cat: null, prev: null };
const catBtn = (c, act) => '<div class="f cat" tabindex="-1" data-act="' + act + '" data-hover="' + act + '" data-id="' + esc(c.id) + '"><b>' + esc(c.name) + '</b><span>' + c.n + '</span></div>';
function liveCatsList() {
  return [{ id: '__fav', name: '★ Favoris', n: favs().live.length }, { id: '__all', name: 'Toutes les chaînes', n: vis(D.live).length }]
    .concat(visCats(D.liveCats, 'live').map(c => ({ id: c.id, name: c.name, n: D.counts['live:' + c.id] || 0 })).filter(c => c.n > 0));
}
const defaultLiveCat = cats => favs().live.length ? '__fav' : (cats[2] ? cats[2].id : '__all');
function liveOf(id) {
  if (id === '__fav') return favs().live.map(x => getItem('live', x)).filter(Boolean);
  if (id === '__all') return vis(D.live);
  return D.live.filter(c => c.cat === id);
}
function tvPage() {
  const cats = liveCatsList();
  setRoot('<div class="split"><div class="cats vs" id="tvCats">' + cats.map(c => catBtn(c, 'tvCat')).join('') + '</div>' +
    '<div class="chlist vs" id="tvList"></div><div class="preview" id="tvPrev"></div></div>', {
    mount: () => tvSelect(defaultLiveCat(cats)),
    focus: '#tvList .f'
  });
}
function tvSelect(id) {
  tv.cat = id;
  tv.items = liveOf(id);
  $$('#tvCats .cat').forEach(c => c.classList.toggle('sel', c.dataset.id === id));
  const list = $('#tvList');
  if (!list) return;
  list.scrollTop = 0;
  if (!tv.items.length) {
    list._lazy = null;
    list.innerHTML = '<p class="empty">' + (id === '__fav' ? 'Aucune chaîne favorite pour l’instant. Sélectionnez une chaîne puis « Ajouter aux favoris ».' : 'Aucune chaîne.') + '</p>';
    $('#tvPrev').innerHTML = '';
    return;
  }
  const fav = favs().live;
  lazy(list, tv.items, (c, i) => '<div class="f chrow" tabindex="-1" data-act="playCh" data-hover="tvPrev" data-id="' + esc(c.id) + '" data-i="' + i + '">' +
    '<span class="num">' + (c.num || '') + '</span>' + logo(c) + '<span class="nm">' + esc(c.name) + '</span>' +
    (fav.indexOf(c.id) >= 0 ? '<span class="star">★</span>' : '') + '</div>', 80);
  tvPreview(tv.items[0]);
}
HOVER.tvCat = d => { if (tv.cat !== d.id) tvSelect(d.id); };
ACT.tvCat = d => { if (tv.cat !== d.id) tvSelect(d.id); focusIn($('#tvList')); };
HOVER.tvPrev = d => { const c = getItem('live', d.id); if (c) tvPreview(c); };
ACT.playCh = (d, el) => { const L = el.parentElement && el.parentElement._lazy; if (L) playChannels(L.items, num(d.i)); };
function epgHtml(list) {
  const now = Date.now();
  return list.slice(0, 4).map(p => {
    const live = p.start <= now && p.end > now;
    const pct = live ? Math.round((now - p.start) / Math.max(1, p.end - p.start) * 100) : 0;
    return '<div class="prog"><div class="pt">' + hhmm(p.start) + ' – ' + hhmm(p.end) + (live ? '<b>EN DIRECT</b>' : '') + '</div>' +
      '<div class="pn">' + esc(p.title || 'Programme') + '</div>' +
      (live ? '<div class="bar"><i style="width:' + pct + '%"></i></div>' + (p.desc ? '<p>' + esc(p.desc) + '</p>' : '') : '') + '</div>';
  }).join('');
}
async function tvPreview(c) {
  tv.prev = c.id;
  const box = $('#tvPrev');
  if (!box) return;
  const fav = isFav('live', c.id);
  const xt = acc.type === 'xtream';
  box.innerHTML = '<div class="pvlogo">' + logo(c) + '</div><h2>' + esc(c.name) + '</h2>' +
    '<div class="meta">' + (c.num ? '<span>N° ' + c.num + '</span><i>•</i>' : '') + '<span>' + esc(catName(c)) + '</span>' +
    (c.archive && xt ? '<i>•</i><span class="tag">Replay' + (c.archiveDays ? ' ' + c.archiveDays + ' j' : '') + '</span>' : '') + '</div>' +
    '<div class="pvepg" id="pvEpg">' + (xt ? '<p class="mut">Chargement du programme…</p>' : '<p class="mut">Programme TV non disponible avec une playlist M3U.</p>') + '</div>' +
    '<div class="btns"><button class="f btn primary" data-act="tvPlay" data-id="' + esc(c.id) + '">' + PLAY + 'Regarder</button>' +
    '<button class="f btn" data-act="favCh" data-id="' + esc(c.id) + '">' + (fav ? '★ Retirer des favoris' : '☆ Ajouter aux favoris') + '</button>' +
    (c.archive && xt ? '<button class="f btn" data-act="replay" data-id="' + esc(c.id) + '">Replay</button>' : '') + '</div>';
  if (!xt) return;
  const list = await shortEpg(c.id);
  const el = $('#pvEpg');
  if (!el || tv.prev !== c.id) return;
  el.innerHTML = list.length ? epgHtml(list) : '<p class="mut">Aucun programme disponible pour cette chaîne.</p>';
}
ACT.tvPlay = d => {
  const i = tv.items.findIndex(c => c.id === d.id);
  if (i >= 0) playChannels(tv.items, i);
  else { const c = getItem('live', d.id); if (c) playChannels([c], 0); }
};
ACT.favCh = (d, el) => {
  const on = toggleFav('live', d.id);
  el.textContent = on ? '★ Retirer des favoris' : '☆ Ajouter aux favoris';
  const r = $('#tvList .chrow[data-id="' + cssq(d.id) + '"]');
  if (r) {
    const s = $('.star', r);
    if (on && !s) r.insertAdjacentHTML('beforeend', '<span class="star">★</span>');
    if (!on && s) s.remove();
  }
  const fc = $('#tvCats .cat[data-id="__fav"] span');
  if (fc) fc.textContent = favs().live.length;
};
let replayList = null;
ACT.replay = async d => {
  const c = getItem('live', d.id); if (!c) return;
  loader('Chargement du replay…');
  const j = await httpJSON(xApi() + '&action=get_simple_data_table&stream_id=' + c.id).catch(() => null);
  unloader();
  const now = Date.now();
  const list = arr(j && j.epg_listings).filter(Boolean).map(p => ({
    title: b64(p.title), start: tsOf(p.start_timestamp, p.start), end: tsOf(p.stop_timestamp, p.end || p.stop), raw: String(p.start || ''), arch: String(p.has_archive) === '1'
  })).filter(p => p.arch && p.raw && p.end < now && p.end > p.start).sort((a, b) => b.start - a.start).slice(0, 200);
  if (!list.length) { toast('Aucun programme disponible en replay.'); return; }
  replayList = { c, list };
  openModal('<h3>Replay — ' + esc(c.name) + '</h3><div class="mlist vs">' + list.map((p, i) =>
    '<div class="f mrow" tabindex="-1" data-act="replayPlay" data-i="' + i + '"><span class="when">' + dayLabel(p.start) + ' · ' + hhmm(p.start) + '</span><span class="ttl">' + esc(p.title || 'Programme') + '</span></div>').join('') + '</div>', 'wide');
};
ACT.replayPlay = d => {
  const r = replayList; if (!r) return;
  const p = r.list[num(d.i)]; if (!p) return;
  const parts = p.raw.split(/[ T]/);
  const start = parts[0] + ':' + String(parts[1] || '00:00').slice(0, 5).replace(':', '-');
  const dur = Math.max(1, Math.round((p.end - p.start) / 60000));
  const url = acc.server + '/timeshift/' + enc(acc.user) + '/' + enc(acc.pass) + '/' + dur + '/' + start + '/' + r.c.id + '.ts';
  closeModal();
  play([{ url, title: r.c.name + ' — Replay', subtitle: (p.title || '') + ' · ' + dayLabel(p.start) + ' ' + hhmm(p.start), key: '', live: false }], 0);
};

/* ================= Guide TV ================= */
let gCat = null;
function guidePage() {
  if (acc.type !== 'xtream') {
    setRoot('<div class="center"><h2>Guide TV indisponible</h2><p>Le guide des programmes nécessite un compte Xtream Codes. Une playlist M3U simple ne fournit pas de programme exploitable.</p><button class="f btn primary" data-act="go" data-v="tv">Voir les chaînes</button></div>');
    return;
  }
  const cats = liveCatsList();
  setRoot('<div class="split"><div class="cats vs" id="gCats">' + cats.map(c => catBtn(c, 'gCat')).join('') + '</div><div class="glist vs" id="gList"></div></div>', {
    mount: () => gSelect(defaultLiveCat(cats)),
    focus: '#gList .f'
  });
}
function gSelect(id) {
  gCat = id;
  epgQ.length = 0;
  $$('#gCats .cat').forEach(c => c.classList.toggle('sel', c.dataset.id === id));
  const list = $('#gList');
  if (!list) return;
  list.scrollTop = 0;
  const items = liveOf(id);
  if (!items.length) { list._lazy = null; list.innerHTML = '<p class="empty">Aucune chaîne.</p>'; return; }
  lazy(list, items, (c, i) => {
    queueEpg(c.id);
    return '<div class="f grow" tabindex="-1" data-act="playCh" data-id="' + esc(c.id) + '" data-i="' + i + '"><div class="gch"><span class="num">' + (c.num || '') + '</span>' + logo(c) + '<span class="nm">' + esc(c.name) + '</span></div>' +
      '<div class="gnow"><small>EN CE MOMENT</small><b class="mut">…</b></div><div class="gnext"><small>ENSUITE</small><b class="mut">…</b></div></div>';
  }, 30);
}
function fillGuide(id, list) {
  const r = $('#gList .grow[data-id="' + cssq(id) + '"]');
  if (!r) return;
  const now = Date.now();
  const cur = list.filter(p => p.start <= now && p.end > now)[0];
  const next = list.filter(p => p.start > now)[0];
  const pct = cur ? Math.round((now - cur.start) / Math.max(1, cur.end - cur.start) * 100) : 0;
  $('.gnow', r).innerHTML = cur
    ? '<small>EN CE MOMENT · ' + hhmm(cur.start) + ' – ' + hhmm(cur.end) + '</small><b>' + esc(cur.title || 'Programme') + '</b><div class="bar"><i style="width:' + pct + '%"></i></div>'
    : '<small>EN CE MOMENT</small><b class="mut">Pas d’information</b>';
  $('.gnext', r).innerHTML = next
    ? '<small>ENSUITE · ' + hhmm(next.start) + '</small><b>' + esc(next.title || 'Programme') + '</b>'
    : '<small>ENSUITE</small><b class="mut">—</b>';
}
HOVER.gCat = d => { if (gCat !== d.id) gSelect(d.id); };
ACT.gCat = d => { if (gCat !== d.id) gSelect(d.id); focusIn($('#gList')); };

/* ================= Films / Séries (grille) ================= */
const grid = { sec: 'vod', cat: null };
function gridFavs(sec) {
  const f = favs();
  const list = sec === 'vod' ? f.vod.map(id => getItem('vod', id)) : f.series.map(id => getItem('series', id)).concat(f.vod.map(id => getItem('vod', id)));
  return list.filter(it => it && it.sec === sec);
}
function gridPage(sec) {
  grid.sec = sec;
  const base = sec === 'vod' ? D.vod : D.series;
  const cats = sec === 'vod' ? D.vodCats : D.seriesCats;
  const list = [{ id: '__all', name: 'Tout', n: vis(base).length }];
  if (acc.type === 'xtream') list.push({ id: '__recent', name: 'Ajouts récents', n: Math.min(300, list[0].n) });
  list.push({ id: '__fav', name: '★ Ma liste', n: gridFavs(sec).length });
  const all = list.concat(visCats(cats, sec).map(c => ({ id: c.id, name: c.name, n: D.counts[sec + ':' + c.id] || 0 })).filter(c => c.n > 0));
  setRoot('<div class="split"><div class="cats vs" id="grCats">' + all.map(c => catBtn(c, 'grCat')).join('') + '</div><div class="grid vs" id="grid"></div></div>', {
    mount: () => grSelect(acc.type === 'xtream' ? '__recent' : '__all'),
    focus: '#grid .f'
  });
}
function grItems(id) {
  const sec = grid.sec;
  if (id === '__fav') return gridFavs(sec);
  if (id === '__recent') return vis(sec === 'vod' ? D.vodRecent : D.seriesRecent).slice(0, 300);
  const all = sec === 'vod' ? D.vod : D.series;
  if (id === '__all') return vis(all);
  return all.filter(x => x.cat === id);
}
function grSelect(id) {
  grid.cat = id;
  $$('#grCats .cat').forEach(c => c.classList.toggle('sel', c.dataset.id === id));
  const g = $('#grid');
  if (!g) return;
  g.scrollTop = 0;
  const items = grItems(id);
  if (!items.length) { g._lazy = null; g.innerHTML = '<p class="empty">' + (id === '__fav' ? 'Votre liste est vide. Ouvrez une fiche et choisissez « + Ma liste ».' : 'Rien à afficher ici.') + '</p>'; return; }
  lazy(g, items, (it, i) => poster(it, i, false), 48);
}
HOVER.grCat = d => { if (grid.cat !== d.id) grSelect(d.id); };
ACT.grCat = d => { if (grid.cat !== d.id) grSelect(d.id); focusIn($('#grid')); };

/* ================= Fiche film ================= */
function movieHead(m) {
  const loadingInfo = !m._info && !m.url && acc.type === 'xtream';
  return '<h1>' + esc(m.name) + '</h1>' + metaHtml(m) + '<p class="plot big">' + esc(m.plot || (loadingInfo ? 'Chargement…' : 'Pas de résumé disponible.')) + '</p>';
}
function movieBtns(m) {
  const p = progressMap()[pkey('vod', m.id)];
  const fav = isFav('vod', m.id);
  const id = esc(m.id);
  return (resumable(p)
    ? '<button class="f btn primary" data-st="1" data-act="mPlay" data-id="' + id + '">' + PLAY + 'Reprendre (' + fmtTime(p.p) + ')</button><button class="f btn" data-st="1" data-act="mPlay" data-start="1" data-id="' + id + '">Depuis le début</button>'
    : '<button class="f btn primary" data-st="1" data-act="mPlay" data-id="' + id + '">' + PLAY + 'Lecture</button>') +
    '<button class="f btn" data-st="1" data-act="fav" data-k="vod" data-id="' + id + '">' + (fav ? '✓ Dans ma liste' : '+ Ma liste') + '</button>';
}
function movieExtra(m) {
  const r = [];
  if (m.director) r.push('<p><b>Réalisation</b>' + esc(m.director) + '</p>');
  if (m.cast) r.push('<p><b>Distribution</b>' + esc(m.cast) + '</p>');
  const c = catName(m);
  if (c) r.push('<p><b>Catégorie</b>' + esc(c) + '</p>');
  return r.join('');
}
function openMovie(m) {
  const p = showPage('<div class="detail vs"><div id="mHead">' + movieHead(m) + '</div><div class="btns" id="mBtns">' + movieBtns(m) + '</div><div class="dinfo" id="mInfo">' + movieExtra(m) + '</div></div>', {
    full: true,
    mount: () => setBg(m),
    show: () => setBg(m),
    resume: pg => { const b = $('#mBtns', pg); if (b) { b.innerHTML = movieBtns(m); focusIn(b); } },
    focus: '#mBtns .f'
  });
  if (!m._info && !m.url && acc.type === 'xtream') {
    vodInfo(m).then(() => {
      if (!p.parentNode) return;
      $('#mHead', p).innerHTML = movieHead(m);
      $('#mInfo', p).innerHTML = movieExtra(m);
      if (topPage() === p) setBg(m);
    });
  }
}
ACT.mPlay = d => { const m = getItem('vod', d.id); if (m) playMovie(m, !!d.start); };
ACT.fav = (d, el) => { const on = toggleFav(d.k, d.id); el.textContent = on ? '✓ Dans ma liste' : '+ Ma liste'; };

/* ================= Fiche série ================= */
const lastEpOf = s => S.get(histKey(), []).filter(x => x.kind === 'ep' && x.seriesId === s.id)[0];
function findEp(data, id) {
  for (let i = 0; i < data.seasons.length; i++) {
    const list = data.eps[data.seasons[i]];
    for (let j = 0; j < list.length; j++) if (list[j].id === id) return { season: data.seasons[i], i: j };
  }
  return null;
}
function seriesHead(s) { return '<h1>' + esc(s.name) + '</h1>' + metaHtml(s) + '<p class="plot big">' + esc(s.plot || 'Pas de résumé disponible.') + '</p>'; }
function seriesBtns(s, data) {
  const fav = isFav('series', s.id);
  let b = '';
  if (data && data.seasons.length) {
    const last = lastEpOf(s);
    if (last && findEp(data, last.id)) b = '<button class="f btn primary" data-st="1" data-act="sResume">' + PLAY + 'Reprendre S' + last.season + ' É' + (last.en || '') + '</button>';
    else { const e0 = data.eps[data.seasons[0]][0]; b = '<button class="f btn primary" data-st="1" data-act="sFirst">' + PLAY + 'Regarder S' + e0.season + ' É' + e0.num + '</button>'; }
  }
  return b + '<button class="f btn" data-st="1" data-act="fav" data-k="series" data-id="' + esc(s.id) + '">' + (fav ? '✓ Dans ma liste' : '+ Ma liste') + '</button>';
}
function showSeason(p, n) {
  const data = p._data, s = p._s;
  const list = data.eps[n] || [];
  p._season = n;
  $$('#seasons .season', p).forEach(x => x.classList.toggle('sel', num(x.dataset.n) === n));
  const pm = progressMap();
  $('#eps', p).innerHTML = list.map((e, i) => {
    const pr = progOf(pm, pkey('ep', e.id));
    return '<div class="f ep" tabindex="-1" data-act="playEp" data-i="' + i + '"><div class="th">' + img(e.img || s.backdrop || s.img, '') +
      (pr > 0.01 ? '<div class="bar"><i style="width:' + Math.round(pr * 100) + '%"></i></div>' : '') + '</div>' +
      '<div class="tx"><h3>' + e.num + '. ' + esc(cleanEp(e.title) || ('Épisode ' + e.num)) + '</h3>' + (e.dur ? '<em>' + esc(e.dur) + '</em>' : '') + '<p>' + esc(e.plot) + '</p></div></div>';
  }).join('');
}
function refreshSeries(p) {
  if (!p._data) return;
  const b = $('#sBtns', p);
  b.innerHTML = seriesBtns(p._s, p._data);
  const active = document.activeElement;
  const epIdx = active && active.classList && active.classList.contains('ep') ? active.dataset.i : null;
  showSeason(p, p._season);
  if (epIdx != null && $('#eps .ep[data-i="' + epIdx + '"]', p)) focusEl($('#eps .ep[data-i="' + epIdx + '"]', p));
  else if (!p.contains(document.activeElement)) focusIn(b);
}
function openSeries(s) {
  if (s.kind !== 'series') { openMovie(s); return; }
  const p = showPage('<div class="detail vs"><div id="sHead">' + seriesHead(s) + '</div><div class="btns" id="sBtns">' + seriesBtns(s, null) + '</div>' +
    '<div class="hrow tight" id="seasons"></div><div class="eps" id="eps"><p class="empty" style="padding-left:0">Chargement des épisodes…</p></div></div>', {
    full: true,
    mount: pg => { pg._s = s; setBg(s); },
    show: () => setBg(s),
    resume: refreshSeries,
    focus: '#sBtns .f'
  });
  seriesInfo(s).then(data => {
    if (!p.parentNode) return;
    p._data = data;
    $('#sHead', p).innerHTML = seriesHead(s);
    if (topPage() === p) setBg(s);
    if (!data.seasons.length) { $('#eps', p).innerHTML = '<p class="empty" style="padding-left:0">Aucun épisode disponible.</p>'; return; }
    const last = lastEpOf(s);
    const startSeason = last && data.eps[last.season] ? last.season : data.seasons[0];
    $('#seasons', p).innerHTML = data.seasons.map(n => '<div class="f season" tabindex="-1" data-act="season" data-hover="season" data-n="' + n + '">' + (n === 0 ? 'Spéciaux' : 'Saison ' + n) + '</div>').join('');
    showSeason(p, startSeason);
    const b = $('#sBtns', p);
    const had = b.contains(document.activeElement);
    b.innerHTML = seriesBtns(s, data);
    if (had) focusIn(b);
  }).catch(e => {
    if (p.parentNode) $('#eps', p).innerHTML = '<p class="empty" style="padding-left:0">Impossible de charger les épisodes : ' + esc(e.message) + '</p>';
  });
}
HOVER.season = (d, el) => { const p = el.closest('.page'); if (p && p._data && num(d.n) !== p._season) showSeason(p, num(d.n)); };
ACT.season = (d, el) => { const p = el.closest('.page'); if (!p || !p._data) return; if (num(d.n) !== p._season) showSeason(p, num(d.n)); focusIn($('#eps', p)); };
ACT.playEp = (d, el) => { const p = el.closest('.page'); if (p && p._data) playEpisodes(p._s, p._data.eps[p._season], num(d.i)); };
ACT.sFirst = (d, el) => { const p = el.closest('.page'); if (p && p._data) playEpisodes(p._s, p._data.eps[p._data.seasons[0]], 0); };
ACT.sResume = (d, el) => {
  const p = el.closest('.page'); if (!p || !p._data) return;
  const last = lastEpOf(p._s);
  const f = last && findEp(p._data, last.id);
  if (!f) return;
  const list = p._data.eps[f.season];
  let idx = f.i;
  if (progOf(progressMap(), pkey('ep', last.id)) >= 0.95 && idx < list.length - 1) idx++;
  playEpisodes(p._s, list, idx);
};

/* ================= Recherche ================= */
function searchPage() {
  setRoot('<div class="searchp vs" data-top="12"><div class="sbar"><input class="f field big" id="q" type="text" placeholder="Rechercher une chaîne, un film, une série…" autocomplete="off" autocorrect="off" autocapitalize="off" spellcheck="false"></div>' +
    '<div id="sres"><p class="empty">Appuyez sur OK pour saisir au moins 2 caractères.</p></div></div>', {
    mount: p => {
      const q = $('#q', p);
      let t = null;
      q.addEventListener('input', () => { clearTimeout(t); t = setTimeout(() => doSearch(q.value), 350); });
    },
    focus: '#q'
  });
}
function doSearch(v) {
  const box = $('#sres'); if (!box) return;
  const q = norm(v);
  if (q.length < 2) { box.innerHTML = '<p class="empty">Saisissez au moins 2 caractères.</p>'; return; }
  const words = q.split(' ');
  const match = it => { const n = it._n || (it._n = norm(it.name)); for (let i = 0; i < words.length; i++) if (n.indexOf(words[i]) < 0) return false; return true; };
  const find = list => { const out = []; for (let i = 0; i < list.length && out.length < 40; i++) if (match(list[i])) out.push(list[i]); return out; };
  const ch = find(vis(D.live)), mv = find(vis(D.vod)), se = find(vis(D.series));
  const html = row('Chaînes', ch.map(c => chCard(c, false)).join('')) + row('Films', mv.map(m => poster(m, null, false)).join('')) + row('Séries', se.map(s => poster(s, null, false)).join(''));
  box.innerHTML = html || '<p class="empty">Aucun résultat pour « ' + esc(v) + ' ».</p>';
}

/* ================= Réglages ================= */
const fmtLabel = () => settings.liveFmt === 'ts' ? 'MPEG-TS (.ts)' : settings.liveFmt === 'm3u8' ? 'HLS (.m3u8)' : 'Automatique';
function settingsPage() {
  if (!accounts.length) { showLogin(null); return; }
  section = 'settings';
  setNav('');
  const i = D.info || {};
  const out = ['<h1>Réglages</h1>'];
  if (acc && D.ready) {
    const exp = i.exp_date ? new Date(num(i.exp_date) * 1000).toLocaleDateString('fr-FR') : 'Illimitée';
    out.push('<h2>Compte actif</h2><div class="infobox"><p><b>' + esc(acc.name) + '</b> — ' + (acc.type === 'xtream' ? 'Xtream Codes' : 'Playlist M3U') + '</p>' +
      (acc.type === 'xtream'
        ? '<p>Serveur : ' + esc(acc.server) + '</p><p>Statut : ' + esc(i.status || '—') + ' · Expiration : ' + esc(exp) + ' · Connexions : ' + esc((i.active_cons || 0) + ' / ' + (i.max_connections || '—')) + '</p>'
        : '<p>' + esc(acc.url) + '</p>') +
      '<p>' + D.live.length + ' chaînes · ' + D.vod.length + ' films · ' + D.series.length + (acc.type === 'xtream' ? ' séries' : ' épisodes de séries') + '</p></div>');
  }
  out.push('<h2>Comptes</h2>' + accounts.map(a => '<div class="srow"><div class="f sbtn" tabindex="-1" data-act="switchAcc" data-id="' + esc(a.id) + '"><b>' + esc(a.name) + '</b><span>' + (a.type === 'xtream' ? 'Xtream Codes' : 'M3U') + (acc && a.id === acc.id && D.ready ? ' · actif' : '') + '</span></div>' +
    '<button class="f btn" data-act="editAcc" data-id="' + esc(a.id) + '">Modifier</button><button class="f btn" data-act="delAcc" data-id="' + esc(a.id) + '">Supprimer</button></div>').join('') +
    '<div class="srow"><div class="f sbtn" tabindex="-1" data-act="addAcc"><b>+ Ajouter un compte</b><span>Xtream Codes ou M3U</span></div></div>');
  out.push('<h2>Lecture</h2><div class="srow"><div class="f sbtn" tabindex="-1" data-act="fmt"><b>Format des chaînes en direct (Xtream)</b><span id="fmtV">' + fmtLabel() + '</span></div></div>');
  out.push('<h2>Contrôle parental</h2><div class="srow"><div class="f sbtn" tabindex="-1" data-act="adult"><b>Masquer les catégories pour adultes</b><span id="adultV">' + (settings.hideAdult ? 'Oui' : 'Non') + '</span></div></div>');
  if (acc && D.ready) out.push('<h2>Données</h2><div class="srow"><button class="f btn" data-act="reload">Actualiser la playlist</button><button class="f btn" data-act="clearHist">Effacer l’historique</button><button class="f btn" data-act="clearFav">Vider les favoris</button></div>');
  out.push('<h2>À propos</h2><p class="mut">IPAndroidTV 2.0 — lecteur IPTV pour Android TV. L’application ne fournit aucun contenu : utilisez uniquement des abonnements et playlists auxquels vous avez légalement accès.</p>');
  setRoot('<div class="settings vs" data-top="12">' + out.join('') + '</div>', { focus: '.sbtn' });
}
ACT.switchAcc = d => {
  const a = accounts.filter(x => x.id === d.id)[0]; if (!a) return;
  if (acc && a.id === acc.id && D.ready) { toast('Ce compte est déjà actif'); return; }
  acc = a; connect();
};
ACT.editAcc = d => { const a = accounts.filter(x => x.id === d.id)[0]; if (a) showLogin(a); };
ACT.addAcc = () => showLogin(null, '', true);
ACT.delAcc = d => {
  const a = accounts.filter(x => x.id === d.id)[0]; if (!a) return;
  confirmBox('Supprimer le compte « ' + a.name + ' » ?', 'Supprimer', () => {
    accounts = accounts.filter(x => x.id !== a.id);
    S.set('accounts', accounts);
    try { localStorage.removeItem('fav:' + a.id); localStorage.removeItem('hist:' + a.id); } catch (e) { /* ignore */ }
    if (acc && acc.id === a.id) {
      acc = null; resetData();
      if (accounts.length) { acc = accounts[0]; connect(); } else showLogin(null);
    } else settingsPage();
  });
};
ACT.fmt = () => { settings.liveFmt = settings.liveFmt === 'auto' ? 'ts' : settings.liveFmt === 'ts' ? 'm3u8' : 'auto'; saveSettings(); $('#fmtV').textContent = fmtLabel(); };
ACT.adult = () => { settings.hideAdult = !settings.hideAdult; saveSettings(); $('#adultV').textContent = settings.hideAdult ? 'Oui' : 'Non'; toast(settings.hideAdult ? 'Catégories adultes masquées' : 'Catégories adultes affichées'); };
ACT.reload = () => connect();
ACT.clearHist = () => confirmBox('Effacer l’historique de ce compte ?', 'Effacer', () => { S.set(histKey(), []); toast('Historique effacé'); });
ACT.clearFav = () => confirmBox('Vider tous les favoris de ce compte ?', 'Vider', () => { S.set(favKey(), {}); toast('Favoris vidés'); });
ACT.mYes = () => { const f = modalYes; closeModal(); if (f) f(); };
ACT.mClose = () => closeModal();

/* ================= Connexion ================= */
let lType = 'xtream', lEdit = null;
function setLType(t) {
  lType = t;
  const x = $('#lx'), m = $('#lm');
  if (x) x.classList.toggle('hidden', t !== 'xtream');
  if (m) m.classList.toggle('hidden', t === 'xtream');
  $$('.segb').forEach(b => b.classList.toggle('on', b.dataset.v === t));
}
function showLogin(a, err, isNew) {
  lEdit = isNew ? null : (a || null);
  lType = a && !isNew ? a.type : 'xtream';
  section = 'login';
  setNav('');
  setBg(null);
  const v = k => esc(lEdit && lEdit[k] ? lEdit[k] : '');
  setRoot('<div class="vs" data-top="4"><div class="form"><div class="logo big">IPAndroid<b>TV</b><i></i></div>' +
    '<p class="sub">' + (lEdit ? 'Modifier le compte « ' + esc(lEdit.name) + ' »' : 'Ajoutez votre abonnement IPTV') + '</p>' +
    '<div class="seg"><button class="f segb" data-act="lType" data-v="xtream">Xtream Codes</button><button class="f segb" data-act="lType" data-v="m3u">Playlist M3U</button></div>' +
    '<input class="f field" id="lName" type="text" placeholder="Nom du compte (facultatif)" value="' + v('name') + '" autocomplete="off">' +
    '<div id="lx"><input class="f field" id="lServer" type="url" placeholder="Adresse du serveur (ex. http://exemple.com:8080)" value="' + v('server') + '" autocomplete="off" autocapitalize="off">' +
    '<input class="f field" id="lUser" type="text" placeholder="Identifiant" value="' + v('user') + '" autocomplete="off" autocapitalize="off">' +
    '<input class="f field" id="lPass" type="password" placeholder="Mot de passe" value="' + v('pass') + '" autocomplete="off" data-enter="login"></div>' +
    '<div id="lm"><input class="f field" id="lUrl" type="url" placeholder="URL de la playlist (http://…/playlist.m3u)" value="' + v('url') + '" autocomplete="off" autocapitalize="off" data-enter="login"></div>' +
    '<p class="err" id="lErr">' + esc(err || '') + '</p>' +
    '<button class="f btn primary wide" data-act="login">Se connecter</button>' +
    (accounts.length ? '<button class="f btn wide" data-act="go" data-v="settings">Mes comptes</button>' : '') +
    '<p class="hint">Astuce : un lien « get.php?username=…&amp;password=… » est reconnu automatiquement comme un compte Xtream Codes (films, séries et guide TV inclus).</p></div></div>', {
    full: true,
    mount: () => setLType(lType),
    focus: err ? '.btn.primary' : (lType === 'xtream' ? '#lServer' : '#lUrl')
  });
}
ACT.lType = d => setLType(d.v);
ACT.login = async () => {
  const val = id => { const el = $(id); return el ? el.value.trim() : ''; };
  const err = m => { const e = $('#lErr'); if (e) e.textContent = m; };
  let a;
  if (lType === 'xtream') {
    const raw = val('#lServer'), user = val('#lUser'), pass = val('#lPass');
    const gp = fromGetPhp(raw);
    if (gp) a = { type: 'xtream', server: gp.server, user: gp.user, pass: gp.pass };
    else {
      const server = normServer(raw);
      if (!server || !user) { err('Renseignez l’adresse du serveur et l’identifiant.'); return; }
      a = { type: 'xtream', server, user, pass };
    }
  } else {
    const url = val('#lUrl');
    if (!/^https?:\/\/\S+$/i.test(url)) { err('L’URL doit commencer par http:// ou https://'); return; }
    const gp = fromGetPhp(url);
    a = gp ? { type: 'xtream', server: gp.server, user: gp.user, pass: gp.pass } : { type: 'm3u', url };
  }
  a.name = val('#lName') || hostOf(a.server || a.url);
  a.id = lEdit ? lEdit.id : 'a' + Date.now().toString(36);
  const prev = acc;
  acc = a;
  resetData();
  loader('Connexion…');
  try {
    if (a.type === 'xtream') await loadXtream(loader); else await loadM3U(loader);
  } catch (e) {
    unloader();
    acc = prev;
    resetData();
    err(e.message);
    focusIn(topPage(), '.btn.primary');
    return;
  }
  const idx = accounts.findIndex(x => x.id === a.id);
  if (idx >= 0) accounts[idx] = a; else accounts.push(a);
  S.set('accounts', accounts);
  S.set('current', a.id);
  finishLoad();
  unloader();
  go('home');
};
async function connect() {
  resetData();
  loader('Connexion à « ' + acc.name + ' »…');
  try {
    if (acc.type === 'xtream') await loadXtream(loader); else await loadM3U(loader);
    finishLoad();
    S.set('current', acc.id);
    unloader();
    go('home');
  } catch (e) {
    unloader();
    resetData();
    showLogin(acc, e.message);
  }
}

/* ================= Interface avec l'application Android ================= */
window.App = {
  back() {
    if (loading) return true;
    if (modalOpen()) { closeModal(); return true; }
    if (popPage()) return true;
    const a = document.activeElement;
    const headerOn = !topEl.classList.contains('hidden');
    if (headerOn && a && !topEl.contains(a)) { focusEl($('#nav .tab.active') || $('#nav .tab')); return true; }
    if (D.ready && section !== 'home') { go('home'); focusEl($('#nav .tab.active')); return true; }
    confirmBox('Quitter IPAndroidTV ?', 'Quitter', () => { if (N && N.exit) N.exit(); });
    return true;
  },
  onResume() {
    const p = topPage();
    if (p && p._o && p._o.resume) p._o.resume(p);
  }
};

/* ================= Démarrage ================= */
function boot() {
  resetData();
  tick();
  setInterval(tick, 10000);
  const cur = S.get('current', null);
  acc = accounts.filter(a => a.id === cur)[0] || accounts[0] || null;
  if (!acc) showLogin(null); else connect();
}
boot();
})();
