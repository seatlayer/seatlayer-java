package io.seatlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.seatlayer.Retry.Repeat;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** When a call goes out again while the API is slow or away, and when it must not. */
class RetryTest {

    /** One scripted answer: a status with a body, or an error. */
    private record Answer(int status, String body, String retryAfter, IOException error) {
        static Answer of(int status, String body) {
            return new Answer(status, body, null, null);
        }

        static Answer of(IOException error) {
            return new Answer(0, null, null, error);
        }
    }

    private static final Answer DONE = Answer.of(200, "{\"ok\":true}");
    private static final Answer HELD = Answer.of(201, "{\"holdId\":\"h_1\"}");
    private static final Answer AWAY = Answer.of(503, "{\"error\":\"unavailable\"}");
    private static final Answer RUNNING = new Answer(409, "{\"error\":\"idempotency_in_progress\"}", "1", null);
    private static final Answer LIMITED = new Answer(429, "{\"error\":\"rate_limited\"}", "60", null);
    private static final Answer LOST = Answer.of(new EOFException("the connection was dropped"));
    private static final Answer REFUSED = Answer.of(new ConnectException("connection refused"));

    private record Sent(String key, String body) {
        Object bodyKey() {
            return Json.readObject(body).get("idempotencyKey");
        }
    }

    private final List<Sent> sent = new ArrayList<>();
    private final List<Double> waits = new ArrayList<>();

    /** A client whose tries get these answers, or fail with these errors. */
    private SeatLayer.Builder play(Answer... answers) {
        sent.clear();
        waits.clear();
        Deque<Answer> queue = new ArrayDeque<>(List.of(answers));
        return SeatLayer.builder()
                .secretKey("sk_test_abc")
                .sleeper(waits::add)
                .transport((method, url, headers, body, limit) -> {
                    sent.add(new Sent(headers.get("Idempotency-Key"), body));
                    Answer answer = queue.remove();
                    if (answer.error() != null) {
                        throw new SeatLayerConnectionException("no answer", answer.error());
                    }
                    return new SeatLayerHttpClient.Response(
                            answer.status(),
                            answer.body(),
                            answer.retryAfter() == null ? Map.of() : Map.of("retry-after", answer.retryAfter()));
                });
    }

    private static void assertBetween(double least, double most, double actual) {
        assertTrue(actual >= least && actual <= most, actual + " is not between " + least + " and " + most);
    }

    @Nested
    @DisplayName("an API that is away for a moment")
    class Away {

        @Test
        @DisplayName("is asked five times, over about seven seconds")
        void fiveTries() {
            play(AWAY, REFUSED, LOST, AWAY, DONE).build().events().list();

            assertEquals(5, sent.size());
            double[] least = {0.5, 1, 2, 4};
            for (int i = 0; i < least.length; i++) {
                assertBetween(least[i], least[i] * 1.25, waits.get(i));
            }
        }

        @Test
        @DisplayName("gives the last failure back after the fifth try")
        void lastFailure() {
            SeatLayer sdk = play(AWAY, AWAY, AWAY, AWAY, Answer.of(502, "{}")).build();

            var error = assertThrows(SeatLayerException.class, () -> sdk.events().list());

            assertEquals(502, error.status());
            assertEquals(5, sent.size());
        }

        @Test
        @DisplayName("is not asked again without time for another try")
        void noTimeLeft() {
            SeatLayer sdk = play(AWAY).totalTimeout(Duration.ofMillis(1200)).build();

            assertThrows(SeatLayerException.class, () -> sdk.events().list());

            assertEquals(1, sent.size());
        }

        @Test
        @DisplayName("may wait for a rate limit past the default total, never past a chosen one")
        void rateLimit() {
            play(LIMITED, DONE).build().events().list();
            assertBetween(60, 61, waits.get(0));

            SeatLayer sdk = play(LIMITED).totalTimeout(Duration.ofSeconds(60)).build();
            assertThrows(SeatLayerRateLimitException.class, () -> sdk.events().list());
            assertEquals(1, sent.size());
        }
    }

    @Nested
    @DisplayName("time limits")
    class TimeLimits {

        private List<Long> limitsOf(Repeat repeat, boolean cutFirstRead, int tries) {
            Retry retry = new Retry(
                    repeat, new Retry.Limits(tries, Duration.ofSeconds(30), null), cutFirstRead);
            long first = retry.start().toSeconds();
            retry.afterConnectionError(false);
            return List.of(first, retry.start().toSeconds());
        }

        @Test
        @DisplayName("are short for the first try of a read only")
        void firstRead() {
            assertEquals(List.of(5L, 30L), limitsOf(Repeat.READ, true, 5));
            assertEquals(List.of(30L, 30L), limitsOf(Repeat.READ, true, 1));
            assertEquals(List.of(30L, 30L), limitsOf(Repeat.READ, false, 5));
            assertEquals(List.of(30L, 30L), limitsOf(Repeat.SAFE, true, 5));
        }

        @Test
        @DisplayName("end an answer that stops half-way")
        void neverEndingAnswer() throws IOException {
            byte[] half = SocketServer.ascii("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n{");
            try (SocketServer server = new SocketServer(n -> half)) {
                SeatLayer sdk = server.builder().timeout(Duration.ofMillis(300)).maxRetries(1).build();

                var error = assertThrows(SeatLayerConnectionException.class, sdk::ready);

                assertTrue(error.getMessage().contains("no answer within 0.3 seconds"), error.getMessage());
            }
        }

        @Test
        @DisplayName("must be more than nothing")
        void nothing() {
            var builder = SeatLayer.builder();
            assertThrows(IllegalArgumentException.class, () -> builder.timeout(Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> builder.totalTimeout(Duration.ofSeconds(-1)));
        }

        @Test
        @DisplayName("an interrupted thread gets its failure back at once")
        void interrupted() {
            SeatLayer sdk = play(AWAY).build();
            Thread.currentThread().interrupt();

            assertThrows(SeatLayerException.class, () -> sdk.events().list());

            assertTrue(Thread.interrupted(), "the flag stays set for the caller");
            assertEquals(1, sent.size());
        }
    }

    @Nested
    @DisplayName("a change that could happen twice")
    class Once {

        @Test
        @DisplayName("is sent once when it may have happened")
        void sentOnce() {
            for (Answer failure : List.of(LOST, AWAY, Answer.of(500, "{}"), Answer.of(408, "{}"))) {
                SeatLayer sdk = play(failure).build();

                assertThrows(RuntimeException.class, () -> sdk.inventory().block("ev_1", List.of("A-1")));

                assertEquals(1, sent.size());
            }
        }

        @Test
        @DisplayName("is sent again when the API did nothing")
        void sentAgain() {
            play(REFUSED, LIMITED, DONE).build().inventory().block("ev_1", List.of("A-1"));

            assertEquals(3, sent.size());
        }

        @Test
        @DisplayName("is told from a dropped one on a real socket")
        void refusedOrDropped() throws IOException {
            SocketServer server = new SocketServer(n -> null);
            SeatLayer sdk = server.builder().maxRetries(2).sleeper(waits::add).build();
            Executable block = () -> sdk.inventory().block("ev_1", List.of("A-1"));

            assertThrows(SeatLayerConnectionException.class, block);
            assertEquals(0, waits.size());

            server.close();
            assertThrows(SeatLayerConnectionException.class, block);
            assertEquals(1, waits.size());
        }
    }

    @Nested
    @DisplayName("a refund")
    class Refund {

        @Test
        @DisplayName("is sent again with one key, and waits for the try that is still running")
        void waitsForTheRunningTry() {
            SeatLayer sdk = play(LOST, RUNNING, RUNNING, RUNNING, RUNNING, RUNNING, RUNNING, DONE).build();

            assertEquals(Map.of("ok", true), sdk.orders().refundEventOrder("ev_1", "ord_1", null));

            assertEquals(8, sent.size());
            assertNotNull(sent.get(0).key());
            assertEquals(Collections.nCopies(8, sent.get(0)), sent);
            waits.subList(1, waits.size()).forEach(wait -> assertTrue(wait >= 1));
        }

        @Test
        @DisplayName("gives the server error back, not the key it left open")
        void serverError() {
            SeatLayer sdk = play(Answer.of(500, "{\"error\":\"internal\"}"), RUNNING).build();

            var error = assertThrows(
                    SeatLayerException.class, () -> sdk.orders().refundEventOrder("ev_1", "ord_1", null));

            assertEquals("internal", error.code());
            assertEquals(2, sent.size());
        }

        @Test
        @DisplayName("is not sent again when the API says so")
        void notRetryable() {
            SeatLayer sdk = play(Answer.of(502, "{\"error\":\"refund_unknown\",\"retryable\":false}")).build();

            assertThrows(SeatLayerException.class, () -> sdk.orders().refundEventOrder("ev_1", "ord_1", null));

            assertEquals(1, sent.size());
        }

        @Test
        @DisplayName("names its key on the error")
        void namesItsKey() {
            SeatLayer sdk = play(AWAY, LOST).maxRetries(1).build();
            Executable refund = () -> sdk.orders().refundEventOrder("ev_1", "ord_1", null);

            String answered = assertThrows(SeatLayerException.class, refund).idempotencyKey();
            String lost = assertThrows(SeatLayerConnectionException.class, refund).idempotencyKey();

            assertNotNull(answered);
            assertNotNull(lost);
            assertEquals(List.of(answered, lost), sent.stream().map(Sent::key).toList());
        }
    }

    @Nested
    @DisplayName("a hold")
    class Hold {

        @Test
        @DisplayName("is sent again with a key of its own")
        void ownKey() {
            Inventory inventory = play(LOST, HELD, HELD, AWAY, HELD).build().inventory();
            assertEquals("h_1", inventory.hold("ev_1", List.of("A-1")).get("holdId"));
            inventory.hold("ev_1", List.of("A-1"), null, "order-1");
            inventory.holdBestAvailable("ev_1", 2);

            List<Object> keys = sent.stream().map(Sent::bodyKey).toList();
            assertNotNull(keys.get(0));
            assertEquals(keys.get(0), keys.get(1));
            assertEquals(keys.get(3), keys.get(4));
            assertEquals(3, new HashSet<>(keys).size());
            assertEquals("order-1", sent.get(2).key());
            assertNull(sent.get(0).key());
        }

        @Test
        @DisplayName("is sent once when it replaces another one")
        void replacement() {
            SeatLayer sdk = play(LOST).build();

            assertThrows(
                    SeatLayerConnectionException.class,
                    () -> sdk.inventory()
                            .hold("ev_1", Map.of("labels", List.of("A-1"), "replaceHoldId", "h_0")));

            assertEquals(1, sent.size());
            assertNull(sent.get(0).bodyKey());
        }

        @Test
        @DisplayName("is released again when the answer got lost")
        void release() {
            play(LOST, DONE).build().inventory().release("ev_1", List.of("A-1"), "h_1");

            assertEquals(2, sent.size());
            assertEquals(sent.get(0), sent.get(1));
        }
    }

    @Test
    @DisplayName("a booking names the objects that a lost try booked")
    void alreadyBooked() {
        Answer repeated = Answer.of(200, "{\"booked\":[],\"alreadyBooked\":[\"A-1\"]}");
        Inventory inventory = play(LOST, repeated, repeated).build().inventory();

        assertEquals(
                List.of("A-1"), inventory.boxOfficeBook("ev_1", List.of("A-1"), "order-1").get("booked"));
        // Without a lost try the answer is passed on as it is.
        assertEquals(List.of(), inventory.bookLabels("ev_1", List.of("A-1"), "order-1").get("booked"));
    }

    @Test
    @DisplayName("a season or run booking goes out again under its action id")
    void bookingsWithAnActionId() {
        List<Consumer<SeatLayer>> calls = List.of(
                sdk -> sdk.seasons().bookSeasonHold("sea_1", "sop_1", "book-1", "order-1"),
                sdk -> sdk.seasons()
                        .cancelSeasonBooking("sea_1", "book-1", "cancel-1", "order-1", "pa_1", "release"),
                sdk -> sdk.seasons()
                        .commitSeasonRenewalOffer("sea_1", "sro_1", "commit-1", "order-1", "order-1", "pa_1"),
                sdk -> sdk.performanceGroups().bookHold("pg_1", "pgh_1", "book-1", "order-1"));
        for (Consumer<SeatLayer> call : calls) {
            sent.clear();
            call.accept(play(LOST, Answer.of(503, "{\"error\":\"temporarily_unavailable\"}"), DONE).build());

            assertEquals(3, sent.size());
            assertEquals(sent.get(0), sent.get(1));
            assertEquals(sent.get(0), sent.get(2));
        }
    }
}
