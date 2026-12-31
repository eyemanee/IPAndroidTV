/* Données partagées avec l'interface native : chargé avant app.js.
   Au démarrage on recopie le stockage de l'appli, puis chaque changement y est renvoyé. */
(function () {
  'use strict';
  if (!window.Native || !Native.storeAll) return;
  var P = 'v3.', S = Storage.prototype, set = S.setItem, del = S.removeItem, all = {};
  try { all = JSON.parse(Native.storeAll()); } catch (e) { return; }
  if (all.onboarded) Object.keys(localStorage).forEach(function (k) {
    if (k.indexOf(P) === 0 && !(k.slice(3) in all)) del.call(localStorage, k);
  });
  Object.keys(all).forEach(function (k) { try { set.call(localStorage, P + k, all[k]); } catch (e) { } });
  S.setItem = function (k, v) {
    k = String(k);
    if (this === localStorage && k.indexOf(P) === 0) Native.storeSet(k.slice(3), String(v));
    set.call(this, k, v);
  };
  S.removeItem = function (k) {
    k = String(k);
    if (this === localStorage && k.indexOf(P) === 0) Native.storeDel(k.slice(3));
    del.call(this, k);
  };
})();
