package de.art.jarvis;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Prüft einen API-Schlüssel mit einem GET, der nichts erzeugt und nichts kostet.
 * Der Schlüssel steht nur im Kopf der Anfrage und taucht in der Rückmeldung nicht auf.
 */
final class KeyProbe {
    static final String OPENAI_MODELS = "https://api.openai.com/v1/models";
    static final String ELEVEN_USER = "https://api.elevenlabs.io/v1/user";

    static final class Outcome {
        final boolean ok;
        final String message;

        Outcome(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private KeyProbe() {}

    /** GET ohne Rumpf. Wirft bei Netzfehlern, nie bei einem HTTP-Status. */
    static Outcome get(String url, String header, String value) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            if (header != null && value != null && !value.isEmpty()) {
                connection.setRequestProperty(header, value);
            }
            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) return new Outcome(true, "Schlüssel gilt.");
            if (code == 401 || code == 403) return new Outcome(false, "Schlüssel wurde abgelehnt.");
            return new Outcome(false, "Prüfung fehlgeschlagen (" + code + ").");
        } finally {
            connection.disconnect();
        }
    }
}
