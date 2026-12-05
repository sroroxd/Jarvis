package de.art.jarvis;

import android.content.Context;
import android.content.SharedPreferences;

/** Einstellungen. Liegen nur privat auf dem Handy und überstehen Neustarts. */
public final class Prefs {
    /** Alltag: Sonnet 5.5, Nachdenken nur bei Bedarf (Stufe „low“) – schnell und genau. Haiku 5.5 bleibt als Sparoption wählbar. */
    public static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    public static final String BUDGET_MODEL = "claude-haiku-5-5";
    public static final String TFT_MODEL = "claude-sonnet-5-5";

    /**
     * Standard-Stimmen für die Handy-Sprachausgabe, in dieser Reihenfolge gesucht:
     * Miro (deutsch, männlich – Arts Wahl) → Thorsten (deutsch, männlich) → Alan (britisch, Notlösung).
     * Die Ausgabe wählt {@link #voiceSystem()} getrennt vom KI-Anbieter. ElevenLabs nutzt
     * standardmäßig das Profil „Gabor – original“.
     */
    public static final String[] DEFAULT_VOICE_HINTS = {"miro", "thorsten", "alan"};
    public static final float DEFAULT_RATE = 0.95f;
    public static final float DEFAULT_PITCH = 0.9f;
    /** Wartezeit nach einer Sprechpause, bevor Jarvis die Frage abschickt. */
    public static final int DEFAULT_PAUSE_MS = 1200;

    private final SharedPreferences sp;
    private final SecretStore secrets;

    public Prefs(Context context) {
        sp = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
        secrets = new SecretStore(context, sp);
        // Vorhandene Schlüssel sicher migrieren, bevor irgendein App-Pfad sie verwendet.
        for (String name : new String[]{"api_key", "eleven_key", "github_token", "agent_token", "openai_key"}) secrets.read(name);
        sp.edit().remove("backup_keys").putBoolean("pocket_voice", false).apply();
    }

    public String credentialsError() { return secrets.error(); }

    /**
     * OpenAI Realtime. In der OpenAI-Test-App ist das der Standard, damit die App ohne Claude-Schlüssel läuft.
     * Claude bleibt als zweiter Anbieter wählbar.
     */
    public boolean openAiSelected() { return BuildConfig.OPENAI_TEST && sp.getBoolean("openai_selected", true); }
    public void setOpenAiSelected(boolean selected) { sp.edit().putBoolean("openai_selected", BuildConfig.OPENAI_TEST && selected).apply(); }

    /** {@code openai}, {@code eleven} oder {@code local}. Leer heißt: bisheriges Verhalten beibehalten. */
    public String voiceSystem() {
        String stored = sp.getString("voice_system", "").trim();
        if (!stored.isEmpty()) return SpeechRoute.normalize(stored);
        // Nie gewählt: ElevenLabs. Ein gespeichertes „openai“ oder „local“ bleibt.
        return SpeechRoute.ELEVEN;
    }

    public void setVoiceSystem(String value) {
        sp.edit().putString("voice_system", SpeechRoute.normalize(value)).apply();
    }
    public String openAiKey() { return secrets.read("openai_key"); }
    public void setOpenAiKey(String value) { secrets.write("openai_key", Text.cleanKey(value)); }
    public boolean selectedProviderReady() { return !(openAiSelected() ? openAiKey() : apiKey()).isEmpty(); }

    public String apiKey() {
        return secrets.read("api_key").trim();
    }

    public void setApiKey(String value) {
        secrets.write("api_key", Text.cleanKey(value));
    }

    public String apiKeyPreview() {
        return Text.keyPreview(apiKey());
    }

    /** Eingetragenes Modell oder leer. */
    public String rawModel() {
        return sp.getString("model", "").trim();
    }

    public static boolean isValidModel(String m) {
        return Text.isValidModel(m);
    }

    public void setModel(String value) {
        sp.edit().putString("model", value == null ? "" : value.trim()).apply();
    }

    /** Eingetragenes Modell oder der Standard. */
    public String model() {
        String m = rawModel();
        if (isValidModel(m)) return m;
        return tftMode() ? TFT_MODEL : DEFAULT_MODEL;
    }

    // ------------------------------------------------------------ Stimme
    // Neue Schlüssel („…_v2“), damit die neuen Standards auch bei bestehender Installation greifen.

    /** Paketname der Sprachausgabe-Engine; leer = automatisch (SherpaTTS bevorzugt). */
    public String engine() {
        return sp.getString("engine_v2", "");
    }

    public void setEngine(String value) {
        sp.edit().putString("engine_v2", value == null ? "" : value).apply();
    }

    /** Name der gewählten Stimme; leer = automatisch (siehe DEFAULT_VOICE_HINTS). */
    public String voiceName() {
        return sp.getString("voice_v3", "");
    }

    public void setVoiceName(String value) {
        sp.edit().putString("voice_v3", value == null ? "" : value).apply();
    }

    public float pitch() {
        return sp.getFloat("pitch_v2", DEFAULT_PITCH);
    }

    public void setPitch(float value) {
        sp.edit().putFloat("pitch_v2", value).apply();
    }

    public float rate() {
        return sp.getFloat("rate_v2", DEFAULT_RATE);
    }

    public void setRate(float value) {
        sp.edit().putFloat("rate_v2", value).apply();
    }

    // ------------------------------------------------------------ Zuhören

    public int pauseMs() {
        return sp.getInt("pause_ms_v2", DEFAULT_PAUSE_MS);
    }

    public void setPauseMs(int value) {
        sp.edit().putInt("pause_ms_v2", value).apply(); // v2: neue Bedeutung, einmalig auf 1,2 s zurückgesetzt
    }

    // ------------------------------------------------------------ Gedächtnis

    /** Dauerhaftes Gedächtnis: ein Fakt pro Zeile („- …“). */
    public String memory() {
        return sp.getString("memory", "").trim();
    }

    public void setMemory(String value) {
        sp.edit().putString("memory", value == null ? "" : value.trim()).apply();
    }

    String coachRules() { return sp.getString("coach_rules", ""); }

    void setCoachRules(String value) {
        sp.edit().putString("coach_rules", CoachMemory.normalize(value)).apply();
    }

    String activeCoachMatch() {
        return CoachMemory.activeMatch(sp.getString("coach_match", ""),
                sp.getLong("coach_match_at", 0), System.currentTimeMillis());
    }

    void setCoachMatch(String value) {
        String note = CoachMemory.normalize(value);
        SharedPreferences.Editor edit = sp.edit();
        if (note.isEmpty()) edit.remove("coach_match").remove("coach_match_at");
        else edit.putString("coach_match", note).putLong("coach_match_at", System.currentTimeMillis());
        edit.apply();
    }

    String coachContext(boolean fresh) {
        boolean tft = tftMode();
        if (!tft) return "";
        String style = CoachMemory.normalize(coachRules());
        return (style.isEmpty() ? "" : "\nArts optionale Stilwünsche, soweit sie mit der Live-Nachschlagehilfe vereinbar sind: " + style)
                + TftCoach.liveContext(java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin")));
    }

    // ------------------------------------------------------------ Premium-Stimme (ElevenLabs, optional)

    public String elevenKey() {
        return secrets.read("eleven_key");
    }

    public void setElevenKey(String value) {
        secrets.write("eleven_key", Text.cleanKey(value));
    }

    public String rawElevenModel() {
        return sp.getString("eleven_model", "").trim();
    }

    public String elevenModel() {
        String model = rawElevenModel();
        return model.isEmpty() ? ElevenVoice.MODEL : model;
    }

    public void setElevenModel(String value) {
        sp.edit().putString("eleven_model", value == null ? "" : value.trim()).apply();
    }

    public float elevenSpeed() { return sp.getFloat("eleven_speed", ElevenVoice.SPEED); }
    public void setElevenSpeed(float value) { sp.edit().putFloat("eleven_speed", UsageGuard.clampSpeed(value)).apply(); }
    public float elevenStability() { return sp.getFloat("eleven_stability", ElevenVoice.STABILITY); }
    public void setElevenStability(float value) { sp.edit().putFloat("eleven_stability", UsageGuard.clamp01(value)).apply(); }
    public float elevenSimilarity() { return sp.getFloat("eleven_similarity", ElevenVoice.SIMILARITY); }
    public void setElevenSimilarity(float value) { sp.edit().putFloat("eleven_similarity", UsageGuard.clamp01(value)).apply(); }
    public float elevenStyle() { return sp.getFloat("eleven_style", ElevenVoice.STYLE); }
    public void setElevenStyle(float value) { sp.edit().putFloat("eleven_style", UsageGuard.clamp01(value)).apply(); }
    public boolean elevenSpeakerBoost() { return sp.getBoolean("eleven_boost", ElevenVoice.SPEAKER_BOOST); }
    public void setElevenSpeakerBoost(boolean value) { sp.edit().putBoolean("eleven_boost", value).apply(); }

    public ElevenVoice.Profile elevenProfile() {
        return ElevenVoice.sanitize(rawElevenVoice(), sp.getString("eleven_model", ""),
                elevenSpeed(), elevenStability(), elevenSimilarity(), elevenStyle(), elevenSpeakerBoost());
    }

    public int openAiTokenLimit() { return sp.getInt("openai_token_limit", UsageGuard.DEFAULT_OPENAI_TOKENS); }
    public void setOpenAiTokenLimit(int tokens) { sp.edit().putInt("openai_token_limit", UsageGuard.nonNegative(tokens)).apply(); }
    public int elevenCharLimit() { return sp.getInt("eleven_char_limit", UsageGuard.DEFAULT_ELEVEN_CHARS); }
    public void setElevenCharLimit(int chars) { sp.edit().putInt("eleven_char_limit", UsageGuard.nonNegative(chars)).apply(); }

    public long openAiTokensToday(String day) {
        return day.equals(sp.getString("openai_token_day", "")) ? sp.getLong("openai_tokens", 0L) : 0L;
    }

    public void addOpenAiTokens(String day, long tokens) {
        if (tokens <= 0) return;
        synchronized (COST_LOCK) {
            boolean same = day.equals(sp.getString("openai_token_day", ""));
            long sum = (same ? sp.getLong("openai_tokens", 0L) : 0L) + tokens;
            sp.edit().putString("openai_token_day", day).putLong("openai_tokens", sum).apply();
        }
    }

    public boolean openAiOverTokenLimit(String day) {
        return UsageGuard.over(openAiTokensToday(day), openAiTokenLimit());
    }

    public int elevenCharsToday(String day) {
        return day.equals(sp.getString("eleven_char_day", "")) ? sp.getInt("eleven_chars", 0) : 0;
    }

    public void addElevenChars(String day, int chars) {
        if (chars <= 0) return;
        synchronized (COST_LOCK) {
            boolean same = day.equals(sp.getString("eleven_char_day", ""));
            int sum = (same ? sp.getInt("eleven_chars", 0) : 0) + chars;
            sp.edit().putString("eleven_char_day", day).putInt("eleven_chars", sum).apply();
        }
    }

    public boolean elevenOverCharLimit(String day) {
        return UsageGuard.over(elevenCharsToday(day), elevenCharLimit());
    }

    public String rawElevenVoice() {
        return sp.getString("eleven_voice", "").trim();
    }

    public void setElevenVoice(String value) {
        sp.edit().putString("eleven_voice", value == null ? "" : value.trim()).apply();
    }

    /** Ort der automatischen Sicherungsdatei (vom Nutzer gewählt); leer = keine Sicherung. */
    public String backupUri() {
        return sp.getString("backup_uri", "");
    }

    public void setBackupUri(String value) {
        sp.edit().putString("backup_uri", value == null ? "" : value).apply();
    }

    // ------------------------------------------------------------ Kosten (Tagessumme aller Claude-Anfragen)

    private static final Object COST_LOCK = new Object();

    /** Zählt eine Anfrage zur Tagessumme; ein neuer Tag beginnt bei null. Aus jedem Thread aufrufbar. */
    public void addCost(String day, Costs.Kind kind, double usd) {
        synchronized (COST_LOCK) {
            boolean sameDay = day.equals(sp.getString("cost_day", ""));
            SharedPreferences.Editor e = sp.edit();
            // Neuer Tag: alle Posten auf null, nicht nur die Summe.
            if (!sameDay) for (Costs.Kind k : Costs.Kind.values()) e.remove(costKey(k));
            double sum = costToday(day) + usd;
            String k = costKey(kind);
            double part = (sameDay ? sp.getFloat(k, 0f) : 0) + usd;
            e.putString("cost_day", day).putFloat("cost_usd", (float) sum).putFloat(k, (float) part).apply();
        }
    }

    private static String costKey(Costs.Kind kind) {
        return "cost_usd_" + kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Ausgaben heute in US-Dollar (Fragen, ungefragte Ansagen, Phasen-Wächter, Meta-Recherche). */
    public double costToday(String day) {
        return day.equals(sp.getString("cost_day", "")) ? sp.getFloat("cost_usd", 0f) : 0;
    }

    /** Ausgaben heute je {@link Costs.Kind}, in derselben Reihenfolge. */
    public double[] costTodayByKind(String day) {
        Costs.Kind[] kinds = Costs.Kind.values();
        double[] out = new double[kinds.length];
        if (!day.equals(sp.getString("cost_day", ""))) return out;
        for (int i = 0; i < kinds.length; i++) out[i] = sp.getFloat(costKey(kinds[i]), 0f);
        return out;
    }

    /** Tagesgrenze in US-Cent; 0 = keine. Standard 5 Dollar – ein normaler Tag lag bei 0,5–1 Dollar. */
    public static final int DEFAULT_COST_LIMIT_CENTS = 500;

    /**
     * Schreibt die empfohlenen Werte. Schlüssel, Gedächtnis und Wünsche bleiben.
     * Nur für den Knopf „Auf empfohlene Werte zurücksetzen“.
     */
    public void applyRecommended() {
        sp.edit()
                .putBoolean("openai_selected", true)
                .putString("voice_system", SpeechRoute.ELEVEN)
                .putString("eleven_voice", "")
                .putString("eleven_model", "")
                .putFloat("eleven_speed", ElevenVoice.SPEED)
                .putFloat("eleven_stability", ElevenVoice.STABILITY)
                .putFloat("eleven_similarity", ElevenVoice.SIMILARITY)
                .putFloat("eleven_style", ElevenVoice.STYLE)
                .putBoolean("eleven_boost", ElevenVoice.SPEAKER_BOOST)
                .putFloat("rate_v2", DEFAULT_RATE)
                .putFloat("pitch_v2", DEFAULT_PITCH)
                .putBoolean("always_listen", true)
                .putInt("pause_ms_v2", DEFAULT_PAUSE_MS)
                .putInt("wake_sensitivity", DEFAULT_SENSITIVITY)
                .putBoolean("barge_in", true)
                .putInt("barge_in_sensitivity", SpeechGate.DEFAULT_LEVEL)
                .putBoolean("echo_call_mode", true)
                .putBoolean("earcon", true)
                .putInt("cost_limit_cents", DEFAULT_COST_LIMIT_CENTS)
                .putInt("openai_token_limit", UsageGuard.DEFAULT_OPENAI_TOKENS)
                .putInt("eleven_char_limit", UsageGuard.DEFAULT_ELEVEN_CHARS)
                .putBoolean("subtitles", true)
                .putBoolean("subtitles_top", true)
                .putBoolean("subtitles_game", false)
                .putBoolean("floating_j", false)
                .putBoolean("game_auto", true)
                .putBoolean("proactive_coach", true)
                .putBoolean("game_think_deep", false)
                .putBoolean("agent_enabled", false)
                .apply();
    }

    public int checklistSeen() { return sp.getInt("checklist_seen", 0); }

    public void checklistSeen(int version) { sp.edit().putInt("checklist_seen", version).apply(); }

    public int costLimitCents() {
        return sp.getInt("cost_limit_cents", DEFAULT_COST_LIMIT_CENTS);
    }

    public void setCostLimitCents(int value) {
        sp.edit().putInt("cost_limit_cents", Math.max(0, value)).apply();
    }

    public boolean overCostLimit(String day) {
        return Costs.overLimit(costToday(day), costLimitCents());
    }

    boolean autoInstallUpdates() { return sp.getBoolean("auto_install_updates", false); }

    void setAutoInstallUpdates(boolean value) {
        sp.edit().putBoolean("auto_install_updates", value).apply();
    }

    int lastAutoInstallBuild() { return sp.getInt("last_auto_install_build", 0); }

    void noteAutoInstallBuild(int build) {
        sp.edit().putInt("last_auto_install_build", build).apply();
    }

    /** Build, den Art mit „Später“ zurückgestellt hat. Die nächste höhere Fassung wird wieder angeboten. */
    public int skippedUpdateBuild() {
        return sp.getInt("update_later_build", 0);
    }

    public void setSkippedUpdateBuild(int build) {
        sp.edit().putInt("update_later_build", Math.max(0, build)).apply();
    }

    /** Tag, an dem Jarvis die Tagesgrenze schon angesagt hat (nur einmal pro Tag). */
    public String costLimitNoticeDay() {
        return sp.getString("cost_limit_notice_day", "");
    }

    public void setCostLimitNoticeDay(String day) {
        sp.edit().putString("cost_limit_notice_day", day).apply();
    }

    // ------------------------------------------------------------ TFT-Meta aus dem Internet (täglich)

    public String metaText() {
        return sp.getString("meta_text", "");
    }

    /** Datum der letzten Meta-Recherche (yyyy-MM-dd); leer = noch nie. */
    public String metaDate() {
        return sp.getString("meta_date", "");
    }

    public void setMeta(String text, String date) {
        sp.edit().putString("meta_text", text == null ? "" : text).putString("meta_date", date == null ? "" : date).apply();
    }

    public boolean tftMode() {
        return sp.getBoolean("tft_mode", false);
    }

    public void setTftMode(boolean value) {
        sp.edit().putBoolean("tft_mode", value).apply();
    }

    // ------------------------------------------------------------ Zuhören (Wunsch #39/#47: einfach losreden)

    /**
     * Immer zuhören: Solange Jarvis läuft und der Bildschirm an ist, hört er durchgehend zu – ohne Wachwort und ohne
     * Antippen. Standard an (Arts Wunsch #47, „Wachwort entfernen“).
     */
    public boolean alwaysListen() {
        return sp.getBoolean("always_listen", true);
    }

    public void setAlwaysListen(boolean value) {
        sp.edit().putBoolean("always_listen", value).apply();
    }

    /** 1 = reagiert nur auf sehr deutliches „Jarvis“, 10 = reagiert auf fast alles (gilt fürs Unterbrechen). */
    public static final int DEFAULT_SENSITIVITY = 5;

    public int sensitivity() {
        return clamp(sp.getInt("wake_sensitivity", DEFAULT_SENSITIVITY), 1, 10);
    }

    public void setSensitivity(int value) {
        sp.edit().putInt("wake_sensitivity", clamp(value, 1, 10)).apply();
    }

    /** Erkennungsschwelle: Stufe 5 = 0,5 (Standard von openWakeWord), Stufe 10 = 0,1, Stufe 1 = 0,82. */
    public static float thresholdFor(int sensitivity) {
        return 0.9f - clamp(sensitivity, 1, 10) * 0.08f;
    }

    /** Kurzer Ton, sobald Jarvis zuhört – wichtig, wenn nichts auf dem Bildschirm erscheint. */
    public boolean earcon() {
        return sp.getBoolean("earcon", true);
    }

    public void setEarcon(boolean value) {
        sp.edit().putBoolean("earcon", value).apply();
    }

    // ------------------------------------------------------------ Anzeige

    /** Schwebendes J über anderen Apps. Standard: aus. Im Spielmodus immer ausgeblendet. */
    public boolean floatingJ() {
        return sp.getBoolean("floating_j", false);
    }

    public void setFloatingJ(boolean value) {
        sp.edit().putBoolean("floating_j", value).apply();
    }

    public int bubbleX(int fallback) {
        return sp.getInt("bubble_x", fallback);
    }

    public int bubbleY(int fallback) {
        return sp.getInt("bubble_y", fallback);
    }

    public void setBubblePosition(int x, int y) {
        sp.edit().putInt("bubble_x", x).putInt("bubble_y", y).apply();
    }

    /** Untertitel am Bildschirmrand im Alltag (nicht anklickbar, verschwinden von selbst). */
    public boolean subtitles() {
        return sp.getBoolean("subtitles", true);
    }

    public void setSubtitles(boolean value) {
        sp.edit().putBoolean("subtitles", value).apply();
    }

    /** Untertitel auch im Spielmodus – Standard aus, dort antwortet Jarvis nur per Sprache. */
    public boolean subtitlesInGame() {
        return sp.getBoolean("subtitles_game", false);
    }

    public void setSubtitlesInGame(boolean value) {
        sp.edit().putBoolean("subtitles_game", value).apply();
    }

    /** Untertitel oben (Standard) oder unten am Bildschirmrand. */
    public boolean subtitlesTop() {
        return sp.getBoolean("subtitles_top", true);
    }

    public void setSubtitlesTop(boolean value) {
        sp.edit().putBoolean("subtitles_top", value).apply();
    }

    // ---------------------------------------------------------------- Dazwischenreden

    /** Im Dauergespräch unterbricht Arts Stimme Jarvis sofort (Standard an). */
    /** Früher Pocket TTS. Immer aus: gespeichertes pocket_voice wird beim Anlegen auf false gesetzt. */
    public boolean pocketVoice() {
        return false;
    }

    public void setPocketVoice(boolean value) {
        sp.edit().putBoolean("pocket_voice", false).apply();
    }

    public boolean bargeIn() {
        return sp.getBoolean("barge_in", true);
    }

    public void setBargeIn(boolean value) {
        sp.edit().putBoolean("barge_in", value).apply();
    }

    /**
     * Im Dauergespräch wie bei einem Videoanruf abspielen (Telefonmodus über den Lautsprecher), damit die
     * Echo-Unterdrückung des Handys Jarvis' Stimme herausfiltert. Standard an.
     */
    public boolean echoCallMode() {
        return sp.getBoolean("echo_call_mode", true);
    }

    public void setEchoCallMode(boolean value) {
        sp.edit().putBoolean("echo_call_mode", value).apply();
    }

    /** Wie leicht Arts Stimme Jarvis unterbricht: 1 = schwer, 10 = sehr leicht (Wunsch #25). */
    public int bargeInSensitivity() {
        return clamp(sp.getInt("barge_in_sensitivity", SpeechGate.DEFAULT_LEVEL), 1, 10);
    }

    public void setBargeInSensitivity(int value) {
        sp.edit().putInt("barge_in_sensitivity", clamp(value, 1, 10)).apply();
    }

    // ---------------------------------------------------------------- Spielerkennung

    /** TFT im Vordergrund → Spielmodus an und ohne Wachwort zuhören. Braucht den Nutzungsdatenzugriff. */
    public boolean gameAuto() {
        return sp.getBoolean("game_auto", true);
    }

    public void setGameAuto(boolean value) {
        sp.edit().putBoolean("game_auto", value).apply();
    }

    /** Spielmodus: zu Beginn jeder Planungsphase von selbst ansagen (Wunsch #41/#42). Standard an. */
    public boolean proactiveCoach() {
        return sp.getBoolean("proactive_coach", true);
    }

    public void setProactiveCoach(boolean value) {
        sp.edit().putBoolean("proactive_coach", value).apply();
    }

    /** Spielmodus: gründlicher nachdenken (langsamer). Standard aus – Tempo zuerst (Wunsch #23). */
    public boolean gameThinkDeep() {
        return sp.getBoolean("game_think_deep", false);
    }

    public void setGameThinkDeep(boolean value) {
        sp.edit().putBoolean("game_think_deep", value).apply();
    }

    // ---------------------------------------------------------------- Wünsche an die Entwicklung

    /** GitHub-Schlüssel (fine-grained, nur sroroxd/Jarvis, „Issues: Read and write“). */
    public String githubToken() {
        return secrets.read("github_token").trim();
    }

    public void setGithubToken(String value) {
        secrets.write("github_token", Text.cleanKey(value));
    }

    public String githubTokenPreview() {
        return Text.keyPreview(githubToken());
    }

    /** Notierte Wünsche, Format siehe {@link Wishes}. */
    public String wishes() {
        return sp.getString("wishes", "");
    }

    public void setWishes(String value) {
        sp.edit().putString("wishes", value == null ? "" : value).apply();
    }

    // ---------------------------------------------------------------- Agent-Rückgrat

    /** Standard-Port des Agenten in Termux (siehe {@code agent/jarvis-agent.mjs}). */
    public static final int DEFAULT_AGENT_PORT = 8777;

    /**
     * Aufträge an den Agenten in Termux weitergeben. Aus, solange Art den Agenten
     * nicht eingerichtet hat – sonst liefe jeder Auftrag in einen Verbindungsfehler.
     */
    public boolean agentEnabled() {
        return sp.getBoolean("agent_enabled", false);
    }

    public void setAgentEnabled(boolean value) {
        sp.edit().putBoolean("agent_enabled", value).apply();
    }

    public int agentPort() {
        return clamp(sp.getInt("agent_port", DEFAULT_AGENT_PORT), 1024, 65535);
    }

    /** Token des Agenten – steht auf dem Handy in {@code ~/.jarvis-agent/token}. */
    public String agentToken() {
        return secrets.read("agent_token").trim();
    }

    public void setAgentToken(String value) {
        secrets.write("agent_token", value == null ? "" : value.trim());
    }

    /** Vorschau fürs Anzeigen, ohne das ganze Token zu zeigen. */
    public String agentTokenPreview() {
        return Text.keyPreview(agentToken());
    }

    /** Der Agent ist nur nutzbar, wenn er eingeschaltet ist und ein Token vorliegt. */
    public boolean agentReady() {
        return agentEnabled() && !agentToken().isEmpty();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
