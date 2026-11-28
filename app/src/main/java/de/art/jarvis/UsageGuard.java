package de.art.jarvis;

/** Weiche Obergrenzen. 0 heißt aus. Gezählt wird lokal, ohne zusätzlichen API-Aufruf. */
final class UsageGuard {
    static final int DEFAULT_OPENAI_TOKENS = 200_000;
    static final int DEFAULT_ELEVEN_CHARS = 8_000;

    private UsageGuard() {}

    static boolean over(long used, int limit) {
        return limit > 0 && used >= limit;
    }

    static float clamp01(float value) {
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    static float clampSpeed(float value) {
        if (value < 0.7f) return 0.7f;
        if (value > 1.2f) return 1.2f;
        return value;
    }

    static int nonNegative(int value) {
        return Math.max(0, value);
    }
}
