#!/usr/bin/env bash
# Nasazení oznámení do Firebase. Spouští se v Google Cloud Shellu: bash deploy.sh
set -e
cd "$(dirname "$0")"
PROJECT=test-stranky-94ae7

# Funkce musí běžet ve stejné oblasti jako databáze
LOC=$(gcloud firestore databases describe --database="(default)" --project="$PROJECT" --format="value(locationId)")
case "$LOC" in
  eur3) REGION=europe-west1 ;;
  nam5|nam7) REGION=us-central1 ;;
  "") echo "Nepodařilo se zjistit umístění databáze."; exit 1 ;;
  *) REGION="$LOC" ;;
esac
echo "Databáze: $LOC, funkce: $REGION"
echo "{\"region\":\"$REGION\"}" > functions/region.json

(cd functions && npm install)
firebase deploy --only functions:zahrada --project "$PROJECT"
