#!/usr/bin/env bash
# Nie auf den öffentlichen Altschlüssel oder einen Debugschlüssel zurückfallen.
set -euo pipefail
case "${GITHUB_REF:-}" in
  refs/heads/feature/openai-realtime-tft-vision|refs/heads/cursor/openai-stimme-unabhaengig-488e|refs/heads/codex/blitzchen-lokales-gedaechtnis)
  # Dauerhafter Schlüssel nur aus Secrets. Ein Wegwerfschlüssel würde das Selbst-Update unmöglich machen.
  if [ -z "${JARVIS_UPDATE_KEYSTORE_B64:-}" ] || [ -z "${JARVIS_UPDATE_STORE_PASSWORD:-}" ] || [ -z "${JARVIS_UPDATE_KEY_PASSWORD:-}" ]; then
    echo "::warning::OpenAI-Test-APK wird nicht veröffentlicht: JARVIS_UPDATE_KEYSTORE_B64, JARVIS_UPDATE_STORE_PASSWORD oder JARVIS_UPDATE_KEY_PASSWORD fehlt. Anleitung: docs/SELBST-UPDATE.md"
    echo 'signed=false' >> "$GITHUB_OUTPUT"
    exit 0
  fi
  umask 077
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  # Kein Echo des Secrets. Leerzeichen und Zeilenumbrüche aus der Base64-Zeile entfernen.
  printf '%s' "$JARVIS_UPDATE_KEYSTORE_B64" | tr -d '[:space:]' | base64 --decode > "$tmp/update.p12"
  if [ ! -s "$tmp/update.p12" ]; then
    echo "::error::Der Update-Keystore ließ sich nicht lesen."
    echo 'signed=false' >> "$GITHUB_OUTPUT"
    exit 1
  fi
  alias="${JARVIS_UPDATE_KEY_ALIAS:-jarvis-update}"
  alias="${alias//$'\r'/}"
  alias="${alias//$'\n'/}"
  alias="${alias#"${alias%%[![:space:]]*}"}"
  alias="${alias%"${alias##*[![:space:]]}"}"
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK fehlt}}"
  apksigner=$(find "$sdk/build-tools" -mindepth 2 -maxdepth 2 -name apksigner | sort -V | tail -1)
  # OpenSSL-PKCS12: Typ ausdrücklich setzen. friendlyName ist der Alias.
  if ! keytool -list -keystore "$tmp/update.p12" -storetype PKCS12 \
      -storepass:env JARVIS_UPDATE_STORE_PASSWORD -alias "$alias" >/dev/null 2>"$tmp/keytool.err"; then
    echo "::error::Der Alias im PKCS12-Keystore wurde nicht gefunden. Erwartet wird der friendlyName, Standard jarvis-update."
    # Nur die Fehlerart. Kein Keystore, kein Passwort, keine Base64-Zeile.
    grep -E -i 'password|alias|keystore|algorithm|PKCS|integrity|padding' "$tmp/keytool.err" | head -3 >&2 || true
    echo 'signed=false' >> "$GITHUB_OUTPUT"
    exit 1
  fi
  "$apksigner" sign --ks "$tmp/update.p12" --ks-type PKCS12 --ks-key-alias "$alias" \
    --ks-pass env:JARVIS_UPDATE_STORE_PASSWORD --key-pass env:JARVIS_UPDATE_KEY_PASSWORD \
    --min-sdk-version 30 \
    --out app/build/outputs/apk/release/app-release.apk app/build/outputs/apk/release/app-release-unsigned.apk
  "$apksigner" verify --verbose --min-sdk-version 30 app/build/outputs/apk/release/app-release.apk
  # Nur die Zahl, damit das Release denselben Build nennt wie versionCode.
  aapt=$(find "$sdk/build-tools" -mindepth 2 -maxdepth 2 -name aapt | sort -V | tail -1)
  "$aapt" dump badging app/build/outputs/apk/release/app-release.apk \
    | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" > version-code.txt
  echo 'signed=true' >> "$GITHUB_OUTPUT"
  exit 0
  ;;
esac
if [ -z "${JARVIS_SIGNING_KEYSTORE_B64:-}" ]; then
  if [ -n "${JARVIS_SIGNING_STORE_PASSWORD:-}${JARVIS_SIGNING_KEY_PASSWORD:-}${JARVIS_SIGNING_LINEAGE_B64:-}" ]; then
    echo "Unvollständige Signierungskonfiguration." >&2; exit 1
  fi
  echo "::warning::Release-Veröffentlichung gesperrt: geschützter Signierschlüssel fehlt."
  echo 'signed=false' >> "$GITHUB_OUTPUT"
  exit 0
fi
: "${JARVIS_SIGNING_STORE_PASSWORD:?Signierpasswort fehlt}"
: "${JARVIS_SIGNING_KEY_PASSWORD:?Schlüsselpasswort fehlt}"
: "${JARVIS_SIGNING_LINEAGE_B64:?Signaturhistorie für das Update bestehender Installationen fehlt}"
umask 077
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$JARVIS_SIGNING_KEYSTORE_B64" | base64 --decode > "$tmp/release.p12"
printf '%s' "$JARVIS_SIGNING_LINEAGE_B64" | base64 --decode > "$tmp/rotation.lineage"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK fehlt}}"
apksigner=$(find "$sdk/build-tools" -mindepth 2 -maxdepth 2 -name apksigner | sort -V | tail -1)
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
signed=app/build/outputs/apk/release/app-release.apk
"$apksigner" sign --ks "$tmp/release.p12" --ks-key-alias jarvis-v2 \
  --ks-pass env:JARVIS_SIGNING_STORE_PASSWORD --key-pass env:JARVIS_SIGNING_KEY_PASSWORD \
  --lineage "$tmp/rotation.lineage" --rotation-min-sdk-version 28 \
  --min-sdk-version 30 --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false \
  --out "$signed" "$unsigned"
"$apksigner" verify --verbose --min-sdk-version 30 "$signed"
echo 'signed=true' >> "$GITHUB_OUTPUT"
