package de.art.jarvis;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ElevenVoiceTest {
    @Test public void gaborIstDasStandardprofil() throws Exception {
        ElevenVoice.Profile gabor = ElevenVoice.gabor();
        assertEquals("GLj2KbcVkkaJyMhHtPCU", gabor.voiceId);
        assertEquals("eleven_flash_v2_5", gabor.model);
        JSONObject body = ElevenVoice.request("Guten Abend, Sir.", gabor);
        assertEquals("Guten Abend, Sir.", body.getString("text"));
        assertEquals("eleven_flash_v2_5", body.getString("model_id"));
        JSONObject settings = body.getJSONObject("voice_settings");
        assertEquals(0.90, settings.getDouble("speed"), 0.001);
        assertEquals(0.35, settings.getDouble("stability"), 0.001);
        assertEquals(0.90, settings.getDouble("similarity_boost"), 0.001);
        assertEquals(0.25, settings.getDouble("style"), 0.001);
        assertTrue(settings.getBoolean("use_speaker_boost"));
    }

    @Test public void parameterLassenSichBegrenzenUndLeerBleibtGabor() {
        ElevenVoice.Profile custom = ElevenVoice.sanitize("  eigene  ", " eleven_multilingual_v2 ", 2f, -1f, 0.5f, 0.2f, false);
        assertEquals("eigene", custom.voiceId);
        assertEquals("eleven_multilingual_v2", custom.model);
        assertEquals(1.2f, custom.speed, 0.001f);
        assertEquals(0f, custom.stability, 0.001f);
        assertFalse(custom.speakerBoost);
        ElevenVoice.Profile fallback = ElevenVoice.sanitize(" ", "", 0.1f, 2f, 2f, 2f, true);
        assertEquals(ElevenVoice.VOICE_ID, fallback.voiceId);
        assertEquals(ElevenVoice.MODEL, fallback.model);
        assertEquals(0.7f, fallback.speed, 0.001f);
        assertEquals(1f, fallback.stability, 0.001f);
    }
}
