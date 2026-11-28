package de.art.jarvis;

import okhttp3.OkHttpClient;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONObject;
import org.junit.Test;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public class OpenAiRealtimeClientTest {
    static class Events implements OpenAiRealtimeClient.Listener {
        final BlockingQueue<String> received = new LinkedBlockingQueue<>();
        final BlockingQueue<Long> reportedUsage = new LinkedBlockingQueue<>();
        public void ready() { received.add("ready"); }
        public void speechStarted() { received.add("speech"); }
        public void turnCommitted() { received.add("turn"); }
        public void audio(String b) { received.add("audio:" + b); }
        public void transcript(String t) { received.add("text:" + t); }
        public void usage(long in, long out) { reportedUsage.add(in + out); }
        public void responseDone(long in, long out) { received.add("done:" + (in + out)); }
        public void error(String e) { received.add("error:" + e); }
        String next() throws Exception { return received.poll(5, TimeUnit.SECONDS); }
    }

    @Test public void kurzlebigesTokenBildAudioUndUnterbrechenUeberEchtenWebsocket() throws Exception {
        OkHttpClient http = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        Events listener = new Events();
        BlockingQueue<String> sent = new LinkedBlockingQueue<>();
        BlockingQueue<WebSocket> sockets = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("{\"value\":\"ek_local-test\",\"expires_at\":9999999999}"));
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response r) { sockets.add(ws); }
                @Override public void onMessage(WebSocket ws, String text) {
                    sent.add(text);
                    try {
                        if (new JSONObject(text).getString("type").equals("session.update")) ws.send("{\"type\":\"session.updated\"}");
                    } catch (Exception ignored) {}
                }
            }));
            OpenAiRealtimeClient client = new OpenAiRealtimeClient(http, server.url("/client_secrets").toString(),
                    server.url("/realtime").toString().replace("http://", "ws://"), listener);
            try {
                client.start("local-test-only");
                assertEquals("ready", listener.next());
                RecordedRequest tokenRequest = server.takeRequest(5, TimeUnit.SECONDS);
                RecordedRequest socketRequest = server.takeRequest(5, TimeUnit.SECONDS);
                assertEquals("Bearer local-test-only", tokenRequest.getHeader("Authorization"));
                assertEquals("Bearer ek_local-test", socketRequest.getHeader("Authorization"));
                assertFalse(tokenRequest.getBody().readUtf8().contains("local-test-only"));
                assertEquals("session.update", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                client.appendAudio("AAAA");
                assertEquals("input_audio_buffer.append", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                client.respond("jpeg-test", true);
                String image = sent.poll(5, TimeUnit.SECONDS);
                assertTrue(image.contains("input_image"));
                assertTrue(image.contains("data:image/jpeg;base64,jpeg-test"));
                assertFalse(image.contains("local-test-only"));
                assertEquals("response.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                WebSocket ws = sockets.poll(5, TimeUnit.SECONDS);
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"r1\"}}");
                ws.send("{\"type\":\"response.output_audio.delta\",\"response_id\":\"r1\",\"item_id\":\"a1\",\"content_index\":0,\"delta\":\"AAAA\"}");
                ws.send("{\"type\":\"response.output_audio_transcript.delta\",\"response_id\":\"r1\",\"delta\":\"Nicht sicher erkennbar.\"}");
                assertEquals("audio:AAAA", listener.next());
                assertEquals("text:Nicht sicher erkennbar.", listener.next());
                client.interrupt(120);
                assertFalse("Keine neue Antwort vor der Abbruchbestätigung", client.canRespond());
                assertEquals("response.cancel", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                JSONObject truncate = new JSONObject(sent.poll(5, TimeUnit.SECONDS));
                assertEquals("conversation.item.truncate", truncate.getString("type"));
                assertEquals(120, truncate.getInt("audio_end_ms"));
                ws.send("{\"type\":\"response.output_audio.delta\",\"response_id\":\"r1\",\"delta\":\"obsolete\"}");
                ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r1\",\"status\":\"cancelled\"}}");
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next()); // Verspätetes altes Audio wurde verworfen.
                client.respond(null, false);
                assertEquals("conversation.item.delete", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                String noImage = sent.poll(5, TimeUnit.SECONDS);
                assertFalse(noImage.contains("input_image"));
                assertTrue(noImage.contains("Nicht sicher erkennbar"));
                sent.poll(5, TimeUnit.SECONDS); // response.create
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"r2\"}}");
                ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r2\",\"status\":\"completed\",\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}}");
                assertEquals("done:15", listener.next());
                assertTrue(client.respond(null, false));
                sent.poll(5, TimeUnit.SECONDS); sent.poll(5, TimeUnit.SECONDS); sent.poll(5, TimeUnit.SECONDS);
                client.interrupt(0); // Unterbrechen, bevor response.created angekommen ist.
                assertEquals("response.cancel", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertFalse(client.canRespond());
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"r3\"}}");
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next());
                assertFalse("Auch nach response.created muss response.done abgewartet werden", client.canRespond());
                assertFalse(client.respond(null, false));
                ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r3\",\"status\":\"cancelled\"}}");
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next());
                assertTrue(client.respond(null, false));
                sent.poll(5, TimeUnit.SECONDS); sent.poll(5, TimeUnit.SECONDS); sent.poll(5, TimeUnit.SECONDS);
                ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r3\",\"status\":\"cancelled\"}}");
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next());
                assertFalse("Altes response.done gibt keine neue ausstehende Antwort frei", client.canRespond());
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"r4\"}}");
                ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r4\",\"status\":\"completed\"}}");
                assertEquals("done:0", listener.next());
                // Mehr als sechs aufeinanderfolgende Antworten nutzen dieselbe Sitzung und dasselbe Token.
                for (int turn = 5; turn <= 11; turn++) {
                    assertTrue("Weitere Antwort " + turn + " ohne neuen Schlüssel", client.respond(null, false));
                    assertEquals("conversation.item.delete", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                    assertEquals("conversation.item.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                    assertEquals("response.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                    ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"r" + turn + "\"}}");
                    ws.send("{\"type\":\"response.done\",\"response\":{\"id\":\"r" + turn + "\",\"status\":\"completed\",\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}}");
                    assertEquals("done:15", listener.next());
                }
                assertEquals("Nur ein Token-Aufruf und ein WebSocket-Handshake", 2, server.getRequestCount());
                ws.send("{\"type\":\"error\",\"error\":{\"code\":\"invalid_request_error\",\"message\":\"PRIVATE-DETAILS\"}}");
                String diagnostic = listener.next();
                assertTrue(diagnostic.contains("invalid_request_error"));
                assertFalse(diagnostic.contains("PRIVATE-DETAILS"));
            } finally { client.close(); }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }

    @Test public void abgebrocheneAntwortZaehltTokensEinmalOhneDieFolgeantwortZuBeenden() throws Exception {
        OkHttpClient http = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        Events listener = new Events();
        BlockingQueue<String> sent = new LinkedBlockingQueue<>();
        BlockingQueue<WebSocket> sockets = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("{\"value\":\"ek_local-test\"}"));
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response r) { sockets.add(ws); }
                @Override public void onMessage(WebSocket ws, String text) {
                    sent.add(text);
                    try {
                        if (new JSONObject(text).getString("type").equals("session.update")) {
                            ws.send("{\"type\":\"session.updated\"}");
                        }
                    } catch (Exception ignored) {}
                }
            }));
            OpenAiRealtimeClient client = new OpenAiRealtimeClient(http, server.url("/client_secrets").toString(),
                    server.url("/realtime").toString().replace("http://", "ws://"), listener);
            try {
                client.start("local-test-only");
                assertEquals("ready", listener.next());
                assertEquals("session.update", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                WebSocket ws = sockets.poll(5, TimeUnit.SECONDS);
                assertNotNull(ws);
                assertTrue(client.respond("jpeg-test", true));
                assertEquals("conversation.item.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertEquals("response.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"old\"}}");
                ws.send("{\"type\":\"response.output_audio.delta\",\"response_id\":\"old\",\"item_id\":\"a1\",\"delta\":\"AAAA\"}");
                assertEquals("audio:AAAA", listener.next());
                client.interrupt(120);
                assertEquals("response.cancel", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertEquals("conversation.item.truncate", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertFalse(client.canRespond());

                ws.send("{\"type\":\"response.output_audio.delta\",\"response_id\":\"old\",\"delta\":\"obsolete\"}");
                ws.send("{\"type\":\"response.output_audio_transcript.delta\",\"response_id\":\"old\",\"delta\":\"obsolete\"}");
                String cancelled = "{\"type\":\"response.done\",\"response\":{\"id\":\"old\",\"status\":\"cancelled\",\"usage\":{\"input_tokens\":7,\"output_tokens\":3}}}";
                ws.send(cancelled);
                ws.send(cancelled); // Eine doppelte Bestätigung darf die Nutzung nicht verdoppeln.
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next()); // Kein Audio, Transkript oder responseDone der alten Antwort.
                assertEquals(Long.valueOf(10), listener.reportedUsage.poll(5, TimeUnit.SECONDS));
                assertTrue(listener.reportedUsage.isEmpty());
                assertTrue(client.canRespond());

                assertTrue(client.respond(null, false));
                assertEquals("conversation.item.delete", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertEquals("conversation.item.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertEquals("response.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                ws.send(cancelled); // Alte Bestätigung während die Folgeantwort noch aussteht.
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("turn", listener.next());
                assertFalse(client.canRespond());
                assertTrue(listener.reportedUsage.isEmpty());

                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"next\"}}");
                ws.send(cancelled); // Auch eine bereits aktive Folgeantwort darf nicht beendet werden.
                ws.send("{\"type\":\"response.output_audio.delta\",\"response_id\":\"next\",\"item_id\":\"a2\",\"delta\":\"BBBB\"}");
                ws.send("{\"type\":\"response.output_audio_transcript.delta\",\"response_id\":\"next\",\"delta\":\"Aktuelle Antwort\"}");
                assertEquals("audio:BBBB", listener.next());
                assertEquals("text:Aktuelle Antwort", listener.next());
                assertFalse(client.canRespond());
                String completed = "{\"type\":\"response.done\",\"response\":{\"id\":\"next\",\"status\":\"completed\",\"usage\":{\"input_tokens\":20,\"output_tokens\":5}}}";
                ws.send(completed);
                ws.send(completed);
                ws.send("{\"type\":\"input_audio_buffer.committed\"}");
                assertEquals("done:25", listener.next());
                assertEquals("turn", listener.next());
                assertEquals(Long.valueOf(25), listener.reportedUsage.poll(5, TimeUnit.SECONDS));
                assertTrue(listener.reportedUsage.isEmpty());
                assertTrue(listener.received.isEmpty());
                assertTrue(client.canRespond());
            } finally { client.close(); }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }

    @Test public void quotaFehlerEnthaeltKeineRohantwortUndStartetKeinAusweichmodell() throws Exception {
        OkHttpClient http = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        Events listener = new Events();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(429).setBody("{\"error\":{\"code\":\"insufficient_quota\",\"message\":\"PRIVATE-DETAILS\"}}"));
            OpenAiRealtimeClient client = new OpenAiRealtimeClient(http, server.url("/client_secrets").toString(), server.url("/realtime").toString(), listener);
            try {
                client.start("local-test-only");
                String failure = listener.next();
                assertNotNull(failure);
                assertTrue(failure.contains("Guthaben"));
                assertFalse(failure.contains("PRIVATE-DETAILS"));
                assertEquals(1, server.getRequestCount());
            } finally { client.close(); }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }

    @Test public void textmodusSendetKeinAudioUndKeinTruncate() throws Exception {
        OkHttpClient http = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        Events listener = new Events();
        BlockingQueue<String> sent = new LinkedBlockingQueue<>();
        BlockingQueue<WebSocket> sockets = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("{\"value\":\"ek_local-test\"}"));
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response r) { sockets.add(ws); }
                @Override public void onMessage(WebSocket ws, String text) {
                    sent.add(text);
                    try {
                        if (new JSONObject(text).getString("type").equals("session.update")) ws.send("{\"type\":\"session.updated\"}");
                    } catch (Exception ignored) {}
                }
            }));
            OpenAiRealtimeClient client = new OpenAiRealtimeClient(http, server.url("/client_secrets").toString(),
                    server.url("/realtime").toString().replace("http://", "ws://"), listener);
            try {
                client.start("local-test-only", false);
                assertEquals("ready", listener.next());
                String tokenBody = server.takeRequest(5, TimeUnit.SECONDS).getBody().readUtf8();
                assertTrue(tokenBody.contains("\"text\""));
                assertFalse(tokenBody.contains("\"voice\""));
                JSONObject update = new JSONObject(sent.poll(5, TimeUnit.SECONDS));
                assertEquals("text", update.getJSONObject("session").getJSONArray("output_modalities").getString(0));
                assertFalse(update.toString().contains("\"voice\""));
                assertTrue(client.respond(null, false));
                assertEquals("conversation.item.create", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                JSONObject create = new JSONObject(sent.poll(5, TimeUnit.SECONDS));
                assertEquals("text", create.getJSONObject("response").getJSONArray("output_modalities").getString(0));
                WebSocket ws = sockets.poll(5, TimeUnit.SECONDS);
                ws.send("{\"type\":\"response.created\",\"response\":{\"id\":\"t1\"}}");
                ws.send("{\"type\":\"response.output_text.delta\",\"response_id\":\"t1\",\"item_id\":\"item1\",\"delta\":\"Guten Abend.\"}");
                assertEquals("text:Guten Abend.", listener.next());
                client.interrupt(0);
                assertEquals("response.cancel", new JSONObject(sent.poll(5, TimeUnit.SECONDS)).getString("type"));
                assertNull("Textmodus schneidet kein Audio ab", sent.poll(1, TimeUnit.SECONDS));
            } finally { client.close(); }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }

    @Test public void allgemeineFrageOhneBildschirmSchicktKeinTftUndKeinBild() throws Exception {
        OkHttpClient http = new OkHttpClient.Builder().retryOnConnectionFailure(false).build();
        Events listener = new Events();
        BlockingQueue<String> sent = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setBody("{\"value\":\"ek_local-test\"}"));
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response r) { }
                @Override public void onMessage(WebSocket ws, String text) {
                    sent.add(text);
                    try {
                        if (new JSONObject(text).getString("type").equals("session.update")) ws.send("{\"type\":\"session.updated\"}");
                    } catch (Exception ignored) {}
                }
            }));
            OpenAiRealtimeClient client = new OpenAiRealtimeClient(http, server.url("/client_secrets").toString(),
                    server.url("/realtime").toString().replace("http://", "ws://"), listener);
            try {
                client.start("local-test-only", false);
                assertEquals("ready", listener.next());
                String opened = sent.poll(5, TimeUnit.SECONDS);
                assertClean(opened);
                assertTrue(client.respondGeneral());
                String turn = sent.poll(5, TimeUnit.SECONDS);
                assertEquals("response.create", new JSONObject(turn).getString("type"));
                assertFalse(turn.contains("conversation.item.create"));
                assertClean(turn);
                client.setVision(true);
                assertTrue(sent.poll(5, TimeUnit.SECONDS).toLowerCase(java.util.Locale.ROOT).contains("tft"));
                client.setVision(false);
                assertClean(sent.poll(5, TimeUnit.SECONDS));
            } finally { client.close(); }
        } finally { http.dispatcher().executorService().shutdownNow(); http.connectionPool().evictAll(); }
    }

    private static void assertClean(String raw) {
        assertNotNull(raw);
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        for (String term : new String[]{"tft", "bild", "screenshot", "spielstand", "champion", "nicht sicher erkennbar"}) {
            assertFalse(term, lower.contains(term));
        }
    }
}
