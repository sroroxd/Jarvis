package de.art.jarvis;

import java.time.LocalDate;
import org.junit.Test;
import static org.junit.Assert.*;

public class TftCoachTest {
    private static final LocalDate VERIFIED = LocalDate.of(2026, 12, 5);

    @Test public void liveCoachingUsesReportedGameStateForOneImmediateAction() {
        assertFalse(TftCoach.allowsScreen(true));
        assertTrue(TftCoach.allowsScreen(false));
        String rules = TftCoach.liveContext(VERIFIED);
        assertTrue(rules.contains("Du siehst kein Bildschirmbild"));
        assertTrue(rules.contains("empfehle genau eine sofort ausführbare Aktion"));
        assertTrue(rules.contains("höchstens ein kurzer Satz"));
        assertTrue(rules.contains("Plan für Folgefragen"));
        assertTrue(rules.contains("Nutze Arts Angaben zur aktuellen Partie"));
        assertTrue(rules.contains("stelle genau eine kurze Rückfrage"));
        assertFalse(rules.contains("keinen Live-Zug empfehlen"));
    }

    @Test public void onlyTimeBoundVerifiedFactsAreIncluded() {
        String prompt = TftCoach.liveContext(VERIFIED);
        assertTrue(prompt.contains("Patch 19.1"));
        assertTrue(prompt.contains("60 ERF"));
        assertTrue(prompt.contains("keine Rangliste"));
        assertTrue(TftCoach.liveContext(VERIFIED.plusDays(3)).contains("19.1"));
        assertFalse(TftCoach.liveContext(VERIFIED.minusDays(1)).contains("19.1"));
        String expired = TftCoach.liveContext(VERIFIED.plusDays(4));
        assertTrue(expired.contains("Kein frisch geprüfter Patchstand"));
        assertFalse(expired.contains("19.1"));
    }
    @Test public void explicitRuleQuestionsHaveDeterministicLocalAnswers() {
        assertEquals("Von Stufe 7 auf 8: 60 ERF.",
                TftCoach.lookup("Wie viel ERF kostet der Aufstieg von Stufe 7 auf 8?", VERIFIED));
        assertEquals("Patch 19.1, Prismatische Tour.", TftCoach.lookup("Welchen Patch haben wir?", VERIFIED));
        assertEquals("Mein Patchstand ist nicht frisch geprüft.", TftCoach.lookup("Welchen Patch haben wir?", VERIFIED.plusDays(4)));
        assertNull(TftCoach.lookup("Soll ich jetzt auf Stufe 8 gehen?", VERIFIED));
    }
}
