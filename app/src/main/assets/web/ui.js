/* Réglages : choix entre interface native et interface web (chargé après app.js). */
(function () {
  'use strict';
  if (!window.Native || !Native.useNative) return;
  try {
    const x = JSON.parse(Native.uiTexts());
    Object.keys(x).forEach(l => { if (I18N[l]) Object.assign(I18N[l], x[l]); });
  } catch (e) { }

  const settings = PAGES.settings;
  PAGES.settings = async v => {
    await settings(v);
    const sc = $('.scroller', v);
    if (!sc) return;
    const b = document.createElement('section');
    b.className = 'blk';
    b.innerHTML = '<h2>' + esc(t('ui_title')) + '</h2><p class="about">' + esc(t('ui_native') + colon() + t('ui_native_sub')) + '<br>' +
      esc(t('ui_web') + colon() + t('ui_web_sub')) + '</p><div class="line"></div>';
    const l = $('.line', b);
    l.appendChild(btn(t('ui_native'), () => Native.useNative()));
    l.appendChild(btn('✓ ' + t('ui_web'), () => {}, 'sel'));
    const s = $$('.blk', sc);
    sc.insertBefore(b, s[s.length - 2] || null); // avant Mises à jour et À propos
  };

  // Téléphone : les barres du système suivent la couleur de la page (thème sombre ou clair)
  if (!MOB) return;
  const bars = () => setTimeout(() => {
    const m = getComputedStyle(document.body).backgroundColor.match(/[0-9.]+/g);
    if (m && m.length === 3) Native.bars(+m[0], +m[1], +m[2]);
  }, 400);
  const theme = applyTheme;
  applyTheme = function () { theme(); bars(); };
  bars();
})();
