#!/usr/bin/env bash
set -euo pipefail
if [ "$GITHUB_REF" = refs/heads/main ]; then pkg=de.art.jarvis; else pkg=de.art.jarvis.test; fi
case "$GITHUB_REF" in
  refs/heads/feature/openai-realtime-tft-vision|refs/heads/cursor/openai-stimme-unabhaengig-488e|refs/heads/codex/blitzchen-lokales-gedaechtnis)
  pkg=de.art.jarvis.openaitest
  # Diese Variante hat keine Claude-Abhängigkeit und verwendet keine echten API-Schlüssel in der CI.
  unset JARVIS_TESTKEY
  export JARVIS_SKIP_POCKET=1
  ;;
esac
bash .github/scripts/sicherheitstest.sh "$pkg" "$(find apks -name app-debug.apk | head -1)" "$(find apks -name app-debug-androidTest.apk | head -1)"
bash .github/scripts/geraetetest.sh "$pkg" "$(find apks -name app-debug.apk | head -1)"
release=$(find apks -name app-release.apk | head -1 || true)
if [ "$pkg" = de.art.jarvis.openaitest ] && [ -n "$release" ]; then
  bash .github/scripts/release-pruefen.sh "$pkg" "$release"
elif [ "$pkg" = de.art.jarvis.openaitest ]; then
  echo "Keine signierte Release-APK. Der dauerhafte Update-Schlüssel fehlt, siehe docs/SELBST-UPDATE.md. Debug-Gerätetest bleibt gültig."
fi
