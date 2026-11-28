package de.art.jarvis;

import org.junit.Test;
import static org.junit.Assert.*;

public class SpeechRouteTest {
    @Test public void anbieterUndStimmeSindGetrennt() {
        assertEquals(SpeechRoute.Engine.OPENAI, SpeechRoute.choose(true, "openai", false));
        assertEquals(SpeechRoute.Engine.ELEVEN, SpeechRoute.choose(true, "eleven", true));
        assertEquals(SpeechRoute.Engine.LOCAL, SpeechRoute.choose(true, "local", true));
        assertEquals(SpeechRoute.Engine.LOCAL, SpeechRoute.choose(false, "openai", true));
        assertEquals(SpeechRoute.Engine.ELEVEN, SpeechRoute.choose(false, "eleven", true));
        assertEquals(SpeechRoute.Engine.LOCAL, SpeechRoute.choose(false, "local", false));
    }

    @Test public void elevenLabsOhneSchluesselFaeelltAufDieLokaleStimmeZurueck() {
        assertEquals(SpeechRoute.Engine.LOCAL, SpeechRoute.choose(true, "eleven", false));
        assertEquals(SpeechRoute.Engine.LOCAL, SpeechRoute.choose(false, "eleven", false));
        assertEquals(SpeechRoute.LOCAL, SpeechRoute.normalize("unbekannt"));
        assertEquals(SpeechRoute.LOCAL, SpeechRoute.normalize(null));
    }

    @Test public void externeStimmeBeiOpenAiVerlangtNurText() {
        assertTrue(SpeechRoute.textOnly(true, "eleven", true));
        assertTrue(SpeechRoute.textOnly(true, "local", false));
        assertTrue("Ohne ElevenLabs-Schlüssel bleibt es Text, die lokale Stimme spricht", SpeechRoute.textOnly(true, "eleven", false));
        assertFalse(SpeechRoute.textOnly(true, "openai", true));
        assertFalse(SpeechRoute.textOnly(false, "eleven", true));
        assertFalse(SpeechRoute.textOnly(false, "openai", false));
    }
}
