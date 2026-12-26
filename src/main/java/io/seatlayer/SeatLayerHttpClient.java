package io.seatlayer;

import io.seatlayer.Retry.Repeat;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.DoubleConsumer;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * The transport: auth, idempotency, retry, and error mapping.
 *
 * <p>Built on {@code java.net.http.HttpClient} from the JDK rather than OkHttp or Apache
 * HttpClient. A server SDK that drags in an HTTP stack forces its version on every
 * consumer, and in Java that is a real cost — an application already using a different
 * version has to resolve the conflict before it can use us at all.
 */
final class SeatLayerHttpClient {

    /** This package's version, sent in the User-Agent. A test keeps it equal to pom.xml. */
    static final String VERSION = "0.13.0";

    static final String DEFAULT_BASE_URL = "https://api.seatlayer.io";
    static final int DEFAULT_MAX_RETRIES = 5;
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    /**
     * Reaching the API takes a moment or does not work. Given up early, a try leaves time for
     * the next one, which is safe for every call: nothing was sent.
     */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** The API's own charset for Idempotency-Key. */
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    /** Injectable so tests can run without a network. */
    interface Transport {
        Response send(String method, String url, Map<String, String> headers, String body, Duration limit);
    }

    record Response(int status, String body, Map<String, String> headers) {
    }

    /** A decoded answer, and whether the call was sent more than once to get it. */
    record Answer(Map<String, Object> body, boolean isRepeated) {
    }

    private record BinaryBody(byte[] bytes, String contentType) {
    }

    private final String secretKey;
    private final String baseUrl;
    private final Retry.Limits limits;
    private final Transport transport;
    private final DoubleConsumer sleeper;
    private final String mode;

    SeatLayerHttpClient(
            String secretKey, String baseUrl, Retry.Limits limits, Transport transport, DoubleConsumer sleeper) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("A SeatLayer secret key is required.");
        }
        // Caught here rather than as a 401 three round-trips later. The pk_ case gets
        // its own message: it is the one people paste by mistake.
        if (secretKey.startsWith("pk_")) {
            throw new IllegalArgumentException(
                    "That is a publishable key. The server SDK needs a secret key (sk_live_… or sk_test_…).");
        }
        if (!secretKey.startsWith("sk_")) {
            throw new IllegalArgumentException("A SeatLayer secret key starts with sk_live_ or sk_test_.");
        }

        this.secretKey = secretKey;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.limits = limits;
        this.transport = transport != null ? transport : new JdkTransport(limits.timeout());
        this.sleeper = sleeper != null ? sleeper : SeatLayerHttpClient::sleep;
        this.mode = secretKey.startsWith("sk_test_")
                ? "test"
                : secretKey.startsWith("sk_live_") ? "live" : "unknown";
    }

    String mode() {
        return mode;
    }

    static void assertValidIdempotencyKey(String key) {
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "Invalid Idempotency-Key \"" + key + "\": allowed characters are "
                            + "A-Z a-z 0-9 . _ : - and the length must be 1-128.");
        }
    }

    /** Percent-encode a path segment, including slashes. */
    static String encode(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    Map<String, Object> request(
            String method,
            String path,
            Map<String, Object> query,
            Map<String, Object> body) {
        return performRequest(method, path, query, body, Repeat.ONCE, null);
    }

    private Map<String, Object> performRequest(
            String method,
            String path,
            Map<String, Object> query,
            Object body,
            Repeat repeat,
            String idempotencyKey) {
        return exchangeJson(method, path, query, body, repeat, idempotencyKey).body();
    }

    private Answer exchangeJson(
            String method,
            String path,
            Map<String, Object> query,
            Object body,
            Repeat repeat,
            String idempotencyKey) {
        RawAnswer answer = exchange(method, path, query, body, repeat, idempotencyKey, "application/json");
        Response response = answer.response();
        if (response.status() == 204 || response.body() == null || response.body().isBlank()) {
            return new Answer(Map.of(), answer.isRepeated());
        }
        try {
            Object decoded = Json.read(response.body());
            return new Answer(
                    decoded instanceof Map<?, ?> ? Json.readObject(response.body()) : Map.of("data", decoded),
                    answer.isRepeated());
        } catch (Json.JsonException notJson) {
            throw new SeatLayerConnectionException(
                    method + " " + path + " answered " + response.status()
                            + " with a body that is not JSON.",
                    notJson);
        }
    }

    private record RawAnswer(Response response, boolean isRepeated) {
    }

    /** Sends with auth, idempotency and retry, and returns the 2xx response undecoded. */
    private RawAnswer exchange(
            String method,
            String path,
            Map<String, Object> query,
            Object body,
            Repeat kind,
            String idempotencyKey,
            String accept) {

        StringBuilder url = new StringBuilder(baseUrl).append(path);
        if (query != null && !query.isEmpty()) {
            StringBuilder queryString = new StringBuilder();
            for (Map.Entry<String, Object> entry : query.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                queryString.append(queryString.isEmpty() ? '?' : '&')
                        .append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                        .append('=')
                        .append(URLEncoder.encode(String.valueOf(entry.getValue()), StandardCharsets.UTF_8));
            }
            url.append(queryString);
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + secretKey);
        headers.put("Accept", accept);
        headers.put("User-Agent", "seatlayer-java/" + VERSION);

        String payload = null;
        if (body instanceof BinaryBody binary) {
            payload = new String(binary.bytes(), StandardCharsets.ISO_8859_1);
            headers.put("Content-Type", binary.contentType());
        } else if (body != null) {
            payload = Json.write(body);
            headers.put("Content-Type", "application/json");
        }

        boolean read = "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
        Repeat repeat = read ? Repeat.READ : kind;
        String replayKey = null;
        if (!read && (repeat == Repeat.HEADER_REPLAY || idempotencyKey != null)) {
            String key = idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString();
            assertValidIdempotencyKey(key);
            // Set once before the loop, so every try carries one key.
            headers.put("Idempotency-Key", key);
            replayKey = repeat == Repeat.HEADER_REPLAY ? key : null;
        }

        // A long download is not cut short: it is being answered.
        Retry retry = new Retry(repeat, limits, accept.equals("application/json"));
        while (true) {
            RuntimeException failure;
            Double wait;
            try {
                Response response = transport.send(method, url.toString(), headers, payload, retry.start());
                if (response.status() >= 200 && response.status() < 300) {
                    return new RawAnswer(response, retry.isRepeated());
                }
                Map<String, Object> errorBody = errorBody(response);
                Double retryAfter = parseRetryAfter(response.headers(), errorBody);
                SeatLayerException error = SeatLayerException.fromResponse(
                        response.status(),
                        errorBody,
                        response.headers().get("x-request-id"),
                        retryAfter == null ? 1.0 : retryAfter);
                error.setIdempotencyKey(replayKey);
                failure = error;
                wait = retry.afterApiError(error, retryAfter);
            } catch (SeatLayerConnectionException error) {
                error.setIdempotencyKey(replayKey);
                failure = error;
                wait = retry.afterConnectionError(neverSent(error.getCause()));
            }
            if (wait == null || Thread.currentThread().isInterrupted()) {
                throw failure;
            }
            sleeper.accept(wait);
        }
    }

    private static Map<String, Object> errorBody(Response response) {
        try {
            return Json.readObject(response.body() == null ? "{}" : response.body());
        } catch (RuntimeException notJson) {
            // A proxy or WAF can answer with HTML; that must not hide the real status.
            return Map.of();
        }
    }

    /**
     * True only when the request certainly never went out: no connection was made, so no byte
     * of it can have reached the API.
     */
    private static boolean neverSent(Throwable cause) {
        return cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException;
    }

    Map<String, Object> get(String path) {
        return performRequest("GET", path, null, null, Repeat.READ, null);
    }

    Map<String, Object> get(String path, Map<String, Object> query) {
        return performRequest("GET", path, query, null, Repeat.READ, null);
    }

    /** A read whose body is text, such as a CSV export, returned as sent rather than decoded. */
    String getText(String path, Map<String, Object> query) {
        String text = exchange("GET", path, query, null, Repeat.READ, null, "text/csv, application/json")
                .response()
                .body();
        return text == null ? "" : text;
    }

    Map<String, Object> post(String path) {
        return performRequest("POST", path, null, null, Repeat.ONCE, null);
    }

    Map<String, Object> post(String path, Map<String, Object> body) {
        return performRequest("POST", path, null, body, Repeat.ONCE, null);
    }

    Map<String, Object> post(String path, Map<String, Object> body, String idempotencyKey) {
        return performRequest("POST", path, null, body, Repeat.ONCE, idempotencyKey);
    }

    /**
     * For a change whose body names what it did, so sending it again changes nothing. A
     * repeated call's answer may be about an earlier try.
     */
    Answer postSafeToRepeat(String path, Map<String, Object> body, String idempotencyKey) {
        return exchangeJson("POST", path, null, body, Repeat.SAFE, idempotencyKey);
    }

    Map<String, Object> postWithHeaderReplay(String path) {
        return performRequest("POST", path, null, null, Repeat.HEADER_REPLAY, null);
    }

    Map<String, Object> postWithHeaderReplay(String path, Map<String, Object> body) {
        return performRequest("POST", path, null, body, Repeat.HEADER_REPLAY, null);
    }

    Map<String, Object> postWithHeaderReplay(
            String path, Map<String, Object> body, String idempotencyKey) {
        return performRequest("POST", path, null, body, Repeat.HEADER_REPLAY, idempotencyKey);
    }

    Map<String, Object> mutationWithHeaderReplay(
            String method, String path, Map<String, Object> body, String idempotencyKey) {
        return mutationWithHeaderReplay(method, path, null, body, idempotencyKey);
    }

    Map<String, Object> mutationWithHeaderReplay(
            String method,
            String path,
            Map<String, Object> query,
            Map<String, Object> body,
            String idempotencyKey) {
        return performRequest(method, path, query, body, Repeat.HEADER_REPLAY, idempotencyKey);
    }

    Map<String, Object> put(String path, Map<String, Object> body) {
        return performRequest("PUT", path, null, body, Repeat.ONCE, null);
    }

    Map<String, Object> putBinary(String path, byte[] bytes, String contentType) {
        if (!java.util.Set.of("image/png", "image/jpeg", "image/webp", "application/octet-stream")
                .contains(contentType)) {
            throw new IllegalArgumentException("Unsupported poster content type: " + contentType);
        }
        return performRequest("PUT", path, null, new BinaryBody(bytes.clone(), contentType), Repeat.ONCE, null);
    }

    Map<String, Object> patch(String path, Map<String, Object> body) {
        return performRequest("PATCH", path, null, body, Repeat.ONCE, null);
    }

    Map<String, Object> delete(String path) {
        return performRequest("DELETE", path, null, null, Repeat.ONCE, null);
    }

    Map<String, Object> delete(String path, Map<String, Object> query) {
        return performRequest("DELETE", path, query, null, Repeat.ONCE, null);
    }

    Map<String, Object> deleteWithBody(String path, Map<String, Object> body) {
        return performRequest("DELETE", path, null, body, Repeat.ONCE, null);
    }

    private static void sleep(double seconds) {
        try {
            Thread.sleep(Math.round(seconds * 1000));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SeatLayerConnectionException("Interrupted while backing off before a retry.", interrupted);
        }
    }

    /** Seconds the server asked for, or null when it did not say. */
    private static Double parseRetryAfter(Map<String, String> headers, Map<String, Object> body) {
        String header = headers.get("retry-after");
        if (header != null) {
            try {
                double seconds = Double.parseDouble(header.trim());
                if (seconds >= 0) {
                    return seconds;
                }
            } catch (NumberFormatException ignored) {
                // Fall through to the JSON field.
            }
        }
        // Fall back for routes that predate the headers.
        if (body.get("retryAfterSeconds") instanceof Number number && number.doubleValue() >= 0) {
            return number.doubleValue();
        }
        return null;
    }

    /** The default transport, over the JDK's own HTTP client. */
    private static final class JdkTransport implements Transport {

        /**
         * Connections idle for longer than this are not used again. Firewalls and NATs drop idle
         * ones without a word, and the request on it would then hang until its time limit.
         */
        private static final long MAX_IDLE_NANOS = Duration.ofSeconds(60).toNanos();

        private final Duration connectTimeout;
        private java.net.http.HttpClient client;
        private long lastUsed;

        JdkTransport(Duration timeout) {
            this.connectTimeout = timeout.compareTo(CONNECT_TIMEOUT) < 0 ? timeout : CONNECT_TIMEOUT;
        }

        /**
         * The JDK client with its open connections. It cannot close one of them, so a new client
         * is the only way to a new connection. Calls that still run on the old one end normally.
         */
        private synchronized java.net.http.HttpClient client() {
            long now = System.nanoTime();
            if (client == null || now - lastUsed > MAX_IDLE_NANOS) {
                client = java.net.http.HttpClient.newBuilder()
                        .connectTimeout(connectTimeout)
                        .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                        .build();
            }
            lastUsed = now;
            return client;
        }

        /** After no answer in time: over HTTP/2 every later call would wait on the same dead connection. */
        private synchronized void abandon(java.net.http.HttpClient used) {
            if (client == used) {
                client = null;
            }
        }

        @Override
        public Response send(
                String method, String url, Map<String, String> headers, String body, Duration limit) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url));
            headers.forEach(builder::header);
            // The JDK client neither asks for compression nor undoes it. Long lists need it.
            builder.header("Accept-Encoding", "gzip");
            HttpRequest.BodyPublisher publisher;
            if (body == null) {
                publisher = HttpRequest.BodyPublishers.noBody();
            } else if (headers.getOrDefault("Content-Type", "").equals("application/json")) {
                publisher = HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
            } else {
                publisher = HttpRequest.BodyPublishers.ofByteArray(body.getBytes(StandardCharsets.ISO_8859_1));
            }
            builder.method(method, publisher);

            // The JDK's own request limit ends when the headers arrive. This one covers the body.
            java.net.http.HttpClient used = client();
            CompletableFuture<HttpResponse<byte[]>> answer =
                    used.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            try {
                HttpResponse<byte[]> response = answer.get(limit.toMillis(), TimeUnit.MILLISECONDS);

                Map<String, String> responseHeaders = new LinkedHashMap<>();
                response.headers().map().forEach((name, values) -> {
                    if (!values.isEmpty()) {
                        responseHeaders.put(name.toLowerCase(java.util.Locale.ROOT), values.get(0));
                    }
                });

                return new Response(
                        response.statusCode(),
                        text(response.body(), responseHeaders.get("content-encoding")),
                        responseHeaders);
            } catch (ExecutionException | IOException error) {
                Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                throw new SeatLayerConnectionException(
                        "Request to " + method + " " + url + " failed: " + cause.getMessage(), cause);
            } catch (TimeoutException late) {
                answer.cancel(true);
                abandon(used);
                throw new SeatLayerConnectionException(
                        "Request to " + method + " " + url + " failed: no answer within "
                                + limit.toMillis() / 1000.0 + " seconds.",
                        late);
            } catch (InterruptedException interrupted) {
                answer.cancel(true);
                Thread.currentThread().interrupt();
                throw new SeatLayerConnectionException("Request interrupted: " + method + " " + url, interrupted);
            }
        }
    }

    private static String text(byte[] body, String encoding) throws IOException {
        byte[] plain = body;
        if ("gzip".equalsIgnoreCase(encoding) && body.length > 0) {
            try (GZIPInputStream unzipped = new GZIPInputStream(new ByteArrayInputStream(body))) {
                plain = unzipped.readAllBytes();
            }
        }
        return new String(plain, StandardCharsets.UTF_8);
    }

    /** Build a body map, dropping null values so optional arguments stay optional. */
    static Map<String, Object> body(Object... keyValuePairs) {
        if (keyValuePairs.length % 2 != 0) {
            throw new IllegalArgumentException("body() takes alternating keys and values");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            Object value = keyValuePairs[i + 1];
            if (value != null) {
                result.put(String.valueOf(keyValuePairs[i]), value);
            }
        }
        return result;
    }

    static Optional<String> stringAt(Map<String, Object> map, String key) {
        return map.get(key) instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
    }
}
