package io.seatlayer;

import static io.seatlayer.SocketServer.CUT;
import static io.seatlayer.SocketServer.WHOLE;
import static io.seatlayer.SocketServer.ascii;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The transport against a real socket: cut answers, waits, compression. */
class TransportTest {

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
