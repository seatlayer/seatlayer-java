package io.seatlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The transport against a real socket: cut answers, waits, compression. */
class TransportTest {

    private static final byte[] WHOLE = ascii("HTTP/1.1 200 OK\r\nContent-Length: 13\r\n\r\n{\"events\":[]}");
    private static final byte[] CUT = ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n{\"events\":");

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** Answers request n with {@code answer(n)}; null or a cut answer drops the connection. */
    private static final class SocketServer implements AutoCloseable {
        private final ServerSocket listener;
        private final IntFunction<byte[]> answer;
        private final List<String> arrived = new ArrayList<>();

        SocketServer(IntFunction<byte[]> answer) throws IOException {
            this.answer = answer;
            this.listener = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            daemon(this::accept);
        }

        SeatLayer client() {
            return SeatLayer.builder()
                    .secretKey("sk_test_abc")
                    .baseUrl("http://127.0.0.1:" + listener.getLocalPort())
                    .build();
        }

        /** {@code "<connection number> <METHOD> <path>"} for every request that arrived. */
        synchronized List<String> arrived() {
            return List.copyOf(arrived);
        }

        private synchronized byte[] record(String request) {
            arrived.add(request);
            return answer.apply(arrived.size());
        }

        private static void daemon(Runnable work) {
            Thread thread = new Thread(work);
            thread.setDaemon(true);
            thread.start();
        }

        private void accept() {
            for (int number = 1; ; number++) {
                try {
                    Socket connection = listener.accept();
                    int id = number;
                    daemon(() -> serve(connection, id));
                } catch (IOException closed) {
                    return;
                }
            }
        }

        private void serve(Socket connection, int number) {
            try (connection;
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII))) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    int length = 0;
                    for (String header = reader.readLine(); !header.isEmpty(); header = reader.readLine()) {
                        if (header.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                            length = Integer.parseInt(header.substring(15).trim());
                        }
                    }
                    for (int read = 0; read < length; read++) {
                        reader.read();
                    }
                    byte[] reply = record(number + " " + line.substring(0, line.lastIndexOf(' ')));
                    if (reply == null) {
                        return;
                    }
                    connection.getOutputStream().write(reply);
                    if (reply == CUT) {
                        return;
                    }
                }
            } catch (IOException ignored) {
                // The client went away: the test is over.
            }
        }

        @Override
        public void close() throws IOException {
            listener.close();
        }
    }

    @Test
    @DisplayName("sends a single-attempt mutation once, even on a connection the server closed")
    void mutationIsSentOnce() throws IOException {
        try (SocketServer server = new SocketServer(n -> n % 2 == 1 ? WHOLE : null)) {
            SeatLayer client = server.client();
            client.ready();
            assertThrows(SeatLayerConnectionException.class, () -> client.events().delete("gala"));
            client.ready();
            assertThrows(SeatLayerConnectionException.class, () -> client.events().close("gala"));

            assertEquals(
                    List.of("1 GET /health/ready", "1 DELETE /v1/events/gala",
                            "2 GET /health/ready", "2 POST /v1/events/gala/close"),
                    server.arrived());
        }
    }

    @Test
    @DisplayName("retries a read whose answer was cut half-way")
    void cutReadIsRetried() throws IOException {
        try (SocketServer server = new SocketServer(n -> n == 1 ? CUT : WHOLE)) {
            assertEquals(Map.of("events", List.of()), server.client().ready());
            assertEquals(2, server.arrived().size());
        }
    }

    @Test
    @DisplayName("reads a compressed answer")
    void readsGzip() throws IOException {
        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(zipped)) {
            gzip.write("{\"name\":\"Zürich\"}".getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        answer.write(ascii("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: "
                + zipped.size() + "\r\n\r\n"));
        answer.write(zipped.toByteArray());
        try (SocketServer server = new SocketServer(n -> answer.toByteArray())) {
            assertEquals(Map.of("name", "Zürich"), server.client().ready());
        }
    }

    @Test
    @DisplayName("a success that is not JSON is a connection exception")
    void notJson() throws IOException {
        try (SocketServer server = new SocketServer(
                n -> ascii("HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\n<html>"))) {
            SeatLayer client = server.client();
            var error = assertThrows(SeatLayerConnectionException.class, () -> client.events().close("gala"));
            assertTrue(error.getMessage().contains("not JSON"));
        }
    }

    @Test
    @DisplayName("waits what the server asks for, up to a limit")
    void retryDelay() {
        assertEquals(5.0, SeatLayerHttpClient.retryDelay(503, 0, 5.0));
        assertNull(SeatLayerHttpClient.retryDelay(503, 0, 600.0));
        assertEquals(60.0, SeatLayerHttpClient.retryDelay(429, 0, 60.0));
        assertNull(SeatLayerHttpClient.retryDelay(429, 0, 3600.0));
        assertEquals(1.0, SeatLayerHttpClient.retryDelay(429, 0, null));
        assertTrue(SeatLayerHttpClient.retryDelay(500, 2, null) <= 1.0);
    }

    @Test
    @DisplayName("gives a long rate limit back at once")
    void longRateLimit() throws IOException {
        try (SocketServer server = new SocketServer(n -> ascii(
                "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 3600\r\nContent-Length: 0\r\n\r\n"))) {
            SeatLayer client = server.client();
            var error = assertThrows(SeatLayerRateLimitException.class, client::ready);
            assertEquals(3600.0, error.retryAfterSeconds());
            assertEquals(1, server.arrived().size());
        }
    }

    @Test
    @DisplayName("the version in the User-Agent is the one in pom.xml")
    void version() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        assertTrue(pom.contains("<version>" + SeatLayerHttpClient.VERSION + "</version>"));
    }
}
