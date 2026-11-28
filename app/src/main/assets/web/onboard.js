'use strict';
/* IPAndroidTV — écran « Ajouter mon compte » façon Netflix (TV) + page servie au téléphone.
   Chargé après app.js : remplace PAGES.pair. Le serveur local (PairServer.kt) ne change pas. */

/* Textes supplémentaires (9 langues) */
(function () {
  const X = {
    fr: { pair_code: 'Vérifie que ce code s’affiche sur ton téléphone, puis remplis le formulaire.', ph_conn: 'Connecté à ta TV' },
    en: { pair_code: 'Check that this code appears on your phone, then fill in the form.', ph_conn: 'Connected to your TV' },
    zh: { pair_code: '确认手机上显示的是此代码，然后填写表单。', ph_conn: '已连接到你的电视' },
    hi: { pair_code: 'जाँचें कि यह कोड आपके फ़ोन पर दिख रहा है, फिर फ़ॉर्म भरें।', ph_conn: 'आपके टीवी से कनेक्ट है' },
    es: { pair_code: 'Comprueba que este código aparece en tu móvil y rellena el formulario.', ph_conn: 'Conectado a tu TV' },
    ar: { pair_code: 'تأكد من ظهور هذا الرمز على هاتفك، ثم املأ النموذج.', ph_conn: 'متصل بتلفازك' },
    bn: { pair_code: 'ফোনে এই কোডটি দেখা যাচ্ছে কিনা দেখুন, তারপর ফর্মটি পূরণ করুন।', ph_conn: 'আপনার টিভিতে সংযুক্ত' },
    pt: { pair_code: 'Confira se este código aparece no celular e preencha o formulário.', ph_conn: 'Conectado à sua TV' },
    ru: { pair_code: 'Убедитесь, что этот код отображается на телефоне, и заполните форму.', ph_conn: 'Подключено к телевизору' }
  };
  Object.keys(X).forEach(c => { if (I18N[c]) Object.assign(I18N[c], X[c]); });
})();

const pairCode = url => String(url || '').split('/').pop().toUpperCase().replace(/^(\w{3})(\w{3})$/, '$1-$2');

/* Écran TV : titre centré, choix Téléphone / Télécommande, 2 étapes côte à côte */
PAGES.pair = async v => {
  let r = {};
  try { r = JSON.parse(has('pairStart') ? N.pairStart(nfxPhonePage()) : '{}') || {}; } catch (e) { r = {}; }
  v.innerHTML = '<div class="ob pair nfx"><h1 class="obt">' + esc(t('ob_how')) + '</h1><div class="line seg"></div>' +
    (r.ok
      ? '<div class="steps">' +
          '<div class="step"><div class="sh"><span class="num">1</span><p>' + esc(t('pair_s1')) + ' ' + esc(t('pair_s2')) + '</p></div>' +
     '<div class="pqr">' + (r.qr || '') + '</div><div class="purl">' + esc(r.url) + '</div></div>' +
          '<div class="step"><div class="sh"><span class="num">2</span><p>' + esc(t('pair_code')) + '</p></div>' +
     '<div class="pcode">' + esc(pairCode(r.url)) + '</div><div class="pst"></div></div>' +
        '</div><p class="pnote">' + esc(t('pair_local')) + '</p>'
      : '<div class="pst"></div><div class="line obb"></div>') +
    '</div>';
  const sg = $('.seg', v);
  sg.appendChild(btn(t('use_phone'), () => {}, 'sel'));
  sg.appendChild(btn(t('use_remote'), () => go('login')));
  if (r.ok) pairMsg(t('pair_wait'), 'wait');
  else {
    pairMsg(t(r.err === 'nonet' ? 'pair_nonet' : 'pair_fail'), 'err');
    $('.obb', v).appendChild(btn(t('retry'), () => render('pair')));
  }
};

/* Page servie au téléphone : style clair façon « Sign in to watch on your TV » */
function nfxPhonePage() {
  const T = { ok: t('ph_ok'), net: t('ph_net'), big: t('ph_big'), pick: t('ph_pick'), sending: t('ph_sending'), check: t('pair_check'),
    notm3u: t('not_m3u_file'), bad: t('error', { m: 'HTTP 400' }) };
  const f = (id, lab, ty) => '<label>' + esc(lab) + '<input id="' + id + '" type="' + (ty || 'text') + '" autocomplete="off" autocapitalize="none" spellcheck="false"></label>';
  const css =
    '*{box-sizing:border-box}body{margin:0;background:#fff;color:#141414;font:16px system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}' +
    '.w{max-width:440px;margin:0 auto;padding:26px 22px 44px}.logo{color:#e50914;font-weight:900;font-size:22px;letter-spacing:.01em}' +
    '.chk{display:block;width:66px;height:66px;margin:30px auto 16px}h2{margin:0 0 10px;text-align:center;font-size:28px;line-height:1.15;font-weight:800}' +
    '.conn{margin:0 0 26px;text-align:center;color:#737373;font-weight:600;font-size:15px}' +
    '.conn b{display:inline-flex;align-items:center;gap:7px;margin-top:6px;color:#141414;font-size:17px;letter-spacing:.1em}.conn svg{width:20px;height:20px;color:#e50914}' +
    '.tabs{display:flex;gap:6px;margin:0 0 18px}.tabs button{flex:1;padding:11px 4px;border:1px solid #ddd;border-radius:8px;background:#f3f3f3;color:#555;font:inherit;font-size:14px}' +
    '.tabs .on{background:#141414;color:#fff;border-color:#141414}label{display:block;margin:0 0 14px;font-size:13px;color:#737373}' +
    'input{display:block;width:100%;margin-top:6px;padding:16px 14px;border:1px solid #c8c8c8;border-radius:4px;background:#fff;color:#141414;font:inherit}' +
    'input:focus{outline:none;border-color:#141414}' +
    '#go{width:100%;margin-top:8px;padding:16px;border:0;border-radius:4px;background:#e50914;color:#fff;font:700 17px system-ui,sans-serif}#go:disabled{opacity:.5}' +
    '#msg{margin-top:16px;min-height:22px;text-align:center}.ok{color:#1a8f4a;font-weight:700}.err{color:#d0021b}.n{margin-top:28px;font-size:12px;color:#999;text-align:center}';
  const chk = '<svg class="chk" viewBox="0 0 66 66" fill="none" stroke="#e50914" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><circle cx="33" cy="33" r="30"/><path d="M21 34l8 8 16-17"/></svg>';
  const tv = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="3" y="5" width="18" height="12" rx="1.5"/><path d="M8 21h8"/></svg>';
  // Le code est lu dans l'adresse (même jeton que celui affiché sur la TV)
  const codeJs = 'var c=location.pathname.split("/")[1]||"";c=c.toUpperCase().replace(/^(\\w{3})(\\w{3})$/,"$1-$2");document.getElementById("code").textContent=c;';
  return '<!doctype html><html lang="' + LANG + '"' + (LANG === 'ar' ? ' dir="rtl"' : '') + '><head><meta charset="utf-8">' +
    '<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="theme-color" content="#ffffff"><title>IPAndroidTV</title><style>' + css + '</style></head><body><div class="w">' +
    '<div class="logo">IPAndroidTV</div>' + chk + '<h2>' + esc(t('ph_title')) + '</h2>' +
    '<p class="conn">' + esc(t('ph_conn')) + '<br><b>' + tv + '<span id="code"></span></b></p>' +
    '<div class="tabs"><button id="t_xtream">Xtream Codes</button><button id="t_m3u">' + esc(t('m3u_link')) + '</button><button id="t_file">' + esc(t('m3u_file')) + '</button></div>' +
    '<div id="p_xtream">' + f('server', t('f_server'), 'url') + f('user', t('f_user')) + f('pass', t('f_pass'), 'password') + f('name', t('f_name')) + '</div>' +
    '<div id="p_m3u">' + f('url', t('f_url'), 'url') + f('name2', t('f_name')) + '</div>' +
    '<div id="p_file"><label>' + esc(t('ph_file')) + '<input id="file" type="file" accept=".m3u,.m3u8,audio/x-mpegurl,application/x-mpegurl,text/plain"></label></div>' +
    '<button id="go">' + esc(t('ph_send')) + '</button><div id="msg"></div><p class="n">' + esc(t('pair_local')) + '</p></div>' +
    '<script>' + codeJs + '(' + phoneScript.toString() + ')(' + JSON.stringify(T).replace(/</g, '\\u003c') + ');<\/script></body></html>';
}

// Si l'écran d'appairage était déjà affiché avant le chargement de ce fichier, on le redessine
if (typeof page !== 'undefined' && page && page.name === 'pair') render('pair');
