package io.seatlayer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Webhook signature verification.
 *
 * <p>The most security-sensitive thing an integrator writes by hand, and the two classic
 * mistakes are both easy to make and silent:
 *
 * <ol>
 *   <li>verifying against a re-serialised body, which changes bytes and fails — or worse,
 *       gets "fixed" by skipping verification entirely;
 *   <li>comparing signatures with {@code equals}, which leaks the expected value through
 *       timing.
 * </ol>
 *
 * <p>So the SDK does it, takes the RAW body, and compares in constant time.
 */
public final class Webhook {

    private static final Duration DEFAULT_TOLERANCE = Duration.ofMinutes(5);

    // Anything after v1 is ignored, so a later signature version can be added to the header.
    private static final Pattern TIMED_SIGNATURE =
            Pattern.compile("t=([0-9]{1,12}),v1=([0-9a-f]{64})(?:,.*)?");

    private Webhook() {
    }

    /**
     * Verify a delivery and return its decoded payload.
     *
     * <p>{@code payload} must be the raw request body. In a servlet that is the bytes
     * read from {@code request.getInputStream()}; in Spring, declare the handler
     * parameter as {@code @RequestBody byte[]} — never a parsed object re-serialised.
     *
     * <p>NOTE ON REPLAY: this signature covers the body only, so a captured delivery stays
     * valid. {@link #verifyTimed(byte[], String, String)} refuses an old one. With either,
     * record each event's {@code occurrenceId} and ignore repeats: SeatLayer sends an event
     * again when your endpoint did not answer.
     *
     * @throws WebhookVerificationException when the delivery is not from SeatLayer
     */
    public static Map<String, Object> verify(byte[] payload, String signature, String secret) {
        if (secret == null || secret.isBlank()) {
            throw new WebhookVerificationException("A webhook signing secret is required.");
        }
        if (signature == null || signature.isBlank()) {
            throw new WebhookVerificationException("Missing X-SeatLayer-Signature header.");
        }

        int separator = signature.indexOf('=');
        if (separator < 0
                || !"sha256".equals(signature.substring(0, separator))
                || separator == signature.length() - 1) {
            throw new WebhookVerificationException(
                    "Unsupported signature format \"" + signature + "\"; expected \"sha256=<hex>\".");
        }
        return verifiedPayload(payload, "", signature.substring(separator + 1), secret);
    }

    /** Convenience for callers holding the body as a String. */
    public static Map<String, Object> verify(String payload, String signature, String secret) {
        return verify(payload.getBytes(StandardCharsets.UTF_8), signature, secret);
    }

    /**
     * Verify a delivery's timed signature, refuse one sent more than five minutes ago, and
     * return its decoded payload. Call it instead of {@code verify}.
     *
     * @throws WebhookVerificationException when the delivery is not from SeatLayer, or is too old
     * @see #verifyTimed(byte[], String, String, Duration)
     */
    public static Map<String, Object> verifyTimed(
            byte[] payload, String timedSignature, String secret) {
        return verifyTimed(payload, timedSignature, secret, DEFAULT_TOLERANCE);
    }

    /** Convenience for callers holding the body as a String. */
    public static Map<String, Object> verifyTimed(
            String payload, String timedSignature, String secret) {
        return verifyTimed(payload.getBytes(StandardCharsets.UTF_8), timedSignature, secret);
    }

    /**
     * Verify a delivery's timed signature, refuse one sent too long ago, and return its decoded
     * payload.
     *
     * <p>Someone who captured a delivery cannot send it again later. A retry by SeatLayer is
     * signed anew, so it passes; still record each event's {@code occurrenceId} and ignore
     * repeats.
     *
     * @param payload the raw request body, as for {@code verify}
     * @param timedSignature the {@code X-SeatLayer-Timed-Signature} header, which every delivery
     *     carries
     * @param secret the signing secret from webhook creation
     * @param tolerance how far the delivery's time may be from your server's clock
     * @return the decoded payload
     * @throws WebhookVerificationException when the delivery is not from SeatLayer, or is too old
     */
    public static Map<String, Object> verifyTimed(
            byte[] payload, String timedSignature, String secret, Duration tolerance) {
        if (secret == null || secret.isBlank()) {
            throw new WebhookVerificationException("A webhook signing secret is required.");
        }
        if (timedSignature == null || timedSignature.isBlank()) {
            throw new WebhookVerificationException("Missing X-SeatLayer-Timed-Signature header.");
        }

        Matcher match = TIMED_SIGNATURE.matcher(timedSignature);
        if (!match.matches()) {
            throw new WebhookVerificationException(
                    "Unsupported signature format \"" + timedSignature
                            + "\"; expected \"t=<unix seconds>,v1=<hex>\".");
        }
        String sentAt = match.group(1);
        Map<String, Object> event = verifiedPayload(payload, sentAt + ".", match.group(2), secret);

        long age = Math.abs(System.currentTimeMillis() - Long.parseLong(sentAt) * 1000);
        if (age > tolerance.toMillis()) {
            throw new WebhookVerificationException(
                    "The delivery was sent more than " + tolerance.toSeconds()
                            + " seconds from this server's clock.");
        }
        return event;
    }

    /** The decoded payload, once {@code provided} is the HMAC of {@code prefix} and it. */
    private static Map<String, Object> verifiedPayload(
            byte[] payload, String prefix, String provided, String secret) {
        String expected = hmacSha256Hex(secret, prefix.getBytes(StandardCharsets.UTF_8), payload);
        // MessageDigest.isEqual is constant time and handles a length mismatch without
        // leaking which of the two failures occurred.
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
            throw new WebhookVerificationException("Webhook signature did not match.");
        }

        try {
            return Json.readObject(new String(payload, StandardCharsets.UTF_8));
        } catch (RuntimeException error) {
            throw new WebhookVerificationException(
                    "Signature verified but the body is not valid JSON: " + error.getMessage());
        }
    }

    private static String hmacSha256Hex(String secret, byte[] prefix, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(prefix);
            byte[] digest = mac.doFinal(payload);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (java.security.GeneralSecurityException error) {
            throw new IllegalStateException("HmacSHA256 unavailable on this JVM", error);
        }
    }
}
