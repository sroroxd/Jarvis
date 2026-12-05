# Selbst-Update und dauerhafter Signierschlüssel

Die App sucht beim Start und über **Einstellungen → Nach Updates suchen** die neuere Fassung ihres eigenen Kanals auf GitHub. Sie zeigt Version und Hinweis, lädt die APK, prüft die SHA-256 und spielt sie mit der System-Installation ein.

Das geht nur, wenn jede Fassung mit **demselben** Schlüssel signiert ist. Ein neuer Schlüssel bei jedem Build lässt sich nicht über die alte App installieren.

## Einmalig: Schlüssel anlegen

Nur auf dem eigenen Rechner, nie ins Git-Repository legen und die `.p12`-Datei danach nicht weitergeben.

```bash
keytool -genkeypair -v \
  -keystore jarvis-update.p12 -storetype PKCS12 \
  -alias jarvis-update -keyalg RSA -keysize 3072 -validity 10000 \
  -dname "CN=Jarvis Update, O=Art"
```

Beide Passwörter merken (Speicher- und Schlüsselpasswort). Dann den Inhalt ohne Zeilenumbruch kodieren:

```bash
base64 -w 0 jarvis-update.p12
```

Unter **GitHub → sroroxd/Jarvis → Settings → Secrets and variables → Actions** diese Secrets anlegen:

| Name | Inhalt |
|---|---|
| `JARVIS_UPDATE_KEYSTORE_B64` | die Base64-Zeile |
| `JARVIS_UPDATE_STORE_PASSWORD` | Speicherpasswort |
| `JARVIS_UPDATE_KEY_PASSWORD` | Schlüsselpasswort |
| `JARVIS_UPDATE_KEY_ALIAS` | `jarvis-update` |

Die Datei `jarvis-update.p12` bleibt bei Art. Ohne sie kann später niemand eine Fassung bauen, die sich über die installierte App legt.

## Erste Installation

Die CI veröffentlicht erst, wenn die vier Secrets da sind. Fehlen sie, laufen Tests und Emulator, es gibt aber **keine** APK. Es wird kein Wegwerfschlüssel mehr erzeugt.

Die erste APK mit diesem Schlüssel muss einmal von Hand installiert werden. Die bisherige „Jarvis OpenAI Test“ (1.0.194, 1.0.195 und jeder Build mit flüchtigem Schlüssel) vorher entfernen, nicht die Produktiv-App `de.art.jarvis`. Danach aktualisiert die App sich selbst.

## Ablauf in der App

1. Beim Öffnen, höchstens alle 30 Minuten, fragt die App `api.github.com` nach dem Release `test-<eigener Zweig>`. Die Produktiv-App nimmt das neueste stabile Release.
2. Liegt ein höherer Build mit passender APK und SHA-256 vor, erscheint ein Hinweis mit den Release-Notizen, **Jetzt aktualisieren** und **Später**.
3. **Später** merkt sich genau diesen Build. **Jetzt aktualisieren** lädt die Datei über HTTPS. Erlaubt sind nur `github.com`, `objects.githubusercontent.com` und `release-assets.githubusercontent.com` (dort leitet GitHub die Datei hin).
4. Die SHA-256 wird mit dem `digest` der Release-Datei verglichen. Stimmt sie nicht, wird nichts installiert.
5. Fehlt die Erlaubnis „Unbekannte Apps installieren“, öffnet die App die Systemseite. Danach denselben Knopf noch einmal tippen.
6. Die Installation läuft über die PackageInstaller-Sitzung. Android kann einmal nachfragen; danach startet die neue Version.

Die GitHub-Abfrage braucht keinen Schlüssel. Ist die Grenze erreicht, sagt die App das und versucht es nicht in einer Schleife.

## Automatisch beim Öffnen (Build 203)

Unter **Einstellungen → Updates** lässt sich die automatische Installation aktivieren.
Sie ist zunächst aus. Sie startet nur auf der sichtbaren Startseite, in validiertem ungetaktetem WLAN,
mit erteilter Installationsberechtigung und ohne laufende Sitzung. Vor dem Installieren werden diese
Bedingungen erneut geprüft. Android kann trotzdem eine Bestätigung verlangen. Nach einem nicht
abgeschlossenen automatischen Versuch kann derselbe Build manuell geladen werden.
Im Debug-Build ist der Schalter nicht nutzbar. Separat installierte Library-Vorschauen können wegen
einer anderen Paket-ID und Debug-Signatur nicht den signierten Kanal übernehmen.
