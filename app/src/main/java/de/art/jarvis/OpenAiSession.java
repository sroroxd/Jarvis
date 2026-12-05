package de.art.jarvis;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ein bewusster Start, höchstens zehn Minuten, keine feste Antwortzahl oder automatische Wiederverbindung. */
final class OpenAiSession implements AutoCloseable {
    interface Frames {
        ScreenGrabber.FreshFrame capture(long requestedAt);
        boolean allowed();
        /** Spielmodus. Zusammen mit der Bildschirmfreigabe erst darf ein Bild in die Frage. */
        boolean game();
    }
    interface Ui {
        void state(JarvisService.State state, String message);
        void answer(String text);
        /** Externe Stimme: erster Satz einer Antwort. */
        void externalBegin();
        void externalSentence(String text);
        /** Rest ist gesprochen oder es kam kein Text. Die Oberfläche geht erst danach wieder auf Zuhören. */
        void externalFinish();
        void stopSpeech();
        boolean overTokenLimit();
        void noteTokens(long input, long output);
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService captures = Executors.newSingleThreadExecutor();
    private final Frames frames;
    private final Ui ui;
    private final RealtimeAudio audio = new RealtimeAudio();
    private final OpenAiRealtimeClient client;
    private final boolean external;
    private final java.util.function.Function<Boolean, String> coachContext;
    private SpeechChunker chunker = new SpeechChunker();
    private boolean externalStarted;
    private boolean closed;
    private boolean ready;
    private int epoch;
    private int turns;
    private long tokens;
    private final StringBuilder transcript = new StringBuilder();
    private final Runnable timeout = () -> stop("OpenAI-Test nach zehn Minuten beendet.");
    private final Runnable answerTimeout = () -> stop("OpenAI hat nicht rechtzeitig geantwortet. Sitzung beendet.");

    OpenAiSession(Frames frames, Ui ui, boolean external,
                  java.util.function.Function<Boolean, String> coachContext) {
        this.frames = frames; this.ui = ui; this.external = external;
        this.coachContext = coachContext;
        client = new OpenAiRealtimeClient(new OpenAiRealtimeClient.Listener() {
            @Override public void ready() { main.post(() -> {
                if (closed) return;
                ready = true;
                main.removeCallbacks(answerTimeout);
                audio.start(client::appendAudio, message -> main.post(() -> stop(message)));
                if (!closed) {
                    client.setVision(sees());
                    ui.state(JarvisService.State.LISTENING, info(sees()
                            ? "OpenAI hört zu. Das Spielbild geht nur mit, solange Spielmodus und Bildschirm an sind."
                            : "OpenAI hört zu."));
                }
            }); }
            @Override public void speechStarted() { main.post(() -> {
                if (closed) return;
                epoch++; main.removeCallbacks(answerTimeout);
                ui.stopSpeech();
                client.interrupt(external ? 0 : audio.interrupt());
                resetUtterance();
                ui.state(JarvisService.State.LISTENING, info("Antwort unterbrochen. OpenAI hört zu."));
            }); }
            @Override public void turnCommitted() { main.post(() -> ask(false)); }
            @Override public void audio(String base64) { main.post(() -> {
                if (closed || external) return;
                try { audio.add(base64); ui.state(JarvisService.State.SPEAKING, info("OpenAI spricht · Losreden unterbricht.")); }
                catch (Exception e) { stop("OpenAI-Audiopuffer überlastet. Sitzung beendet."); }
            }); }
            @Override public void transcript(String text) { main.post(() -> {
                if (closed || text == null || text.isEmpty()) return;
                transcript.append(text);
                if (!external) return;
                for (String sentence : chunker.feed(text)) {
                    if (!externalStarted) { externalStarted = true; ui.externalBegin(); }
                    ui.externalSentence(sentence);
                }
            }); }
            @Override public void usage(long input, long output) { main.post(() -> {
                if (closed) return;
                tokens += input + output;
                ui.noteTokens(input, output);
            }); }
            @Override public void responseDone(long input, long output) { main.post(() -> {
                if (closed) return;
                main.removeCallbacks(answerTimeout);
                if (external) {
                    String rest = chunker.finish();
                    if (!rest.isEmpty()) {
                        if (!externalStarted) { externalStarted = true; ui.externalBegin(); }
                        ui.externalSentence(rest);
                    }
                    if (transcript.length() > 0) ui.answer(transcript.toString());
                    resetUtterance();
                    ui.externalFinish();
                    return;
                }
                if (transcript.length() > 0) ui.answer(transcript.toString());
                transcript.setLength(0);
                audio.whenDrained(() -> main.post(() -> {
                    if (closed) return;
                    ui.state(JarvisService.State.LISTENING, info("OpenAI hört zu."));
                }));
            }); }
            @Override public void error(String message) { main.post(() -> stop(message)); }
        });
    }

    void start(String key) {
        if (ui.overTokenLimit()) { stop("OpenAI-Tageslimit für Tokens erreicht. Das Limit steht in den Einstellungen."); return; }
        ui.state(JarvisService.State.THINKING, "Verbinde OpenAI Realtime · " + RealtimeProtocol.MODEL
                + (external ? " · nur Text, Stimme extern" : " · OpenAI-Stimme"));
        main.postDelayed(timeout, RealtimeProtocol.MAX_SESSION_MS);
        // Auch ein hängender Token-Endpunkt/Handshake darf das Mikrofon nicht unbemerkt offen lassen.
        main.postDelayed(answerTimeout, 30000);
        client.start(key, !external);
    }

    void ask(boolean manual) {
        if (closed) return;
        if (ui.overTokenLimit()) { stop("OpenAI-Tageslimit für Tokens erreicht. Das Limit steht in den Einstellungen."); return; }
        if (!ready) { ui.state(JarvisService.State.THINKING, "OpenAI wird noch verbunden."); return; }
        if (manual) { ui.stopSpeech(); client.interrupt(external ? 0 : audio.interrupt()); }
        int requestEpoch = ++epoch;
        resetUtterance();
        if (!sees()) {
            answerPlain(requestEpoch, 0);
            return;
        }
        ui.state(JarvisService.State.THINKING, info("Prüfe ein frisches, freigegebenes Bild …"));
        captureWhenReady(requestEpoch, 0);
    }

    private boolean sees() {
        return RealtimeProtocol.seesScreen(frames.allowed(), frames.game());
    }

    /** Allgemeine Frage: weder Bild noch Spielhinweis, und die Sitzung bleibt dabei. */
    private void answerPlain(int requestEpoch, int retries) {
        if (closed || requestEpoch != epoch) return;
        if (!client.canRespond()) {
            if (retries >= 50) { stop("OpenAI hat den Abbruch der vorherigen Antwort nicht bestätigt."); return; }
            main.postDelayed(() -> answerPlain(requestEpoch, retries + 1), 100);
            return;
        }
        client.setVision(false);
        if (!client.respondGeneral(coachContext.apply(false))) {
            main.postDelayed(() -> answerPlain(requestEpoch, retries + 1), 100);
            return;
        }
        turns++;
        main.removeCallbacks(answerTimeout); main.postDelayed(answerTimeout, 45000);
        ui.state(JarvisService.State.THINKING, info("OpenAI denkt nach."));
    }

    /** Spielmodus oder Bildschirm haben sich geändert, ohne die Sitzung neu zu starten. */
    void syncVision() {
        if (closed || !ready) return;
        client.setVision(sees());
    }

    private void captureWhenReady(int requestEpoch, int retries) {
        if (closed || requestEpoch != epoch) return;
        if (!client.canRespond()) {
            if (retries >= 50) { stop("OpenAI hat den Abbruch der vorherigen Antwort nicht bestätigt."); return; }
            main.postDelayed(() -> captureWhenReady(requestEpoch, retries + 1), 100);
            return;
        }
        long requestedAt = SystemClock.elapsedRealtime();
        captures.execute(() -> {
            ScreenGrabber.FreshFrame candidate;
            try { candidate = frames.capture(requestedAt); } catch (Exception e) { candidate = null; }
            final ScreenGrabber.FreshFrame frame = candidate;
            main.post(() -> {
                if (closed || requestEpoch != epoch) return;
                if (!sees()) { answerPlain(requestEpoch, 0); return; }
                boolean fresh = frame != null && RealtimeProtocol.fresh(frame.at, requestedAt, SystemClock.elapsedRealtime());
                client.setVision(true);
                if (!client.respond(fresh ? frame.jpeg : null, fresh, coachContext.apply(fresh))) {
                    main.postDelayed(() -> captureWhenReady(requestEpoch, retries + 1), 100);
                    return;
                }
                turns++;
                main.removeCallbacks(answerTimeout); main.postDelayed(answerTimeout, 45000);
                ui.state(JarvisService.State.THINKING, info(fresh ? "Aktuelles Bild an OpenAI gesendet." : "Kein frisches Bild: Nicht sicher erkennbar."));
            });
        });
    }

    private void resetUtterance() {
        transcript.setLength(0);
        chunker = new SpeechChunker();
        externalStarted = false;
    }

    private String info(String message) {
        String voice = external ? "Text an externe Stimme, kein OpenAI-Audio" : "OpenAI-Stimme";
        return message + "\nKostenpflichtig · " + RealtimeProtocol.MODEL + " · " + voice
                + " · Antworten " + turns + " · Tokens " + tokens
                + "\nTageslimit in den Einstellungen. Keine unbeaufsichtigte Bildübertragung oder Ausweichmodelle.";
    }

    void stop(String reason) {
        if (closed) return;
        ui.stopSpeech();
        close(); ui.state(JarvisService.State.IDLE, reason + " Zum Neustart den Kern antippen.");
    }

    boolean isClosed() { return closed; }

    void screenRevoked() {
        if (closed) return;
        epoch++;
        ui.stopSpeech();
        client.interrupt(external ? 0 : audio.interrupt());
        client.setVision(false);
        ui.state(JarvisService.State.LISTENING, info("Bildschirmfreigabe beendet. Ich antworte wieder ohne Blick auf das Display."));
    }

    @Override public void close() {
        if (closed) return;
        closed = true; ready = false; epoch++;
        main.removeCallbacksAndMessages(null);
        client.close(); audio.close(); captures.shutdownNow();
    }
}
