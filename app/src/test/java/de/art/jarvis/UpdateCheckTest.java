package de.art.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

/** Kanal, Version, Prüfsumme und Fehler, ohne Netz. */
public class UpdateCheckTest {
    private static final String SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String TAG = "test-cursor/openai-stimme-unabhaengig-488e";
    private static final String BRANCH = "cursor/openai-stimme-unabhaengig-488e";

    @Test
    public void testAppNameTraegtBuild() {
        assertEquals(245, UpdateCheck.buildNumber("Jarvis Test (Zweig sammeltest, Build 245)", "test-sammeltest"));
    }

    @Test
    public void normaleAppAusDemTag() {
        assertEquals(32, UpdateCheck.buildNumber("Jarvis 1.0.32", "v1.0.32"));
    }

    @Test
    public void alteTestReleasesOhneBuildGebenNull() {
        assertEquals(0, UpdateCheck.buildNumber("Jarvis Test (Zweig sammeltest)", "test-sammeltest"));
        assertEquals(0, UpdateCheck.buildNumber(null, null));
    }

    @Test
    public void kanalZeigtNurAufDenEigenenZweig() {
        assertEquals("", UpdateCheck.channelTag(false, "main"));
        assertEquals(TAG, UpdateCheck.channelTag(true, BRANCH));
        assertEquals("", UpdateCheck.channelTag(true, ""));
        assertTrue(UpdateCheck.releaseUrl(false, "").endsWith("/releases/latest"));
        assertTrue(UpdateCheck.releaseUrl(true, BRANCH).contains("test-cursor%2Fopenai-stimme-unabhaengig-488e"));
        assertNull(UpdateCheck.releaseUrl(true, ""));
        assertEquals("JarvisTest.apk", UpdateCheck.assetName(true));
        assertEquals("Jarvis.apk", UpdateCheck.assetName(false));
    }

    @Test
    public void eigenerKanalIgnoriertHoehereBuildsAndererZweige() throws Exception {
        UpdateCheck.Status other = UpdateCheck.interpret(200, release("test-anderer", 300, "JarvisTest.apk", SHA),
                true, BRANCH, 195, false);
        assertNull(other.update);
        UpdateCheck.Status own = UpdateCheck.interpret(200, release(TAG, 196, "JarvisTest.apk", SHA),
                true, BRANCH, 195, false);
        assertEquals(196, own.update.build);
        assertEquals(SHA, own.update.sha256);
        assertTrue(own.update.notes.contains("Hinweis"));
    }

    @Test
    public void falscheApkUndAeltereFassungWerdenAbgelehnt() throws Exception {
        UpdateCheck.Status wrongFile = UpdateCheck.interpret(200, release(TAG, 196, "Jarvis.apk", SHA),
                true, BRANCH, 195, true);
        assertNull(wrongFile.update);
        assertTrue(wrongFile.notice.contains("keine passende APK"));
        UpdateCheck.Status older = UpdateCheck.interpret(200, release(TAG, 195, "JarvisTest.apk", SHA),
                true, BRANCH, 195, true);
        assertNull(older.update);
        assertTrue(older.notice.contains("schon Build 195"));
        UpdateCheck.Status silent = UpdateCheck.interpret(200, release(TAG, 195, "JarvisTest.apk", SHA),
                true, BRANCH, 195, false);
        assertEquals("", silent.notice);
    }

    @Test
    public void pruefsummeUndAdresse() {
        assertTrue(UpdateCheck.sameSha256("AA", "aa") == false);
        assertTrue(UpdateCheck.sameSha256("sha256:" + SHA, SHA.toUpperCase()));
        assertFalse(UpdateCheck.sameSha256(SHA, SHA.substring(1) + "b"));
        assertFalse(UpdateCheck.sameSha256("", SHA));
        assertTrue(UpdateCheck.allowedDownloadHost(
                "https://github.com/sroroxd/Jarvis/releases/download/test-x/JarvisTest.apk"));
        assertTrue(UpdateCheck.allowedDownloadHost("https://objects.githubusercontent.com/github-production-release-asset/1"));
        assertTrue(UpdateCheck.allowedDownloadHost("https://release-assets.githubusercontent.com/github-production-release-asset/1"));
        assertFalse(UpdateCheck.allowedDownloadHost("https://api.github.com/repos/sroroxd/Jarvis/releases/assets/1"));
        assertFalse(UpdateCheck.allowedDownloadHost("http://objects.githubusercontent.com/a"));
        assertFalse(UpdateCheck.allowedDownloadHost("https://evil.example/JarvisTest.apk"));
    }

    @Test
    public void abfragegrenzeUndFehlerBleibenLesbar() {
        assertTrue(UpdateCheck.rateLimited(429, ""));
        assertTrue(UpdateCheck.rateLimited(403, "{\"message\":\"API rate limit exceeded\"}"));
        assertFalse(UpdateCheck.rateLimited(403, "{\"message\":\"Resource not accessible\"}"));
        UpdateCheck.Status limit = UpdateCheck.interpret(403, "{\"message\":\"API rate limit exceeded\"}",
                true, BRANCH, 195, false);
        assertNull(limit.update);
        assertTrue(limit.notice.contains("Abfragegrenze"));
        UpdateCheck.Status missing = UpdateCheck.interpret(200, release(TAG, 196, "JarvisTest.apk", ""),
                true, BRANCH, 195, false);
        assertNull(missing.update);
        assertTrue(missing.notice.contains("SHA-256"));
        UpdateCheck.Status broken = UpdateCheck.interpret(500, "", true, BRANCH, 195, true);
        assertTrue(broken.notice.contains("fehlgeschlagen"));
        assertEquals("", UpdateCheck.interpret(500, "", true, BRANCH, 195, false).notice);
    }

    @Test
    public void neuerVersuchNurBeiStoerungen() {
        assertTrue(UpdateCheck.retryable(504));
        assertTrue(UpdateCheck.retryable(502));
        assertTrue(UpdateCheck.retryable(429));
        assertTrue(UpdateCheck.retryable(403));
        assertFalse(UpdateCheck.retryable(404));
        assertFalse(UpdateCheck.retryable(200));
    }

    private static String release(String tag, int build, String apk, String sha) {
        try {
            JSONObject asset = new JSONObject()
                    .put("name", apk)
                    .put("browser_download_url", "https://github.com/sroroxd/Jarvis/releases/download/" + tag + "/" + apk);
            if (!sha.isEmpty()) asset.put("digest", "sha256:" + sha);
            return new JSONObject()
                    .put("tag_name", tag)
                    .put("name", "Jarvis Test (Zweig x, Build " + build + ")")
                    .put("body", "Hinweis zur Fassung.")
                    .put("assets", new org.json.JSONArray().put(asset))
                    .toString();
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }
}
