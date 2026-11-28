package de.art.jarvis;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/** Nur ein lokaler Schein-Server. Kein Aufruf bei OpenAI oder ElevenLabs. */
public class KeyProbeTest {

    @Test public void annahmeUndAblehnungOhneSchluesselImText() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"data\":[]}"));
            server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":\"bad\"}"));
            server.start();
            String url = server.url("/models").toString();
            KeyProbe.Outcome ok = KeyProbe.get(url, "Authorization", "Bearer local-test-only");
            assertTrue(ok.ok);
            assertFalse(ok.message.contains("local-test-only"));
            KeyProbe.Outcome denied = KeyProbe.get(url, "xi-api-key", "local-test-only");
            assertFalse(denied.ok);
            assertFalse(denied.message.contains("local-test-only"));
            assertFalse(server.takeRequest().getHeader("Authorization").isEmpty());
        }
    }
}
