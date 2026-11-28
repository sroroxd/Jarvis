package de.art.jarvis;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prüft, ob auf GitHub eine neuere Fassung des eigenen Kanals liegt.
 * Produktiv-App: neuestes stabiles Release. Test- und OpenAI-App: nur das Release
 * des eigenen Zweigs ({@code test-<Zweig>}), nie eine APK eines anderen Pakets.
 */
final class UpdateCheck {
    private static final String API = "https://api.github.com/repos/sroroxd/Jarvis/releases/";
    private static final Pattern BUILD_IN_NAME = Pattern.compile("\\bBuild\\s+(\\d+)\\b");
    private static final Pattern BUILD_IN_TAG = Pattern.compile("^v1\\.0\\.(\\d+)$");

    static final class Result {
        final int build;
        final String url;
        final String apiUrl;
        /** SHA-256 der APK, klein, ohne Präfix. Leer, wenn GitHub keine Prüfsumme geliefert hat. */
        final String sha256;
        final String notes;

        Result(int build, String url) {
            this(build, url, "", "", "");
        }

        Result(int build, String url, String apiUrl) {
            this(build, url, apiUrl, "", "");
        }

        Result(int build, String url, String apiUrl, String sha256, String notes) {
            this.build = build;
            this.url = url;
            this.apiUrl = apiUrl == null ? "" : apiUrl;
            this.sha256 = sha256 == null ? "" : sha256.toLowerCase(Locale.ROOT).replace("sha256:", "");
            this.notes = notes == null ? "" : notes;
        }
    }

    /** Ergebnis einer Suche: entweder ein Update, ein Hinweis, oder beides leer. */
    static final class Status {
        final Result update;
        final String notice;

        private Status(Result update, String notice) {
            this.update = update;
            this.notice = notice == null ? "" : notice;
        }

        static Status none() {
            return new Status(null, "");
        }

        static Status notice(String text) {
            return new Status(null, text);
        }

        static Status update(Result result) {
            return new Status(result, "");
        }
    }

    private UpdateCheck() {}

    static int buildNumber(String name, String tag) {
        if (name != null) {
            Matcher m = BUILD_IN_NAME.matcher(name);
            if (m.find()) return parse(m.group(1));
        }
        if (tag != null) {
            Matcher m = BUILD_IN_TAG.matcher(tag.trim());
            if (m.find()) return parse(m.group(1));
        }
        return 0;
    }

    /** Tag des eigenen Kanals. Leer bei der Produktiv-App (die nimmt „latest“). */
    static String channelTag(boolean testApp, String branch) {
        if (!testApp) return "";
        if (branch == null || branch.trim().isEmpty()) return "";
        return "test-" + branch.trim();
    }

    static String assetName(boolean testApp) {
        return testApp ? "JarvisTest.apk" : "Jarvis.apk";
    }

    static String releaseUrl(boolean testApp, String branch) {
        if (!testApp) return API + "latest";
        String tag = channelTag(testApp, branch);
        if (tag.isEmpty()) return null;
        return API + "tags/" + URLEncoder.encode(tag, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Nur diese Hosts dürfen die APK ausliefern. Die API selbst ist kein Download. */
    static boolean allowedDownloadHost(String url) {
        if (url == null || url.isEmpty()) return false;
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        return "github.com".equals(host)
                || "objects.githubusercontent.com".equals(host)
                || "release-assets.githubusercontent.com".equals(host);
    }

    static boolean sameSha256(String actual, String expected) {
        String a = normalizeSha(actual);
        String e = normalizeSha(expected);
        return a.length() == 64 && a.equals(e);
    }

    static String normalizeSha(String value) {
        if (value == null) return "";
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.startsWith("sha256:")) v = v.substring("sha256:".length());
        return v.matches("[0-9a-f]{64}") ? v : "";
    }

    /** Lohnt ein neuer Download-Versuch? Nicht bei einer falschen Prüfsumme oder einer verbotenen Adresse. */
    static boolean retryable(int httpCode) {
        return httpCode >= 500 || httpCode == 429 || httpCode == 403;
    }

    static boolean rateLimited(int httpCode, String body) {
        if (httpCode == 429) return true;
        if (httpCode != 403 || body == null) return false;
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("rate limit") || lower.contains("api rate limit");
    }

    /**
     * Wertet eine GitHub-Antwort aus, ohne selbst ins Netz zu gehen.
     * @param manual true: auch „kein Update“ und Fehler werden als Hinweis formuliert.
     */
    static Status interpret(int httpCode, String body, boolean testApp, String branch, int installed, boolean manual) {
        if (rateLimited(httpCode, body)) {
            return Status.notice("GitHub-Abfragegrenze erreicht. Bitte später noch einmal nach Updates suchen.");
        }
        if (httpCode == 404) {
            return manual ? Status.notice("Für diese Fassung liegt noch kein Release.") : Status.none();
        }
        if (httpCode != 200 || body == null || body.isEmpty()) {
            return manual ? Status.notice("Die Suche ist fehlgeschlagen. Bitte später noch einmal.") : Status.none();
        }
        try {
            JSONObject json = new JSONObject(body);
            if (testApp && !channelTag(testApp, branch).equals(json.optString("tag_name", ""))) {
                return manual ? Status.notice("Das Release gehört nicht zu dieser Fassung.") : Status.none();
            }
            Result found = fromRelease(json, assetName(testApp));
            if (found == null) {
                return manual ? Status.notice("Im Release liegt keine passende APK.") : Status.none();
            }
            if (!allowedDownloadHost(found.url)) {
                return Status.notice("Die Download-Adresse ist nicht erlaubt. Update abgebrochen.");
            }
            if (found.sha256.isEmpty()) {
                return Status.notice("Dem Release fehlt die SHA-256-Prüfsumme. Update abgebrochen.");
            }
            if (found.build <= installed) {
                return manual ? Status.notice("Installiert ist schon Build " + installed + ".") : Status.none();
            }
            return Status.update(found);
        } catch (JSONException e) {
            return manual ? Status.notice("Die Antwort von GitHub war unlesbar.") : Status.none();
        }
    }

    static Result fromRelease(JSONObject json) {
        return fromRelease(json, null);
    }

    /** {@code assetName} null: irgendeine APK. Sonst nur genau diese Datei. */
    static Result fromRelease(JSONObject json, String assetName) {
        if (json == null) return null;
        int build = buildNumber(json.optString("name", ""), json.optString("tag_name", ""));
        if (build <= 0) return null;
        JSONObject asset = pickAsset(json.optJSONArray("assets"), assetName);
        String notes = json.optString("body", "");
        if (asset != null) {
            String url = asset.optString("browser_download_url", "");
            String api = asset.optString("url", "");
            if (!url.isEmpty()) {
                return new Result(build, url, api.startsWith(API + "assets/") ? api : "",
                        normalizeSha(asset.optString("digest", "")), notes);
            }
        }
        if (assetName != null) return null;
        String page = json.optString("html_url", "");
        return page.isEmpty() ? null : new Result(build, page, "", "", notes);
    }

    private static JSONObject pickAsset(JSONArray assets, String assetName) {
        if (assets == null) return null;
        JSONObject any = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !asset.optString("name", "").endsWith(".apk")) continue;
            if (assetName == null) return asset;
            if (assetName.equals(asset.optString("name", ""))) return asset;
            if (any == null) any = asset;
        }
        return assetName == null ? any : null;
    }

    static Status fetch(boolean testApp, String branch, int installed, boolean manual) {
        String address = releaseUrl(testApp, branch);
        if (address == null) {
            return manual ? Status.notice("Für diesen lokalen Bau gibt es keinen Update-Kanal.") : Status.none();
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(address).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("accept", "application/vnd.github+json");
            conn.setRequestProperty("user-agent", "Jarvis-App");
            int code = conn.getResponseCode();
            String payload = Io.readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            return interpret(code, payload, testApp, branch, installed, manual);
        } catch (Exception e) {
            return manual ? Status.notice("Die Suche ist fehlgeschlagen. Bitte später noch einmal.") : Status.none();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static int parse(String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
