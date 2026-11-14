# IPAndroidTV

Lecteur IPTV pour **Android TV / Google TV / Fire TV**, avec une interface pensée pour la télécommande.

## Télécharger l'APK (aucune compilation à faire)

Chaque modification de `main` est compilée automatiquement par GitHub Actions et publiée dans **Releases**.

- Lien direct vers la dernière version :
  `https://github.com/eyemanee/IPAndroidTV/releases/latest/download/IPAndroidTV.apk`
- Sur la TV : installez l'application **Downloader**, saisissez ce lien, puis installez l'APK. Il faut autoriser les « sources inconnues » pour Downloader.
- Le dépôt doit être **public** pour que ce lien fonctionne sans connexion GitHub.
- Sinon, utilisez l'onglet **Actions** > dernier build > artefact `IPAndroidTV-apk`, ou installez avec `adb install -r IPAndroidTV.apk`.

Au premier build, le workflow crée une clé de signature (`keystore/ipandroidtv.jks`) et l'enregistre dans le dépôt. Les versions suivantes s'installent par-dessus sans désinstallation et sans perte des comptes.
Cette clé est publique : elle convient pour un usage personnel, pas pour une publication sur le Play Store.

## Fonctionnalités

- **Comptes Xtream Codes** (serveur, identifiant, mot de passe) et **playlists M3U / M3U8**, avec plusieurs comptes.
- Les liens `get.php?username=…&password=…` sont convertis automatiquement en compte Xtream.
- **Accueil** : programme mis en avant avec image de fond, reprise de lecture, Ma liste, chaînes favorites et récentes, films et séries récents, contenus les mieux notés.
- **TV** : catégories, liste des chaînes, aperçu avec le programme en cours et à venir (EPG Xtream), favoris et **replay** (catch-up) sur les chaînes compatibles.
- **Guide** : programme en cours et suivant pour chaque chaîne d'une catégorie (Xtream).
- **Films** : catégories, grille d'affiches et fiche détaillée (résumé, note, durée, genre, réalisateur, distribution).
- **Séries** : saisons, épisodes, reprise de l'épisode en cours et enchaînement automatique de l'épisode suivant.
- **Recherche** dans les chaînes, les films et les séries.
- **Lecteur natif ExoPlayer** : HLS, MPEG-TS, MP4, MKV et DASH ; choix des pistes audio et des sous-titres ; reprise à la dernière position ; zapping avec ▲/▼ ou CH+/CH- ; reconnexion automatique.
- **Réglages** : informations sur l'abonnement (expiration, connexions), format des chaînes (Auto/TS/HLS), masquage des catégories adultes, historique et favoris.

## Limites connues

- Les playlists M3U simples n'ont ni guide TV, ni replay, ni fiches détaillées. Les épisodes de séries M3U s'affichent comme une liste et ne sont pas regroupés par saison.
- Certains codecs audio (AC3/E-AC3/DTS) dépendent du décodeur de la TV.
- Les bandes-annonces YouTube ne sont pas lues.
- Pas d'enregistrement, ni de multi-écran, ni de lecture en miniature.

## Architecture

- `app/src/main/assets/web/` : interface (HTML/CSS/JS), navigation à la télécommande, appels Xtream, analyse M3U.
- `MainActivity.kt` : WebView, proxy réseau `/proxy?u=…` (contourne le CORS des serveurs IPTV) et pont `window.Native`.
- `PlayerActivity.kt` : lecteur Media3/ExoPlayer plein écran.
- `ProgressStore.kt` : positions de lecture.

## Compiler soi-même

JDK 17 et Gradle 8.7 : `gradle :app:assembleDebug` produit `app/build/outputs/apk/debug/app-debug.apk`.

⚠️ Utilisez uniquement des abonnements et playlists auxquels vous avez légalement accès.
