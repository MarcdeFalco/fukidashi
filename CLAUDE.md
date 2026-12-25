# Fukidashi

Appli Android (Kotlin, Compose) pour lire le japonais bulle par bulle, hors ligne. Présentation
et organisation du dépôt : `README.fr.md`. Fiche et procédure Play Store : `docs/play-store.md`.

Marc travaille en français : réponses, commentaires de code et messages de commit en français.

## Mise en route (clone neuf, session cloud)

Les modèles et le dictionnaire ne sont pas dans git :

```bash
scripts/fetch-models.sh                  # ~320 Mo, depuis la version GitHub « models-v1 »
cd android
./gradlew :core:test                     # sans SDK Android ni modèles
./gradlew :app:assembleDebug             # SDK Android (compileSdk 36) + modèles
./gradlew :app:assembleEssai             # APK à installer à côté de l'appli publiée (com.hanko.fukidashi.essai)
```

JDK 17 à 21. Les tests qui demandent `test_ocr.jpg`, les modèles int8 ou un clone de
kha-white/manga-ocr dans `~/dev/manga-ocr` s'ignorent (« Ignoré : … ») si ces données manquent :
un `:core:test` vert ne prouve alors rien sur la détection ni l'OCR.

Changer un modèle : `export/export_models.py`, puis nouvelle version GitHub, `scripts/models.sha256`
et l'adresse dans `scripts/fetch-models.sh`.

## Seulement sur le Mac de Marc

- Mesures sur téléphone ou liseuse (`android/bench.sh`), essais du NPU et de la caméra.
- AAB signé : `android/keystore.properties` et la clé `.jks`, hors git. Sans eux, `bundleRelease`
  signe avec la clé de debug, et la Play Console refuse le fichier.

## Règles

- **Jamais publié** : `test_ocr.jpg` (page de manga commercial), clé de signature, clé DeepL,
  `android/local.properties`. Le dépôt est public.
- Images d'exemple : uniquement « ブラックジャックによろしく » (佐藤秀峰), avec titre et auteur.
- Commits au nom de `Marc de Falco <marc@de-falco.fr>`.
- `applicationId` = `com.hanko.fukidashi`, enregistré dans la Play Console : ne pas le changer. Le
  paquet Kotlin reste `dev.marc.japanesehelper`.
- Tout texte affiché existe en anglais (`values/`) et en français (`values-fr/`) ; un point de
  grammaire a son texte français dans `Grammar.kt` et anglais dans `GrammarEn.kt`.
- L'appli publiée n'envoie rien sur Internet (promesse de `docs/privacy.html`). DeepL n'est actif
  que dans les versions de développement, si `deepl.key` est dans `android/local.properties`. Ne
  jamais passer la clé au type `release` : elle partirait dans l'AAB.
- ONNX Runtime (1.29, Android) envoie par défaut une télémétrie à Microsoft. `AndroidManifest.xml` retire son
  composant et la permission INTERNET ; `checkReleaseOffline` fait échouer la compilation s'ils reviennent.
- `versionCode` augmente à chaque envoi sur la Play Console.

## Choix techniques à ne pas défaire sans mesurer

- **OCR** : recherche en faisceau (4), pas de décodage glouton (闇 lu 間). Le Kotlin suit les
  versions de référence `export/validate_ocr.py` et `validate_detector.py`, y compris le
  redimensionnement façon PIL.
- **Décodeur** : réexporté avec cache K/V (`export/export_cached.py`), int8, sur CPU, car sa taille
  varie. Détecteur et encodeur : taille fixe, sur le NPU.
- **Modèles** : poids stockés en fp16, calcul en fp32. Un vrai graphe fp16 plante sur CPU et ralentit
  l'encodeur sur NPU ; l'encodeur int8 prend 13 s par bulle sur CPU.
- **NPU** : compilation gardée dans `no_backup/npu` (~50 s au premier lancement), repli sur CPU.
- **CPU** : 6 threads (mieux que 4 ou 8 sur Snapdragon 8 Elite) et sans arène mémoire
  (1,05 Go -> 630 Mo, même vitesse).
- **Lectures** : celles de Kuromoji sont corrigées par JMdict (夜中, 一人).
- **Cases** (`Panels.kt`) : pas de modèle, on suit les gouttières bordées d'un trait. En cas de doute, on ne
  coupe pas : deux cases réunies se lisent encore, une case tranchée non.
- **Processeurs lents** : une détection à la fois, que la lecture d'une bulle interrompt.

| | Détection d'une page | Lecture d'une bulle |
|---|---|---|
| S25 Ultra, NPU | 60 ms | 50 ms |
| S25 Ultra, CPU | 1,2 s | 360 ms |
| Snapdragon 662 (liseuse), CPU | 6,4 s | 1,4 s |
