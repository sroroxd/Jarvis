#!/usr/bin/env bash
# Gerätetest im Emulator: installiert die App, startet sie, drückt „Starten“, öffnet die Einstellungen,
# lässt alles eine Weile laufen und prüft dann, ob die App abgestürzt ist oder hängt.
# Schlägt der Test fehl, veröffentlicht die CI KEINE APK – Art bekommt nur, was hier durchgekommen ist.
#
# Aufruf: geraetetest.sh <Paket> <APK>
set -u
PKG="$1"
APK="$2"
ACT="$PKG/de.art.jarvis.MainActivity"
mkdir -p shots
report=shots/geraetetest.txt
: > "$report"
say() { echo "$*" | tee -a "$report"; }
uifail=0  # 1, wenn ein neues Bedienelement nachweislich in der Oberfläche fehlt (siehe Einstellungen-Prüfung)

# Der langsame CI-Emulator zeigt manchmal „Pixel Launcher isn't responding“ – ein Dialog einer FREMDEN App, der
# dann alle Fingertipps abfängt (so am 8. Nov. in Build 74: Die Bilder „Einstellungen“ zeigten nur den Dialog).
# Auf „Warten“ tippen. Hängt Jarvis selbst, fällt das weiter unten über „ANR in <Paket>“ auf.
dialoge_weg() {
  local xml b x1 y1 x2 y2
  for _ in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 0
    xml=$(adb shell cat /sdcard/ui.xml 2>/dev/null)
    echo "$xml" | grep -qE "isn[^ ]{1,6}t responding|reagiert nicht" || return 0
    b=$(echo "$xml" | grep -oE 'text="(Wait|Warten)"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' \
          | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
    [ -z "$b" ] && return 0
    read -r x1 y1 x2 y2 <<< "$(echo "$b" | tr -c '0-9' ' ')"
    adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
    say "Hinweis: Systemdialog „App reagiert nicht“ einer fremden App weggetippt"
    sleep 2
  done
}
vorne() { adb shell dumpsys activity activities 2>/dev/null | grep -E "topResumedActivity|mResumedActivity" | head -1; }

adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

# -g: alle Laufzeit-Berechtigungen (Mikrofon, Benachrichtigungen) gleich mit erteilen
if ! adb install -r -g "$APK" >> "$report" 2>&1; then
  say "FEHLER: Installation fehlgeschlagen"
  exit 1
fi
adb logcat -c
adb logcat -b crash -c || true

# Genau ein Symbol im App-Drawer. Ein zweiter MAIN/LAUNCHER-Filter wäre ein weiteres Icon.
launcher_n=$(adb shell dumpsys package "$PKG" | grep -c 'Category: "android.intent.category.LAUNCHER"' || true)
if [ "${launcher_n:-0}" -ne 1 ]; then
  say "FEHLER: Launcher-Einträge $launcher_n, erwartet genau 1"
  exit 1
fi
say "Launcher-Einträge: 1"

adb shell am start -W -n "$ACT" >> "$report" 2>&1
sleep 6
dialoge_weg
adb exec-out screencap -p > shots/01_start.png

# „Starten“ in der Mitte des Reaktors (Pixel-6-Profil, 1080 × 2400). Ohne API-Schlüssel meldet die App
# das nur – entscheidend ist, dass sie dabei nicht abstürzt.
adb shell input tap 540 1140
sleep 8
adb exec-out screencap -p > shots/01b_nach_starten.png

# Zahnrad oben rechts → Einstellungen, einmal ganz durchscrollen. Nachsehen, ob sie wirklich vorne sind.
dialoge_weg
adb shell input tap 989 228
sleep 4
if ! vorne | grep -q SettingsActivity; then
  dialoge_weg
  adb shell input tap 989 228
  sleep 4
fi
if vorne | grep -q SettingsActivity; then
  einstellungen="Einstellungen geöffnet"
  # Beim Durchscrollen die Oberfläche mitlesen, um zu prüfen, dass neue Bedienelemente wirklich da sind (#34):
  # ein stilles Wiring-Problem (Regler fehlt im Layout) fiele sonst erst bei Art auf.
  dump_ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml 2>/dev/null; }
  tap_text() {
    local label="$1" xml x1 y1 x2 y2
    dump_ui > /tmp/ui-settings.xml || return 0
    read -r x1 y1 x2 y2 << EOF
$(python3 - "$label" /tmp/ui-settings.xml << 'PY'
import re, sys
label, path = sys.argv[1], sys.argv[2]
xml = open(path, encoding="utf-8", errors="replace").read()
patterns = [
    rf'text="{re.escape(label)}"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',
    rf'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*text="{re.escape(label)}"',
]
for pattern in patterns:
    m = re.search(pattern, xml)
    if m:
        print(*m.groups())
        break
PY
)
EOF
    if [ -n "${x1:-}" ]; then
      adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
      sleep 1
    fi
  }
  : > shots/einstellungen_ui.txt
  adb exec-out screencap -p > shots/02_einstellungen_1.png
  dump_ui >> shots/einstellungen_ui.txt
  for label in "Stimme" "Kosten & Limits" "Updates" "Gespräch"; do
    tap_text "$label"
    dump_ui >> shots/einstellungen_ui.txt
    tap_text "Erweitert"
    dump_ui >> shots/einstellungen_ui.txt
    adb shell input keyevent KEYCODE_BACK
    sleep 1
  done
  adb shell input keyevent KEYCODE_BACK
  sleep 2
  # „Sprechpause“ gibt es schon lange: ist es sichtbar, hat das Auslesen funktioniert – dann ist ein fehlendes
  # neues Bedienelement ein echter Fehler. Ist selbst „Sprechpause“ nicht auslesbar, lag es am Emulator (nur Hinweis).
  if grep -qF "Sprechpause" shots/einstellungen_ui.txt || grep -qF "Stimmsystem" shots/einstellungen_ui.txt; then
    # Im OpenAI-Modus zählt die Claude-Tagesgrenze nicht und ist absichtlich ausgeblendet.
    checks='Stimmsystem
Gabor
ElevenLabs-Zeichen
OpenAI-Token
Nach Updates suchen'
    [ "$PKG" = "de.art.jarvis.openaitest" ] || checks="Tagesgrenze
$checks"
    while IFS= read -r label; do
      [ -z "$label" ] && continue
      if grep -qF "$label" shots/einstellungen_ui.txt; then
        say "  Einstellung vorhanden: $label"
      else
        say "  FEHLER Einstellung fehlt in der Oberfläche: $label"; uifail=1
      fi
    done << EOF
$checks
EOF
  else
    say "  Hinweis: Einstellungen ließen sich nicht auslesen (uiautomator) – neue Bedienelemente nicht geprüft"
  fi
else
  einstellungen="Einstellungen NICHT geprüft"
  say "WARNUNG: Einstellungen ließen sich nicht öffnen – vorne: $(vorne | tr -s ' ')"
  adb exec-out screencap -p > shots/02_einstellungen_fehlt.png
fi

# Zustände des Startbildschirms (nur die Debug-Variante kennt das Extra „demo“)
for st in IDLE LISTENING THINKING SPEAKING; do
  adb shell am start -n "$ACT" --es demo "$st" > /dev/null 2>&1
  sleep 3
  adb exec-out screencap -p > shots/03_zustand_$st.png
done

# Noch eine halbe Minute laufen lassen: Dienst, Wachwort-Engine (ONNX) und Zeitgeber arbeiten weiter.
adb shell am start -n "$ACT" > /dev/null 2>&1
sleep 30
dialoge_weg
adb exec-out screencap -p > shots/04_nach_30s.png

# ---------------------------------------------------------------- Gesprächstest mit Claude
# Nur wenn der API-Schlüssel als GitHub-Secret ANTHROPIC_API_KEY hinterlegt ist. Die Fragen laufen
# genau den Weg einer gesprochenen Frage (ohne Mikrofon) bis zu Claude und zurück.
gfail=0
answers() { adb logcat -d -s JarvisTest:I 2>/dev/null | grep -E "antwort \[|fehler:" || true; }
ask() {  # ask <Name> <Frage> <Muster für die richtige Antwort> [Muster, das nicht vorkommen darf]
  local before line
  before=$(answers | wc -l)
  adb shell "am start -n $ACT --es testfrage '$2' ${ASK_EXTRA:-}" > /dev/null 2>&1
  for _ in $(seq 1 45); do
    sleep 2
    [ "$(answers | wc -l)" -gt "$before" ] && break
  done
  line=$(answers | tail -1)
  if [ "$(answers | wc -l)" -le "$before" ]; then
    say "  FEHLER $1: keine Antwort nach 90 s"; gfail=1; return
  fi
  say "  $1: ${line#*JarvisTest: }"
  if echo "$line" | grep -q "fehler:"; then gfail=1; return; fi
  if ! echo "$line" | grep -qiE "$3"; then say "  FEHLER $1: Antwort passt nicht zu /$3/"; gfail=1; fi
  # Falsche Zwischenergebnisse („Zweihundertzwei. Moment, Korrektur …“) sind beim Vorlesen genauso schlimm.
  if [ -n "${4:-}" ] && echo "$line" | grep -qiE "$4"; then say "  FEHLER $1: Antwort enthält /$4/"; gfail=1; fi
  LAST_LINE="$line"
}
if [ -n "${JARVIS_TESTKEY:-}" ]; then
  say "Gesprächstest mit Claude:"
  adb shell "am start -n $ACT --es testkey '$JARVIS_TESTKEY' --ez teststart true" > /dev/null 2>&1
  sleep 10
  ask "Rechnen" "Wie viel ist siebzehn mal drei? Antworte nur mit der Zahl." "(^|[^a-z])(51|einundf.nfzig)" "korrektur|moment"
  ask "Verlauf" "Und das Doppelte davon? Nur die Zahl." "(^|[^a-z])(102|einhundertzwei|hundertzwei)" "zweihundert|korrektur|moment"
  # Streaming: Eine Antwort aus zwei Sätzen muss Satz für Satz an die Sprachausgabe gehen („satz:“ im Protokoll),
  # nicht erst am Ende am Stück. Prüft das echte Datenformat der Claude-API, nicht nur nachgebaute Testdaten.
  saetze_vorher=$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "satz:" || true)
  ask "Streaming" "Erklaere in genau zwei kurzen Saetzen, was ein Toaster ist." "\\." "korrektur|moment"
  saetze=$(( $(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "satz:" || true) - saetze_vorher ))
  if [ "$saetze" -ge 2 ]; then
    say "  Streaming: $saetze Saetze einzeln an die Sprachausgabe"
  else
    say "  FEHLER Streaming: nur $saetze Satz/Saetze einzeln gesprochen (erwartet mindestens 2)"; gfail=1
  fi
  # Prompt-Caching: Ab der zweiten Frage muss die Grundanweisung aus dem Zwischenspeicher kommen.
  if echo "${LAST_LINE:-}" | grep -q "gelesen"; then
    say "  Cache: greift"
  else
    say "  Hinweis: Cache griff bei der zweiten Frage nicht"
  fi
  # Kostenbremse bei offenem Mikrofon: Nach einer Gesprächspause fragt erst Haiku, ob der Satz Jarvis galt.
  # Eine echte Frage muss durchkommen (sonst bliebe Jarvis stumm) – das ist hart. Dass Fernseh-Gerede
  # herausgefiltert wird, ist nur ein Hinweis: Durchgelassen kostet es Geld, schadet aber nicht.
  filter_vorher=$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "filter: " || true)
  ASK_EXTRA="--ez testoffen true" ask "Filter-ja" "Was ist die Hauptstadt von Frankreich?" "paris" "gefiltert"
  if [ "$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "filter: " || true)" -le "$filter_vorher" ]; then
    say "  FEHLER Filter: bei offenem Mikrofon nicht gefragt"; gfail=1
  else
    say "  Filter: $(adb logcat -d -s JarvisTest:I 2>/dev/null | grep "filter: " | tail -1 | sed 's/.*JarvisTest: //')"
  fi
  gfail_vorher=$gfail
  ASK_EXTRA="--ez testoffen true" ask "Filter-nein" "und morgen wird es im Norden regnerisch bei zwoelf Grad, mehr dazu gleich nach der Werbung" "gefiltert"
  if [ "$gfail" != "$gfail_vorher" ]; then
    say "  Hinweis Filter: Fernseh-Satz wurde nicht herausgefiltert (kostet Geld, kein Absturz)"
    gfail=$gfail_vorher
  fi
  adb exec-out screencap -p > shots/05_gespraech.png
  # Proaktives Coaching: Der Phasen-Wächter (Haiku) bekommt einen gemalten Einstellungs-Bildschirm – richtig ist
  # „ANDERES“. Prüft Modellname und Anfrageformat; ob er echte TFT-Bilder richtig einordnet, zeigt nur das Handy.
  phases() { adb logcat -d -s JarvisTest:I 2>/dev/null | grep -E "phase( fehler)?:" || true; }
  pvor=$(phases | wc -l)
  adb shell "am start -n $ACT --ez testwaechter true" > /dev/null 2>&1
  for _ in $(seq 1 30); do
    sleep 2
    [ "$(phases | wc -l)" -gt "$pvor" ] && break
  done
  pline=$(phases | tail -1)
  if [ "$(phases | wc -l)" -le "$pvor" ]; then
    say "  FEHLER Phasen-Wächter: keine Antwort nach 60 s"; gfail=1
  elif echo "$pline" | grep -q "phase: ANDERES"; then
    say "  Phasen-Wächter: ${pline#*JarvisTest: }"
  else
    say "  FEHLER Phasen-Wächter (erwartet ANDERES): ${pline#*JarvisTest: }"; gfail=1
  fi
  # Arts echte TFT-Bilder (.github/testbilder/waechter, Spielernamen unkenntlich). Der Dateiname sagt, was richtig ist:
  # „kampf__…“ → KAMPF, „anderes__…“ → ANDERES, „planung_1-3__…“ → PLANUNG 1-3. Nur Bericht, kein Abbruch: Ein
  # Sprachmodell kann einzelne Bilder anders sehen, und die APK soll daran nicht hängen. Kopiert per run-as in den
  # privaten Ordner der App (geht nur bei Debug-Builds).
  bilder=0
  for f in .github/testbilder/waechter/*.jpg; do
    [ -f "$f" ] || continue
    name=$(basename "$f")
    adb push "$f" "/data/local/tmp/wb_$name" > /dev/null 2>&1
    adb shell "run-as $PKG sh -c 'mkdir -p files/waechter && cp /data/local/tmp/wb_$name files/waechter/$name'" \
      > /dev/null 2>&1 && bilder=$((bilder + 1))
  done
  if [ "$bilder" -gt 0 ]; then
    fertig() { adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "waechter-bilder fertig" || true; }
    bvor=$(fertig)
    adb shell "am start -n $ACT --ez testwaechterbilder true" > /dev/null 2>&1
    for _ in $(seq 1 60); do
      sleep 2
      [ "$(fertig)" -gt "$bvor" ] && break
    done
    richtig=0
    gesehen=0
    while IFS= read -r zeile; do
      name=$(echo "$zeile" | sed -E 's/.*waechter-bild ([^:]+): .*/\1/')
      antwort=$(echo "$zeile" | sed -E 's/.*waechter-bild [^:]+: //')
      soll=$(echo "${name%%__*}" | tr '[:lower:]' '[:upper:]' | tr '_' ' ')
      gesehen=$((gesehen + 1))
      # Geprüft wird, was Jarvis aus der Antwort macht („=> PLANUNG 1-3“) – so zählen auch feste Regeln der App
      # (Runde 1-1 ist nie Planung). Ältere Builds ohne „=>“: die Rohantwort.
      entscheidung=$(echo "$antwort" | sed -n 's/.* => //p')
      [ -n "$entscheidung" ] || entscheidung="$antwort"
      # Vereinheitlichen: Großbuchstaben, Gedankenstriche als Bindestrich, Zeichen davor („**“) weg.
      ist=$(echo "$entscheidung" | tr '[:lower:]' '[:upper:]' | sed -E 's/–/-/g; s/‑/-/g; s/^[^A-Z]+//; s/ *- */-/g')
      if [ "${ist#"$soll"}" != "$ist" ]; then
        richtig=$((richtig + 1))
        say "  Wächter, echtes Bild $name: $antwort"
      else
        say "  Hinweis Wächter, echtes Bild $name: erwartet $soll, Antwort: $antwort"
      fi
    done < <(adb logcat -d -s JarvisTest:I 2>/dev/null | grep "waechter-bild " | tail -n "$bilder")
    say "  Phasen-Wächter auf Arts echten TFT-Bildern: $richtig von $bilder richtig ($gesehen beantwortet)"
  else
    say "  Hinweis: Arts TFT-Testbilder ließen sich nicht in die App kopieren"
  fi
else
  say "Gesprächstest übersprungen: kein API-Schlüssel (GitHub-Secret ANTHROPIC_API_KEY fehlt)"
fi

# Pocket TTS ist aus der App. Kein Modell-Download mehr.
say "Offline-Stimme (Pocket TTS) ist entfernt. Ersatz ist die Handy-Stimme. Das Wachwort bleibt."
if false; then
say "Offline-Stimme (Pocket TTS):"
HF=https://huggingface.co/haex-space/pocket-tts-sherpa-onnx/resolve/d8f5915ed8bd94e1aa3dbd5a219360b3bb966190/de
mkdir -p /tmp/pocket
pok=1
for f in lm_flow.int8.onnx lm_main.int8.onnx encoder.onnx decoder.int8.onnx text_conditioner.onnx vocab.json token_scores.json; do
  curl -sSfL --retry 3 --max-time 300 -o "/tmp/pocket/$f" "$HF/$f" || pok=0
done
curl -sSfL --retry 3 --max-time 60 -o /tmp/pocket/stimme.wav \
  https://huggingface.co/kyutai/tts-voices/resolve/main/vctk/p226_023_enhanced.wav || pok=0
if [ "$pok" = 1 ]; then
  for f in /tmp/pocket/*; do
    name=$(basename "$f")
    adb push "$f" "/data/local/tmp/pk_$name" > /dev/null 2>&1
    adb shell "run-as $PKG sh -c 'mkdir -p files/pocket && cp /data/local/tmp/pk_$name files/pocket/$name'" > /dev/null 2>&1
    adb shell rm -f "/data/local/tmp/pk_$name"
  done
  pocket() { adb logcat -d -s JarvisTest:I 2>/dev/null | grep -E "pocket" || true; }
  adb shell "am start -n $ACT --ez testpocket true" > /dev/null 2>&1
  # Der x86-Emulator rechnet Pocket TTS rund 50-mal langsamer als Echtzeit (Build 99: 114 s für 1,7 s Audio) –
  # hier zählt nur, dass die Bibliothek lädt und der erste Satz entsteht. Das Tempo misst Arts Handy
  # (Einstellungen → „Offline-Stimme ausprobieren“).
  for _ in $(seq 1 80); do
    sleep 3
    pocket | grep -qE "pocket (fertig|fehler)" && break
  done
  if pocket | grep -q "pocket fertig"; then
    pocket | grep -E "geladen|satz 1" | sed 's/.*JarvisTest: /  /' | while read -r l; do say "$l"; done
    say "  Offline-Stimme läuft auf Android (Tempo im Emulator ohne Aussagekraft)"
    adb exec-out run-as "$PKG" cat files/pocket/probe.wav > shots/pocket_probe.wav 2>/dev/null || true
    # Ablauf als Jarvis' Stimme: Antwort → Satz erzeugen → abspielen → zurück in den Ruhezustand („sprache fertig“).
    # Im Emulator dauert das ~1 Minute je Satz; hier zählt nur, dass es nicht hängt (Hinweis, kein Abbruch).
    fertig_vorher=$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c "sprache fertig" || true)
    adb shell "am start -n $ACT --ez testpocketstimme true --es testfrage 'Sag nur: Hallo.'" > /dev/null 2>&1
    for _ in $(seq 1 60); do
      sleep 5
      [ "$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c 'sprache fertig' || true)" -gt "$fertig_vorher" ] && break
    done
    if [ "$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -c 'sprache fertig' || true)" -gt "$fertig_vorher" ]; then
      say "  Offline-Stimme als Jarvis' Stimme: Antwort gesprochen, Ablauf endet sauber"
    else
      # Warum? Systemmeldungen zum Prozess (beendet, Speicherknappheit, Absturz in nativem Code).
      adb logcat -d 2>/dev/null | grep -E "Fatal signal|has died|lowmemorykiller|lmkd|Killing|OutOfMemory|tombstone|SIGSEGV|SIGABRT" \
        | grep -iE "jarvis|lowmem|lmkd" | tail -6 | sed 's/^/    system: /' | while read -r l; do say "$l"; done
      say "  WARNUNG Offline-Stimme als Jarvis' Stimme: nach 5 Minuten kein „Sprache fertig“ (hängt oder im Emulator zu langsam)"
      adb logcat -d -s JarvisTest:I 2>/dev/null | grep -E "pocket|satz:|sprechen:" | tail -5 | sed 's/.*JarvisTest: /    /' | while read -r l; do say "$l"; done
    fi
  elif pocket | grep -q "pocket fehler"; then
    say "  Hinweis Offline-Stimme: $(pocket | grep 'pocket fehler' | tail -1 | sed 's/.*JarvisTest: //')"
  else
    say "  Hinweis Offline-Stimme: kein erster Satz nach 4 Minuten"
    pocket | sed 's/.*JarvisTest: /    /' | while read -r l; do say "$l"; done
  fi
else
  say "  Hinweis Offline-Stimme: Modell ließ sich nicht herunterladen"
fi

fi

# ---------------------------------------------------------------- Selbst-Update: Download-Weg
# Die App lädt neue Builds zuerst über die GitHub-API (der normale Link antwortete am 8. Nov. meist mit 504).
# Hier ohne Anmeldung geprüft, wie auf dem Handy – mit der APK, die gerade als Test-App veröffentlicht ist.
if [ "${GITHUB_REF:-}" != "refs/heads/main" ] && [ -n "${GITHUB_REF_NAME:-}" ]; then
  rel="https://api.github.com/repos/${GITHUB_REPOSITORY:-sroroxd/Jarvis}/releases/tags/test-${GITHUB_REF_NAME}"
  relcode=$(curl -sS --max-time 20 -A Jarvis-App -o /tmp/release.json -w "%{http_code}" "$rel" 2>/dev/null || echo 000)
  asset=$(python3 -c '
import json, sys
try:
    a = [x for x in json.load(open("/tmp/release.json")).get("assets", []) if x.get("name", "").endswith(".apk")]
    print(a[0]["url"] if a else "")
except Exception:
    print("")' || true)
  if [ -n "$asset" ]; then
    code=$(curl -sS -L --max-time 120 -A Jarvis-App -H "Accept: application/octet-stream" \
             -o /tmp/update_test.apk -w "%{http_code}" "$asset" 2>/dev/null || echo 000)
    size=$(stat -c %s /tmp/update_test.apk 2>/dev/null || echo 0)
    if [ "$code" = "200" ] && [ "$size" -gt 1000000 ]; then
      say "Update-Weg (GitHub-API, ohne Anmeldung): HTTP 200, $((size / 1048576)) MB"
    else
      say "WARNUNG Update-Weg (GitHub-API, ohne Anmeldung): HTTP $code, $size Bytes – die App nimmt dann den normalen Link"
    fi
    rm -f /tmp/update_test.apk
  elif [ "$relcode" = "404" ]; then
    say "Hinweis: Update-Weg nicht geprüft (noch keine Test-App für diesen Zweig veröffentlicht)"
  else
    # Build 86: Hier stand „noch keine Test-App“, obwohl Build 85 veröffentlicht war – meist ist es die
    # Abfragegrenze der GitHub-API ohne Anmeldung (60 pro Stunde, CI-Rechner teilen sich Adressen).
    say "Hinweis: Update-Weg nicht geprüft (GitHub-API antwortete HTTP $relcode – meist die Abfragegrenze ohne Anmeldung)"
  fi
  rm -f /tmp/release.json
fi

# Anbieter und Stimme umschalten, ohne Netz und ohne bezahlten API-Aufruf.
if [ "$PKG" = de.art.jarvis.openaitest ]; then
  say "Anbieter und Stimme ohne Netz:"
  adb shell am start -n "$ACT" --es testanbieter claude --es teststimme local > /dev/null 2>&1
  sleep 2
  adb shell am start -n "$ACT" --es testanbieter openai --es teststimme eleven --ez testelevenkey true > /dev/null 2>&1
  sleep 2
  adb shell am start -n "$ACT" --es testanbieter openai --es teststimme openai > /dev/null 2>&1
  sleep 2
  routes=$(adb logcat -d -s JarvisTest:I 2>/dev/null | grep -E "anbieter:|wahl:" || true)
  echo "$routes" | tee -a "$report"
  echo "$routes" | grep -q "anbieter: claude" || { say "FEHLER Anbieter Claude nicht gesetzt"; uifail=1; }
  echo "$routes" | grep -q "wahl: local aufloesung: LOCAL text: false" || { say "FEHLER lokale Stimme nicht gesetzt"; uifail=1; }
  echo "$routes" | grep -q "anbieter: openai" || { say "FEHLER Anbieter OpenAI nicht gesetzt"; uifail=1; }
  echo "$routes" | grep -q "wahl: eleven aufloesung: ELEVEN text: true" || { say "FEHLER ElevenLabs-Textweg nicht gesetzt"; uifail=1; }
  echo "$routes" | grep -q "wahl: openai aufloesung: OPENAI text: false" || { say "FEHLER OpenAI-Stimme nicht gesetzt"; uifail=1; }
  if adb logcat -d 2>/dev/null | grep -E "api\.(openai|elevenlabs)\.com" >/dev/null; then
    say "FEHLER: Umschalten hat einen bezahlten API-Host berührt"
    uifail=1
  fi
fi

# Update-Dialog ohne Netz: nur anzeigen und „Später“ tippen.
if [ "$PKG" = de.art.jarvis.openaitest ]; then
  say "Update-Dialog:"
  adb shell am start -n "$ACT" --ez testupdate true > /dev/null 2>&1
  sleep 3
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  dialog=$(adb shell cat /sdcard/ui.xml 2>/dev/null || true)
  echo "$dialog" | grep -q "Jetzt aktualisieren" || { say "FEHLER Update-Dialog ohne „Jetzt aktualisieren“"; uifail=1; }
  echo "$dialog" | grep -q "Später" || { say "FEHLER Update-Dialog ohne „Später“"; uifail=1; }
  echo "$dialog" | grep -q "Testhinweis" || { say "FEHLER Update-Hinweis fehlt"; uifail=1; }
  bounds=$(echo "$dialog" | grep -oE 'text="Später"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' \
    | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1 || true)
  if [ -n "$bounds" ]; then
    read -r x1 y1 x2 y2 <<< "$(echo "$bounds" | tr -c '0-9' ' ')"
    adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
    sleep 1
    say "  „Später“ angetippt"
  else
    say "FEHLER „Später“ nicht antippbar"; uifail=1
  fi
fi

# ---------------------------------------------------------------- Auswertung
fail=$gfail
[ "$uifail" = 1 ] && fail=1
crashes=$(adb logcat -d -b crash 2>/dev/null | grep -A25 "Process: $PKG" || true)
if [ -n "$crashes" ]; then
  say "FEHLER: Absturz"
  echo "$crashes" | head -60 | tee -a "$report"
  fail=1
fi
anr=$(adb logcat -d 2>/dev/null | grep -E "ANR in $PKG" || true)
if [ -n "$anr" ]; then
  say "FEHLER: App reagiert nicht (ANR)"
  echo "$anr" | head -10 | tee -a "$report"
  fail=1
fi
if [ -z "$(adb shell pidof "$PKG" | tr -d '\r')" ]; then
  say "FEHLER: App-Prozess läuft nach dem Test nicht mehr"
  fail=1
fi
if adb shell dumpsys activity services "$PKG" | grep -q "JarvisService"; then
  say "Info: Hintergrunddienst läuft"
else
  say "Info: Hintergrunddienst läuft nicht (ohne API-Schlüssel erwartet)"
fi
# Nie leer lassen: GitHub lehnt leere Dateien beim Hochladen ab.
{ echo "Fehlerprotokoll (AndroidRuntime:E, leer = keine Fehler):"; adb logcat -d -s AndroidRuntime:E 2>/dev/null; } > shots/logcat_fehler.txt || true

if [ "$fail" -eq 0 ]; then
  say "BESTANDEN: installiert, gestartet, $einstellungen, 30 s gelaufen – kein Absturz, kein Hänger."
  [ -n "${JARVIS_TESTKEY:-}" ] && say "BESTANDEN: Gespräch mit Claude (Rechnen, Verlauf, Streaming)."
fi
exit "$fail"
