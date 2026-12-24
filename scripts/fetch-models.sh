#!/usr/bin/env bash
# Récupère les modèles et le dictionnaire (~320 Mo, hors git) là où Gradle les attend,
# pour compiler l'appli sans relancer les exports Python (session cloud, clone neuf).
# Source : la version GitHub « models-v1 ». MODELS_URL permet d'en indiquer une autre.
set -euo pipefail
cd "$(dirname "$0")/.."
URL="${MODELS_URL:-https://github.com/MarcdeFalco/fukidashi/releases/download/models-v1}"
SUMS="$PWD/scripts/models.sha256"

# Linux : sha256sum ; macOS : shasum
check() { if command -v sha256sum >/dev/null; then sha256sum -c - ; else shasum -a 256 -c - ; fi; }

mkdir -p export/out/app
while read -r sum name; do
    dir=export/out/app
    [ "$name" = dictionary.db ] && dir=export/out
    if [ -f "$dir/$name" ] && (cd "$dir" && echo "$sum  $name" | check >/dev/null 2>&1); then
        echo "$name : déjà là"
        continue
    fi
    curl -fL --retry 3 -sS -o "$dir/$name.part" "$URL/$name"
    mv "$dir/$name.part" "$dir/$name"
    (cd "$dir" && echo "$sum  $name" | check)
done < "$SUMS"
