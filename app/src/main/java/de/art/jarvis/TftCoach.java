package de.art.jarvis;

import java.time.LocalDate;

/** Von Riot geprüfte Spielregeln, keine automatische Websuche und kein Ersatz für das aktuelle Spielfeld. */
final class TftCoach {
    static final String PATCH_SOURCE = "https://teamfighttactics.leagueoflegends.com/de-de/news/game-updates/teamfight-tactics-patch-19-1/";
    private static final LocalDate CHECKED = LocalDate.of(2026, 12, 5);
    // Vorsichtige lokale Frist, kein von Riot zugesagtes Enddatum. Danach wird nichts als aktuell ausgegeben.
    private static final LocalDate USE_UNTIL_EXCLUSIVE = LocalDate.of(2026, 12, 9);
    private static final String RULES =
            "Für TFT-Fragen: direkt antworten, höchstens ein kurzer Satz. "
            + "Nur auf Nachfrage ein kurzer Grund. Bei „nur Name“ wirklich nur den Namen. "
            + "Nutze offizielle deutsche TFT-Begriffe. "
            + "Behalte im laufenden Gespräch unser vereinbartes Ziel und den Plan für Folgefragen. "
            + "Frühere Aussagen und Notizen sind nie Beleg für den aktuellen Spielstand. "
            + "Wenn Art in seiner laufenden Partie nach einem Zug fragt, empfehle genau eine sofort ausführbare Aktion, "
            + "etwa Gold sparen, aufsteigen, den Händler aktualisieren, eine Einheit kaufen oder eine Verstärkung wählen. "
            + "Wenn eine entscheidende Angabe fehlt, stelle genau eine kurze Rückfrage. Erfinde keine Spielstandsdaten.";

    private TftCoach() {}

    static boolean allowsScreen(boolean tftMode) {
        return !tftMode;
    }

    private static boolean verified(LocalDate today) {
        return today != null && !today.isBefore(CHECKED) && today.isBefore(USE_UNTIL_EXCLUSIVE);
    }

    /** Local answer for explicit rule questions recognized by Android speech, before the provider call. */
    static String lookup(String question, LocalDate today) {
        if (question == null) return null;
        String q = question.toLowerCase(java.util.Locale.GERMAN).trim();
        boolean experience = q.matches("(wie viel|wieviel) (erf|xp|erfahrungspunkte) (kostet|braucht) (der )?(aufstieg )?von (stufe |level )?(7|sieben) (auf|bis) (stufe |level )?(8|acht)[?.!]?");
        boolean patch = q.matches("(welcher|welchen) patch (gilt|haben wir)[?.!]?");
        if (!experience && !patch) return null;
        if (!verified(today)) return "Mein Patchstand ist nicht frisch geprüft.";
        return experience ? "Von Stufe 7 auf 8: 60 ERF." : "Patch 19.1, Prismatische Tour.";
    }

    static String liveContext(LocalDate today) {
        String base = "\nTFT-Live-Coaching: Du siehst kein Bildschirmbild. Nutze Arts Angaben zur aktuellen Partie und sein vereinbartes Ziel, "
                + "um live einen konkreten Zug zu empfehlen. Die neuesten Angaben haben Vorrang. "
                + "Regel- und Begriffsfragen beantwortest du direkt. "
                + RULES;
        if (!verified(today)) {
            return base + " Kein frisch geprüfter Patchstand. "
                    + "Behaupte keine aktuelle Meta oder patchabhängige Mechanik aus der Erinnerung.";
        }
        return base
                + " Riot-Fakten: EUW, Set 19 „Prismatische Tour“, Patch 19.1, geprüft am 05.12.2026. "
                + "Aufstieg von Stufe 7 auf 8 kostet 60 ERF. Freischaltbare Champions erscheinen "
                + "nach der Freischaltung bei der nächsten Händleraktualisierung ganz rechts. "
                + "Prismatische Attributsschwellen von HEARTSTEEL, K/DA, Pentakill, True Damage und Ionic Spark "
                + "erfordern ihre prismatische Attribut-Quest. Das sind Spielregeln, keine Rangliste.";
    }
}
