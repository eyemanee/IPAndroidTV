/* IPAndroidTV — interface téléphone (chargé uniquement par l'appli téléphone, après app.js) */
(function () {
  'use strict';
  if (typeof MOB === 'undefined' || !MOB) return;

  /* ---------- En-tête : logo à gauche ; recherche, réglages et profil à droite ---------- */
  const brand = $('#brand');
  if (brand) brand.innerHTML = '<span id="clock"></span><img src="logo.svg" alt=""><b>IPAndroidTV</b>';
  const sp = $('#splash');
  if (sp) sp.insertAdjacentHTML('afterbegin', '<img src="logo.svg" alt="">');
  const hdr = $('#top .hdr'), me = $('#me');
  const tools = document.createElement('div');
  tools.id = 'tools';
  ['search', 'settings'].forEach(p => { const n = $('.nb[data-page="' + p + '"]'); if (n) tools.appendChild(n); });
  if (hdr && me) hdr.insertBefore(tools, me);
  // Libellé court pour la barre du bas (traduit, suit les changements de langue)
  const lv = $('.nb[data-page="live"] span');
  if (lv) { lv.dataset.i18n = 'live_now'; lv.textContent = t('live_now'); }

  /* ---------- Performances ---------- */
  // Images décodées hors du fil principal
  const _card = card;
  card = function (it, list) {
    const c = _card(it, list), im = c.firstChild;
    if (im && im.tagName === 'IMG') im.decoding = 'async';
    return c;
  };
  // Rangées hors écran non dessinées (content-visibility)
  const _rowBlk = rowBlk;
  rowBlk = function (ti, o) { const b = _rowBlk(ti, o); b.classList.add('cv'); return b; };
  // Moins de cartes par rangée (le reste via « Voir tout »)
  const _fillRow = fillRow;
  fillRow = function (b, items, o) { return _fillRow(b, items, Object.assign({ max: 30 }, o)); };
  // Grilles « Voir tout » / Ma liste : affichage progressif par paquets de 60
  gridInto = function (sc, items) {
    const per = items[0] && items[0].type === 'live' ? 2 : 3, CHUNK = 60;
    const box = document.createElement('div'), s = document.createElement('div');
    s.style.height = '1px';
    box.appendChild(s);
    sc.appendChild(box);
    let i = 0;
    const more = () => {
      const end = Math.min(items.length, i + CHUNK), frag = document.createDocumentFragment();
      for (; i < end; i += per) {
        const l = document.createElement('div');
        l.className = 'line gline';
        items.slice(i, i + per).forEach(it => l.appendChild(card(it, items)));
        frag.appendChild(l);
      }
      box.insertBefore(frag, s);
      return i < items.length;
    };
    if (!more()) { s.remove(); return; }
    if (!window.IntersectionObserver) { while (more()); s.remove(); return; }
    const io = new IntersectionObserver(es => {
      if (!es.some(e => e.isIntersecting)) return;
      if (!more()) { io.disconnect(); s.remove(); return; }
      io.unobserve(s); io.observe(s); // revérifie si la suite est déjà visible
    }, { root: $('#view'), rootMargin: '900px 0px' });
    io.observe(s);
  };

  /* ---------- Affiche « à la une » (Accueil, Films, Séries) ---------- */
  function fillHero(h, it) {
    h.classList.remove('ld');
    h.style.backgroundImage = 'url("' + cssu(it.poster) + '")';
    const meta = [it.genre, it.year, it.rating && +it.rating > 0 ? '★ ' + it.rating : ''].filter(Boolean).map(esc).join(' · ');
    h.innerHTML = '<div class="hc"><div class="tag"><img src="logo.svg" alt="">' + esc((it.type === 'series' ? t('nav_series') : t('nav_movies')).toUpperCase()) + '</div>' +
      '<h1>' + esc(it.title) + '</h1>' + (meta ? '<div class="hm">' + meta + '</div>' : '') + '<div class="hb"></div></div>';
    const hb = $('.hb', h);
    hb.appendChild(btn('▶  ' + t('play'), () => (it.type === 'vod' ? playVod(it, true) : go('detail', it)), 'pri'));
    const fb = btn('', () => { toggleFav(it); fu(); });
    const fu = () => { fb.textContent = (isFav(it.id) ? '✓' : '＋') + '  ' + t('nav_mylist'); };
    fu();
    hb.appendChild(fb);
    h.addEventListener('click', e => { if (!e.target.closest('.btn')) go('detail', it); });
  }
  function addHero(v) {
    const sc = $('.scroller', v), b = sc && $('.blk', sc);
    if (!b || !b._d || !b._d.load || !b.classList.contains('big')) return;
    const h = document.createElement('section');
    h.className = 'hero ld';
    sc.insertBefore(h, sc.firstChild);
    b._d.load().then(items => {
      const pool = items.filter(x => x.poster && (x.type === 'vod' || x.type === 'series')).slice(0, 15);
      if (!pool.length) { h.remove(); return; }
      fillHero(h, pool[Math.floor(Math.random() * pool.length)]);
    }).catch(() => h.remove());
  }
  ['home', 'movies', 'series'].forEach(name => {
    const f = PAGES[name];
    PAGES[name] = async v => { await f(v); addHero(v); };
  });

  /* ---------- Réglages : pas de « mobile » dans le nom ---------- */
  const _set = PAGES.settings;
  PAGES.settings = async v => {
    await _set(v);
    const ed = ' · ' + esc(t('ed_mob'));
    $$('.about', v).forEach(p => { p.innerHTML = p.innerHTML.replace(ed, ''); });
  };
})();
