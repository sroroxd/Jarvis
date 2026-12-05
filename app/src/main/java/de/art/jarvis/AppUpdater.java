package de.art.jarvis;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Spielt eine neue Version direkt ein – ohne Browser und ohne Datei im Download-Ordner.
 *
 * Die APK wird von GitHub gestreamt und sofort in eine Installationssitzung des Systems geschrieben;
 * auf dem Handy entsteht dabei keine Datei, die liegen bleibt. Ab Android 12 darf sich eine App laut
 * Android-Doku ohne Rückfrage selbst aktualisieren, wenn sie {@code UPDATE_PACKAGES_WITHOUT_USER_ACTION}
 * erklärt, die Erlaubnis „Apps installieren“ hat und hoch genug zielt (bei uns targetSdk 35). Verlangt
 * Android trotzdem eine Bestätigung, öffnet {@link UpdateReceiver} den Systemdialog.
 */
final class AppUpdater {
    interface Progress {
        /** Kurzer Statustext für die Anzeige (läuft auf dem Haupt-Thread). */
        void status(String text);

        /** Endgültig fehlgeschlagen – die Anzeige soll einen neuen Versuch anbieten (Haupt-Thread). */
        default void failed(String text) {
            status(text);
        }
    }

    /** Versuche insgesamt. Nur erlaubte HTTPS-Adressen, keine API-Datei. */
    private static final int ATTEMPTS = 4;

    static final String ACTION_RESULT = "de.art.jarvis.UPDATE_RESULT";

    private AppUpdater() {}

    /**
     * @return false, wenn zuerst die Erlaubnis „Apps installieren“ fehlt – dann ist deren
     *         Einstellungsseite geöffnet und Art tippt danach noch einmal auf „Installieren“.
     */
    static boolean install(Activity activity, String apkUrl, String sha256, int build,
                           java.util.function.BooleanSupplier automaticAllowed, Progress progress) {
        if (!UpdateCheck.allowedDownloadHost(apkUrl) || !UpdateCheck.sameSha256(sha256, sha256)) {
            progress.failed("Die Download-Adresse oder die Prüfsumme ist unbrauchbar. Update abgebrochen.");
            return true;
        }
        if (automaticAllowed != null && !automaticAllowed.getAsBoolean()) {
            progress.failed("Auto-Update pausiert. Unter „Updates“ kannst du es manuell starten.");
            return true;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return false;
        }
        Activity app = activity;
        new Thread(() -> {
            String error = runWithRetries(app, apkUrl, sha256, build, automaticAllowed, progress);
            if (error != null) app.runOnUiThread(() -> progress.failed(error));
        }, "Jarvis-Update").start();
        return true;
    }

    /** Ergebnis eines Versuchs: Fehlertext (null = übergeben) und ob ein neuer Versuch lohnt. */
    private static final class Attempt {
        final String error;
        final boolean retry;

        Attempt(String error, boolean retry) {
            this.error = error;
            this.retry = retry;
        }
    }

    /** @return Fehlermeldung oder null, wenn die Installation übergeben wurde. */
    private static String runWithRetries(Activity activity, String url, String sha256, int build,
                                         java.util.function.BooleanSupplier automaticAllowed, Progress progress) {
        String last = null;
        for (int i = 0; i < ATTEMPTS; i++) {
            if (i > 0) {
                final String why = last;
                activity.runOnUiThread(() -> progress.status(why + " – neuer Versuch …"));
                try {
                    Thread.sleep(2000L * i); // 2, 4, 6 s
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return last;
                }
            }
            if (automaticAllowed != null && !automaticAllowed.getAsBoolean()) {
                return "Auto-Update pausiert. Unter „Updates“ kannst du es manuell starten.";
            }
            Attempt a = run(activity, url, sha256, build, automaticAllowed, progress);
            if (a.error == null) return null;
            last = a.error;
            if (!a.retry) return last;
        }
        return last + ". Bitte gleich noch einmal versuchen.";
    }

    private static Attempt run(Activity activity, String apkUrl, String sha256, int build,
                               java.util.function.BooleanSupplier automaticAllowed, Progress progress) {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId = -1;
        boolean committed = false;
        HttpURLConnection conn = null;
        try {
            conn = openAllowed(apkUrl, automaticAllowed);
            int code = conn.getResponseCode();
            if (code != 200) {
                return new Attempt(code >= 500 ? "GitHub antwortet gerade nicht (" + code + ")"
                        : "Download fehlgeschlagen (" + code + ")", UpdateCheck.retryable(code));
            }
            if (!UpdateCheck.allowedDownloadHost(conn.getURL().toString())) {
                return new Attempt("Die Download-Adresse ist nicht erlaubt. Update abgebrochen.", false);
            }
            long total = conn.getContentLengthLong();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            sessionId = installer.createSession(params);
            boolean mismatch = false;
            try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                // Reihenfolge laut Android-Doku: schreiben, fsync, Stream EINMAL schließen, dann commit.
                try (InputStream in = conn.getInputStream();
                     OutputStream out = session.openWrite("jarvis.apk", 0, total)) {
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int lastPercent = -1;
                    long nextPolicyCheck = 0;
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (automaticAllowed != null && done >= nextPolicyCheck) {
                            requireAutomaticAllowed(automaticAllowed);
                            nextPolicyCheck = done + 512 * 1024;
                        }
                        out.write(buf, 0, n);
                        digest.update(buf, 0, n);
                        done += n;
                        int percent = total > 0 ? (int) (done * 100 / total) : -1;
                        if (percent >= 0 && percent / 10 != lastPercent / 10) {
                            lastPercent = percent;
                            final int p = percent;
                            activity.runOnUiThread(() -> progress.status("Build " + build + " wird geladen: " + p + " %"));
                        }
                    }
                    session.fsync(out);
                }
                if (!UpdateCheck.sameSha256(hex(digest.digest()), sha256)) {
                    mismatch = true;
                } else if (automaticAllowed == null || automaticAllowed.getAsBoolean()) {
                    Intent result = new Intent(activity, UpdateReceiver.class).setAction(ACTION_RESULT);
                    PendingIntent pi = PendingIntent.getBroadcast(activity, sessionId, result,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                    activity.runOnUiThread(() -> progress.status("Build " + build + " wird installiert …"));
                    session.commit(pi.getIntentSender());
                    committed = true;
                }
            }
            if (mismatch) {
                abandon(installer, sessionId);
                return new Attempt("Prüfsumme stimmt nicht. Update abgebrochen.", false);
            }
            if (!committed) {
                abandon(installer, sessionId);
                return new Attempt("Auto-Update pausiert. Unter „Updates“ kannst du es manuell starten.", false);
            }
            return new Attempt(null, false);
        } catch (Rejected e) {
            abandon(installer, sessionId);
            return new Attempt(e.getMessage(), false);
        } catch (Exception e) {
            // Eine übergebene Installation nie verwerfen – Android meldet ihr Ergebnis an UpdateReceiver.
            if (committed) return new Attempt(null, false);
            abandon(installer, sessionId);
            // Netz weg, Zeitüberschreitung, abgerissener Download: neuer Versuch mit neuer Sitzung.
            return new Attempt("Update fehlgeschlagen: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    e instanceof java.io.IOException);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void abandon(PackageInstaller installer, int sessionId) {
        if (sessionId == -1) return;
        try {
            installer.abandonSession(sessionId);
        } catch (Exception ignored) {
            // schon weg
        }
    }

    /** Eigene Ausnahme, damit eine verbotene Adresse nicht als Netzfehler erneut versucht wird. */
    private static final class Rejected extends Exception {
        Rejected(String message) {
            super(message);
        }
    }

    private static void requireAutomaticAllowed(java.util.function.BooleanSupplier check) throws Rejected {
        if (check != null && !check.getAsBoolean()) {
            throw new Rejected("Auto-Update pausiert. Unter „Updates“ kannst du es manuell starten.");
        }
    }

    private static HttpURLConnection openAllowed(String start, java.util.function.BooleanSupplier automaticAllowed)
            throws java.io.IOException, Rejected {
        String current = start;
        for (int hop = 0; hop < 5; hop++) {
            requireAutomaticAllowed(automaticAllowed);
            if (!UpdateCheck.allowedDownloadHost(current)) {
                throw new Rejected("Die Download-Adresse ist nicht erlaubt. Update abgebrochen.");
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("user-agent", "Jarvis-App");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new java.io.IOException("Weiterleitung ohne Ziel");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new java.io.IOException("Zu viele Weiterleitungen");
    }

    private static String hex(byte[] raw) {
        StringBuilder out = new StringBuilder(raw.length * 2);
        for (byte value : raw) out.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }
}
