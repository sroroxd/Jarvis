package de.art.jarvis;

import org.json.JSONException;
import org.json.JSONObject;

/** Standardprofil „Gabor – original“ und die daraus gebaute ElevenLabs-Anfrage. */
final class ElevenVoice {
    static final String PROFILE_NAME = "Gabor – original";
    static final String VOICE_ID = "GLj2KbcVkkaJyMhHtPCU";
    static final String MODEL = "eleven_flash_v2_5";
    static final float SPEED = 0.90f;
    static final float STABILITY = 0.35f;
    static final float SIMILARITY = 0.90f;
    static final float STYLE = 0.25f;
    static final boolean SPEAKER_BOOST = true;

    static final class Profile {
        final String voiceId;
        final String model;
        final float speed;
        final float stability;
        final float similarity;
        final float style;
        final boolean speakerBoost;

        Profile(String voiceId, String model, float speed, float stability, float similarity, float style, boolean speakerBoost) {
            this.voiceId = voiceId;
            this.model = model;
            this.speed = speed;
            this.stability = stability;
            this.similarity = similarity;
            this.style = style;
            this.speakerBoost = speakerBoost;
        }
    }

    private ElevenVoice() {}

    static Profile gabor() {
        return sanitize(VOICE_ID, MODEL, SPEED, STABILITY, SIMILARITY, STYLE, SPEAKER_BOOST);
    }

    static Profile sanitize(String voiceId, String model, float speed, float stability, float similarity, float style, boolean speakerBoost) {
        String voice = voiceId == null || voiceId.trim().isEmpty() ? VOICE_ID : voiceId.trim();
        String chosen = model == null || model.trim().isEmpty() ? MODEL : model.trim();
        return new Profile(voice, chosen,
                UsageGuard.clampSpeed(speed),
                UsageGuard.clamp01(stability),
                UsageGuard.clamp01(similarity),
                UsageGuard.clamp01(style),
                speakerBoost);
    }

    static JSONObject request(String text, Profile profile) throws JSONException {
        Profile p = profile == null ? gabor() : profile;
        JSONObject settings = new JSONObject()
                .put("stability", (double) p.stability)
                .put("similarity_boost", (double) p.similarity)
                .put("style", (double) p.style)
                .put("use_speaker_boost", p.speakerBoost)
                .put("speed", (double) p.speed);
        return new JSONObject()
                .put("text", text)
                .put("model_id", p.model)
                .put("voice_settings", settings);
    }
}
