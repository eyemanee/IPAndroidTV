# IPAndroidTV

Lecteur IPTV simple pour Android TV (playlists M3U / HLS), basé sur Media3 ExoPlayer.

## Fonctionnalités
- Chargement d'une playlist M3U par URL
- Liste des chaînes navigable à la télécommande
- Lecture HLS (.m3u8) et flux directs compatibles ExoPlayer
- Mémorisation de la dernière URL

## Compiler avec GitHub Actions
1. Le workflow `.github/workflows/android.yml` se lance à chaque push sur `main`.
2. Ouvre l'onglet **Actions** du dépôt, puis le dernier run « Build Android TV APK ».
3. Télécharge l'artefact **iptv-player-debug** : il contient `app-debug.apk`.
4. Pour lancer le build manuellement : onglet Actions > Build Android TV APK > Run workflow.

## Compiler en local
Avec Android Studio (ouvrir le dossier, puis Build > Build APK) ou avec Gradle 8.7 et JDK 17 :
```
gradle :app:assembleDebug
```

## Installer sur Android TV
- Via adb : `adb connect IP_DE_LA_TV` puis `adb install app-debug.apk`
- Ou copier l'APK sur une clé USB / via l'application Downloader, puis l'installer (sources inconnues à autoriser).

## Utilisation
Colle l'URL de ta playlist M3U, clique sur « Charger », puis choisis une chaîne.

## Remarque
Utilise uniquement des playlists et des flux pour lesquels tu disposes des droits.
