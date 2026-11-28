package de.art.jarvis;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Premium-Stimme über ElevenLabs. Optional: Ohne Schlüssel – oder wenn ElevenLabs streikt –
 * spricht Jarvis mit der Stimme des Handys weiter.
 */
final class ElevenTts {
    /** Standardprofil „Gabor – original“. */
    static final String DEFAULT_VOICE = ElevenVoice.VOICE_ID;
    static final String MODEL = ElevenVoice.MODEL;

    interface Listener {
        void onStart();
        void onDone();
        void onError(String message);
    }

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    /** Im Telefonmodus (Dauergespräch) als Sprachkommunikation abspielen, damit die Echo-Unterdrückung greift. */
    private int usage = AudioAttributes.USAGE_ASSISTANT;
    private int generation;
    private final ArrayDeque<Pending> queue = new ArrayDeque<>();
    private boolean busy;
    /** Welcher Sprechvorgang den Slot belegt. Ein abgebrochener Vorgang gibt ihn nur selbst frei. */
    private int ownerGen = -1;

    private static final class Pending {
        final int gen;
        final String apiKey;
        final ElevenVoice.Profile profile;
        final String text;
        final Listener listener;

        Pending(int gen, String apiKey, ElevenVoice.Profile profile, String text, Listener listener) {
            this.gen = gen;
            this.apiKey = apiKey;
            this.profile = profile;
            this.text = text;
            this.listener = listener;
        }
    }

    ElevenTts(Context context) {
        this.context = context.getApplicationContext();
    }

    /** Eine Ansage: bricht laufende Wiedergabe ab. */
    void speak(String apiKey, ElevenVoice.Profile profile, String text, Listener listener) {
        stop();
        enqueue(apiKey, profile, text, listener);
    }

    /** Hängt einen Satz an, ohne den vorigen abzubrechen. */
    void enqueue(String apiKey, ElevenVoice.Profile profile, String text, Listener listener) {
        synchronized (queue) {
            queue.add(new Pending(generation, apiKey, profile == null ? ElevenVoice.gabor() : profile, text, listener));
        }
        pump();
    }

    /** Noch nicht begonnene Sätze, zum Vorlesen mit der lokalen Stimme. */
    List<String> cancelPending() {
        List<String> left = new ArrayList<>();
        synchronized (queue) {
            for (Pending pending : queue) left.add(pending.text);
            queue.clear();
        }
        return left;
    }

    private void pump() {
        final Pending next;
        synchronized (queue) {
            if (busy) return;
            next = queue.poll();
            if (next == null) return;
            busy = true;
            ownerGen = next.gen;
        }
        final int gen = next.gen;
        executor.execute(() -> {
            HttpURLConnection conn = null;
            String error = null;
            File out = null;
            try {
                if (gen != generation) {
                    main.post(() -> releaseSlot(gen));
                    return;
                }
                JSONObject body = ElevenVoice.request(next.text, next.profile);
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn = (HttpURLConnection) new URL("https://api.elevenlabs.io/v1/text-to-speech/" + next.profile.voiceId
                        + "?output_format=mp3_44100_128").openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(payload.length);
                conn.setRequestProperty("content-type", "application/json");
                conn.setRequestProperty("accept", "audio/mpeg");
                conn.setRequestProperty("xi-api-key", next.apiKey);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) error = describeError(code, readText(conn.getErrorStream()));
                else {
                    out = new File(context.getCacheDir(), "jarvis_stimme_" + gen + ".mp3");
                    try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
                    }
                }
            } catch (Exception e) {
                error = "ElevenLabs nicht erreichbar.";
            }
            final String failure = error;
            final File file = out;
            main.post(() -> {
                if (gen != generation) {
                    releaseSlot(gen);
                    return;
                }
                if (failure != null) {
                    releaseSlot(gen);
                    next.listener.onError(failure);
                    return;
                }
                play(file, gen, next.listener);
            });
        });
    }

    private void releaseSlot(int gen) {
        synchronized (queue) {
            if (ownerGen != gen) return;
            busy = false;
            ownerGen = -1;
        }
        pump();
    }

    private void play(File file, int gen, Listener listener) {
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(file.getAbsolutePath());
            mp.setOnCompletionListener(p -> {
                release();
                if (gen != generation) return;
                releaseSlot(gen);
                listener.onDone();
            });
            mp.setOnErrorListener((p, what, extra) -> {
                release();
                if (gen != generation) return true;
                releaseSlot(gen);
                listener.onError("Wiedergabe fehlgeschlagen.");
                return true;
            });
        mp.prepare();
        player = mp;
        mp.start();
        listener.onStart();
        } catch (Exception e) {
            release();
            if (gen == generation) {
                releaseSlot(gen);
                listener.onError("Wiedergabe fehlgeschlagen.");
            }
        }
    }

    void setVoiceCall(boolean on) {
        usage = on ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_ASSISTANT;
    }

    /** Bricht Laden und Wiedergabe ab (z. B. wenn Art aufs J tippt). */
    void stop() {
        int playing = ownerGen;
        boolean hadPlayer = player != null;
        generation++;
        synchronized (queue) {
            queue.clear();
        }
        release();
        // Ein laufender Download gibt den Slot selbst frei. Eine laufende Wiedergabe nicht mehr,
        // weil der Abschluss nach release() nicht zuverlässig kommt.
        if (hadPlayer) releaseSlot(playing);
    }

    private void release() {
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
                // war noch nicht gestartet
            }
            player.release();
            player = null;
        }
    }

    private static String describeError(int code, String body) {
        String lower = body == null ? "" : body.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("quota")) return "ElevenLabs-Kontingent für diesen Monat aufgebraucht.";
        if (code == 401) return "ElevenLabs-Schlüssel wird abgelehnt.";
        if (code == 404 || lower.contains("voice_not_found")) return "ElevenLabs-Stimme nicht gefunden – Stimmen-ID prüfen.";
        if (code == 429) return "ElevenLabs ist gerade ausgelastet.";
        return "ElevenLabs-Fehler " + code + ".";
    }

    private static String readText(InputStream in) {
        if (in == null) return "";
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
