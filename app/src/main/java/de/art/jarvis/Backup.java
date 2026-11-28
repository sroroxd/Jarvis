package de.art.jarvis;

import android.content.Context;
import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Sicherungsdatei für Gedächtnis und Einstellungen. Liegt an einem Ort, den Art selbst wählt
 * (z. B. „Downloads“), und übersteht damit auch eine Deinstallation.
 * Zugangsdaten werden nie exportiert. Alte Sicherungen mit Schlüsseln können weiterhin importiert werden;
 * ihre Schlüssel werden dabei geschützt gespeichert. Gedächtnis und Wünsche können private Inhalte enthalten.
 */
final class Backup {
    /** Die Test-App sichert in eine eigene Datei, damit sie die Sicherung der normalen App nie überschreibt. */
    static final String FILE_NAME = BuildConfig.TEST_APP ? "jarvis-test-sicherung.json" : "jarvis-sicherung.json";

    private Backup() {}

    static String toJson(Prefs p) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("format", 1);
        o.put("gespeichert", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.GERMANY).format(new Date()));
        o.put("memory", p.memory());
        o.put("model", p.rawModel());
        o.put("openaiSelected", p.openAiSelected());
        o.put("tft", p.tftMode());
        o.put("engine", p.engine());
        o.put("voice", p.voiceName());
        o.put("rate", (double) p.rate());
        o.put("pitch", (double) p.pitch());
        o.put("pause", p.pauseMs());
        o.put("elevenVoice", p.rawElevenVoice());
        o.put("voiceSystem", p.voiceSystem());
        o.put("elevenModel", p.rawElevenModel());
        o.put("costLimitCents", p.costLimitCents());
        o.put("elevenSpeed", (double) p.elevenSpeed());
        o.put("elevenStability", (double) p.elevenStability());
        o.put("elevenSimilarity", (double) p.elevenSimilarity());
        o.put("elevenStyle", (double) p.elevenStyle());
        o.put("elevenBoost", p.elevenSpeakerBoost());
        o.put("openAiTokenLimit", p.openAiTokenLimit());
        o.put("elevenCharLimit", p.elevenCharLimit());
        o.put("agent", p.agentEnabled());
        o.put("wishes", p.wishes());
        o.put("alwaysListen", p.alwaysListen());
        o.put("sensitivity", p.sensitivity());
        o.put("earcon", p.earcon());
        o.put("bargeIn", p.bargeIn());
        o.put("bargeInSensitivity", p.bargeInSensitivity());
        o.put("gameAuto", p.gameAuto());
        o.put("echoCallMode", p.echoCallMode());
        o.put("gameThinkDeep", p.gameThinkDeep());
        o.put("proactiveCoach", p.proactiveCoach());
        o.put("floatingJ", p.floatingJ());
        o.put("subtitles", p.subtitles());
        o.put("subtitlesGame", p.subtitlesInGame());
        o.put("subtitlesTop", p.subtitlesTop());
        return o.toString(2);
    }

    /** Übernimmt eine Sicherung. Gibt die Zahl der wiederhergestellten Gedächtniseinträge zurück. */
    static int apply(Prefs p, String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        p.setMemory(o.optString("memory", ""));
        p.setModel(o.optString("model", ""));
        if (o.has("openaiSelected")) p.setOpenAiSelected(o.optBoolean("openaiSelected", false));
        p.setTftMode(o.optBoolean("tft", false));
        p.setEngine(o.optString("engine", ""));
        p.setVoiceName(o.optString("voice", ""));
        p.setRate((float) o.optDouble("rate", Prefs.DEFAULT_RATE));
        p.setPitch((float) o.optDouble("pitch", Prefs.DEFAULT_PITCH));
        p.setPauseMs(o.optInt("pause", Prefs.DEFAULT_PAUSE_MS));
        p.setElevenVoice(o.optString("elevenVoice", ""));
        if (o.has("voiceSystem")) p.setVoiceSystem(o.optString("voiceSystem", SpeechRoute.LOCAL));
        if (o.has("elevenModel")) p.setElevenModel(o.optString("elevenModel", ""));
        if (o.has("costLimitCents")) p.setCostLimitCents(o.optInt("costLimitCents", Prefs.DEFAULT_COST_LIMIT_CENTS));
        if (o.has("elevenSpeed")) p.setElevenSpeed((float) o.optDouble("elevenSpeed", ElevenVoice.SPEED));
        if (o.has("elevenStability")) p.setElevenStability((float) o.optDouble("elevenStability", ElevenVoice.STABILITY));
        if (o.has("elevenSimilarity")) p.setElevenSimilarity((float) o.optDouble("elevenSimilarity", ElevenVoice.SIMILARITY));
        if (o.has("elevenStyle")) p.setElevenStyle((float) o.optDouble("elevenStyle", ElevenVoice.STYLE));
        if (o.has("elevenBoost")) p.setElevenSpeakerBoost(o.optBoolean("elevenBoost", ElevenVoice.SPEAKER_BOOST));
        if (o.has("openAiTokenLimit")) p.setOpenAiTokenLimit(o.optInt("openAiTokenLimit", UsageGuard.DEFAULT_OPENAI_TOKENS));
        if (o.has("elevenCharLimit")) p.setElevenCharLimit(o.optInt("elevenCharLimit", UsageGuard.DEFAULT_ELEVEN_CHARS));
        String apiKey = o.optString("apiKey", "");
        if (!apiKey.isEmpty()) {
            p.setApiKey(apiKey);
        }
        String elevenKey = o.optString("elevenKey", "");
        if (!elevenKey.isEmpty()) p.setElevenKey(elevenKey);
        String agentToken = o.optString("agentToken", "");
        if (!agentToken.isEmpty()) p.setAgentToken(agentToken);
        p.setAgentEnabled(o.optBoolean("agent", false));
        String githubToken = o.optString("githubToken", "");
        if (!githubToken.isEmpty()) p.setGithubToken(githubToken);
        if (o.has("wishes")) p.setWishes(o.optString("wishes", ""));
        p.setAlwaysListen(o.optBoolean("alwaysListen", true));
        p.setSensitivity(o.optInt("sensitivity", Prefs.DEFAULT_SENSITIVITY));
        p.setEarcon(o.optBoolean("earcon", true));
        p.setBargeIn(o.optBoolean("bargeIn", true));
        p.setBargeInSensitivity(o.optInt("bargeInSensitivity", SpeechGate.DEFAULT_LEVEL));
        p.setGameAuto(o.optBoolean("gameAuto", false));
        p.setEchoCallMode(o.optBoolean("echoCallMode", true));
        p.setGameThinkDeep(o.optBoolean("gameThinkDeep", false));
        p.setProactiveCoach(o.optBoolean("proactiveCoach", true));
        p.setFloatingJ(o.optBoolean("floatingJ", false));
        p.setSubtitles(o.optBoolean("subtitles", true));
        p.setSubtitlesInGame(o.optBoolean("subtitlesGame", false));
        p.setSubtitlesTop(o.optBoolean("subtitlesTop", true));
        return Memory.load(p.memory()).size();
    }

    static boolean write(Context c, Prefs p, Uri uri) {
        try (OutputStream os = c.getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) return false;
            os.write(toJson(p).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String read(Context c, Uri uri) throws java.io.IOException {
        try (InputStream is = c.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new java.io.IOException("Datei nicht lesbar");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    /** Schreibt still in die eingerichtete Sicherungsdatei – nach jeder Änderung aufgerufen. */
    static void autoSave(Context c, Prefs p) {
        String u = p.backupUri();
        if (!u.isEmpty()) write(c, p, Uri.parse(u));
    }
}
