package de.art.jarvis;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CoachMemoryTest {
    @Test public void notesOnlyForTftWithFreshImage() {
        assertEquals("", CoachMemory.context(false, true, "custom rule", "confirmed note"));
        String missing = CoachMemory.context(true, false, "custom rule", "confirmed note");
        assertTrue(missing.contains("custom rule"));
        assertTrue(missing.contains("Nicht sicher erkennbar"));
        assertFalse(missing.contains("confirmed note"));
        String fresh = CoachMemory.context(true, true, "custom rule", "confirmed note");
        assertTrue(fresh.contains("Bestätigte Match-Notiz"));
        assertTrue(fresh.contains("confirmed note"));
        assertTrue(fresh.contains("ausschließlich das neueste"));
    }

    @Test public void matchExpiresAndRejectsFutureTimestamps() {
        long saved = 100;
        assertEquals("", CoachMemory.activeMatch("note", saved, saved - 1));
        assertEquals("note", CoachMemory.activeMatch(" note ", saved, saved + CoachMemory.MATCH_TTL_MS - 1));
        assertEquals("", CoachMemory.activeMatch("note", saved, saved + CoachMemory.MATCH_TTL_MS));
        assertEquals("", CoachMemory.activeMatch("note", 0, saved));
    }

    @Test public void boundedNotesDoNotSplitAUnicodePair() {
        String prefix = "a".repeat(CoachMemory.LIMIT - 1);
        assertEquals(prefix, CoachMemory.normalize(prefix + "🐶"));
    }

    @Test public void realtimePreservesModalitiesAndLimitsNoteToOneResponse() throws Exception {
        String context = CoachMemory.context(true, true, "", "confirmed note");
        JSONObject event = RealtimeProtocol.responseCreate(false, true, context);
        JSONObject response = event.getJSONObject("response");
        assertEquals("text", response.getJSONArray("output_modalities").getString(0));
        assertTrue(response.getString("instructions").contains("confirmed note"));
        assertFalse(RealtimeProtocol.session(false, true).getString("instructions").contains("confirmed note"));
        assertFalse(RealtimeProtocol.responseCreate(true, false, "").has("response"));
    }
}
