package de.art.jarvis;

/**
 * Anbieter und Stimme sind getrennt. OpenAI-Audio gibt es nur, wenn OpenAI der Anbieter
 * und die OpenAI-Stimme gewählt ist. Sonst spricht eine externe Stimme den Text.
 */
final class SpeechRoute {
    static final String OPENAI = "openai";
    static final String ELEVEN = "eleven";
    static final String LOCAL = "local";

    enum Engine { OPENAI, ELEVEN, LOCAL }

    private SpeechRoute() {}

    static String normalize(String value) {
        if (value == null) return LOCAL;
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (OPENAI.equals(v) || ELEVEN.equals(v) || LOCAL.equals(v)) return v;
        return LOCAL;
    }

    /**
     * @param elevenKeyPresent ohne Schlüssel ist ElevenLabs nicht ausführbar und fällt auf die lokale Stimme zurück
     */
    static Engine choose(boolean openAiProvider, String voiceSystem, boolean elevenKeyPresent) {
        String voice = normalize(voiceSystem);
        if (OPENAI.equals(voice)) return openAiProvider ? Engine.OPENAI : Engine.LOCAL;
        if (ELEVEN.equals(voice)) return elevenKeyPresent ? Engine.ELEVEN : Engine.LOCAL;
        return Engine.LOCAL;
    }

    /** OpenAI soll nur Text liefern, damit die Ausgabe-Audio nicht zusätzlich berechnet wird. */
    static boolean textOnly(boolean openAiProvider, String voiceSystem, boolean elevenKeyPresent) {
        return openAiProvider && choose(openAiProvider, voiceSystem, elevenKeyPresent) != Engine.OPENAI;
    }
}
