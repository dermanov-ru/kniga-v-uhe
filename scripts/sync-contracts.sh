#!/usr/bin/env bash
# Образцы ответов API (репо озвучки, contracts/*.json) → тесты приложения. Запускать, когда тест контракта
# в API попросил обновить образцы; потом ./gradlew :app:testDebugUnitTest --tests '*ContractTest*'.
set -euo pipefail
API_REPO=${API_REPO:-$HOME/hermes/book-audio-sintezator}
DEST="$(dirname "$0")/../android/app/src/test/resources/contracts"
mkdir -p "$DEST"
cp "$API_REPO"/contracts/*.json "$DEST"/
ls "$DEST"
