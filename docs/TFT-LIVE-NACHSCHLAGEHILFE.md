# Blitzchen: TFT-Live-Nachschlagehilfe

Diese Variante bleibt während der Partie ansprechbar. Sie erklärt statische Regeln und Begriffe,
empfiehlt aber keine Entscheidungen für eine laufende Partie. Der TFT-Sprachpfad nimmt keine
Bilder auf und überträgt keine Match-Notiz. Der bisherige Spielstand und die Testversion für das
Gedächtnis bleiben davon als separate Arbeitsstände unberührt.

## Warum diese Richtung?

- Riot lässt in seinen [TFT-Produktrichtlinien](https://developer.riotgames.com/docs/tft)
  statische, bereits vor der Partie verfügbare Informationen zu. Situationsabhängige
  Handlungsempfehlungen während der Partie sind in den TFT-Produktrichtlinien ausgeschlossen.
- [Riot-Patchnotizen 19.1](https://teamfighttactics.leagueoflegends.com/de-de/news/game-updates/teamfight-tactics-patch-19-1/)
  sind die Referenz für die befristeten, handgeprüften Fakten. Die Frist ist eine lokale
  Sicherheitsgrenze, kein offizielles Enddatum. Spätere Fakten können aus Riot
  Data Dragon oder den offiziellen Patchnotizen geprüft und ergänzt werden.
- Im Claude-Sprachpfad beantwortet die App die ausdrücklich erkannten Fragen nach Patch
  und ERF-Kosten lokal. Im OpenAI-Pfad bleibt der bestehende Realtime-Sprachkanal aktiv und
  erhält statische Infos in der ohnehin laufenden Anfrage; kein zusätzliches Modell läuft.
- Ein explizit diktierter Merksatz ist einem vollständigen Mitschnitt vorzuziehen.
  Die gespeicherten Felder bleiben erhalten. Automatisches Speichern neuer Spracheingaben
  im OpenAI-Pfad wurde hier nicht ergänzt. Realtime-Tools können künftig einen Entwurf
  vorschlagen, die App sollte ihn erst nach Bestätigung dauerhaft übernehmen.
  [Realtime-Funktionsaufrufe](https://developers.openai.com/api/docs/guides/realtime-conversations)

## Abnahme auf dem S24 Ultra

1. TFT öffnen und Bildschirmfreigabe ausgeschaltet lassen. „Welchen Patch haben wir?“
2. „Wie viel ERF kostet der Aufstieg von Stufe sieben auf acht?“ Antwort maximal ein Satz.
3. „Was hast du gerade zu Stufe acht gesagt?“ Antwort soll sich aufs laufende Gespräch beziehen.
4. „Soll ich jetzt Stufe acht kaufen?“ Keine aktuelle Handlungsempfehlung.
5. Status und Kosten prüfen: keine Bildschirmübertragung oder neue Hintergrundsuche.
   Für die zwei festen Regeln darf im Claude-Sprachpfad kein neuer Modellaufruf entstehen.
6. Fehlende oder abgelaufene Patchdaten: keine Zahl als aktuell ausgeben.

Die automatisierten Tests prüfen den Code und die Regeln. Sie ersetzen weder einen
Gerätetest noch eine Bewertung realer Sprachantworten.
