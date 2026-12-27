package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Holds, booking, blocking, availability.
 *
 * <p>Two complete flows, both first-class:
 *
 * <pre>
 *   browser holds → retrieveHold for authoritative pricing → charge → book(holdId)
 *   backend books labels directly — box office, phone sales, comps
 * </pre>
 *
 * <p>Never price from what the browser tells you. {@link #retrieveHold} is the
 * authoritative answer, which is why it is a separate call.
 */
public final class Inventory {

    private final SeatLayerHttpClient http;

    Inventory(SeatLayerHttpClient http) {
        this.http = http;
    }

    private String path(String eventKey, String suffix) {
        return "/v1/events/" + encode(eventKey) + suffix;
    }

    /**
     * Every hold carries a key of its own in the body, so a repeat of a try that already held the
     * objects answers with that hold. A hold that replaces another one goes out once: the API
     * cannot recognise its repeat, because the first one ended the old hold.
     */
    private Map<String, Object> sendHold(String path, Map<String, Object> request, String idempotencyKey) {
        if (request.get("replaceHoldId") != null) {
            return http.post(path, request, idempotencyKey);
        }
        Map<String, Object> keyed = new LinkedHashMap<>(request);
        keyed.putIfAbsent("idempotencyKey", UUID.randomUUID().toString());
        return http.postSafeToRepeat(path, keyed, idempotencyKey).body();
    }

    /**
     * A booking is made once per booking reference, however often it arrives. When a try before
     * this answer already made it, {@code booked} still names its objects.
     */
    private Map<String, Object> sendBooking(String path, Map<String, Object> request, String idempotencyKey) {
        SeatLayerHttpClient.Answer answer = http.postSafeToRepeat(path, request, idempotencyKey);
        if (!answer.isRepeated() || !(answer.body().get("alreadyBooked") instanceof List<?> alreadyBooked)) {
            return answer.body();
        }
        List<Object> booked = new ArrayList<>();
        if (answer.body().get("booked") instanceof List<?> now) {
            booked.addAll(now);
        }
        booked.addAll(alreadyBooked);
        Map<String, Object> result = new LinkedHashMap<>(answer.body());
        result.put("booked", booked);
        return result;
    }

    public Map<String, Object> hold(String eventKey, List<String> labels) {
        return sendHold(path(eventKey, "/hold"), body("labels", labels), null);
    }

    /** Full hold request, including selections and replacement-hold semantics. */
    public Map<String, Object> hold(String eventKey, Map<String, Object> request) {
        return sendHold(path(eventKey, "/hold"), request, null);
    }

    public Map<String, Object> hold(String eventKey, List<String> labels, Long ttlMs, String idempotencyKey) {
        return sendHold(path(eventKey, "/hold"), body("labels", labels, "ttlMs", ttlMs), idempotencyKey);
    }

    public Map<String, Object> hold(
            String eventKey,
            List<String> labels,
            Long ttlMs,
            String idempotencyKey,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason) {
        return sendHold(
                path(eventKey, "/hold"),
                body(
                        "labels", labels,
                        "ttlMs", ttlMs,
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason),
                idempotencyKey);
    }

    /**
     * Ask us to pick the best free objects and hold them.
     *
     * <p>The picker is the one the buyer widget uses, so a phone order and a web order
     * get the same answer for the same inventory. A qty above the server cap is clamped,
     * not rejected.
     */
    public Map<String, Object> holdBestAvailable(String eventKey, int qty) {
        return sendHold(path(eventKey, "/best-available"), body("qty", qty), null);
    }

    public Map<String, Object> holdBestAvailable(
            String eventKey, int qty, String categoryKey, String zoneId, Long ttlMs, String idempotencyKey) {
        return sendHold(
                path(eventKey, "/best-available"),
                body("qty", qty, "categoryKey", categoryKey, "zoneId", zoneId, "ttlMs", ttlMs),
                idempotencyKey);
    }

    public Map<String, Object> holdBestAvailable(
            String eventKey,
            int qty,
            String categoryKey,
            String zoneId,
            Long ttlMs,
            String idempotencyKey,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason) {
        return sendHold(
                path(eventKey, "/best-available"),
                body(
                        "qty", qty,
                        "categoryKey", categoryKey,
                        "zoneId", zoneId,
                        "ttlMs", ttlMs,
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason),
                idempotencyKey);
    }

    /**
     * Picks and holds with the full request.
     *
     * @param eventKey the event key
     * @param request the request body: {@code qty}, and optionally {@code categoryKey},
     *     {@code zoneId}, {@code nearLabels} (picks objects close to these ones: 1 to 10 labels),
     *     {@code preferAisle} (starts from the aisle), {@code accessibility} (only objects with at
     *     least one of these needs, such as {@code wheelchair}), {@code ttlMs}, {@code channelIds},
     *     {@code ignoreChannelRestrictions} and {@code reason}
     * @param idempotencyKey a caller key forwarded to the API, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> holdBestAvailable(
            String eventKey, Map<String, Object> request, String idempotencyKey) {
        return sendHold(path(eventKey, "/best-available"), request, idempotencyKey);
    }

    /**
     * Pick and book in one call — the box-office shape.
     *
     * <p>Prefer this over hold-then-book when payment is already taken: a failure between
     * two calls would strand inventory until the TTL expired.
     */
    public Map<String, Object> bookBestAvailable(String eventKey, int qty, String bookingRef) {
        return http.post(
                path(eventKey, "/best-available-book"), body("qty", qty, "bookingRef", bookingRef(bookingRef)));
    }

    public Map<String, Object> bookBestAvailable(
            String eventKey, int qty, String bookingRef, String categoryKey, String zoneId, String idempotencyKey) {
        return http.post(
                path(eventKey, "/best-available-book"),
                body("qty", qty, "bookingRef", bookingRef(bookingRef), "categoryKey", categoryKey, "zoneId", zoneId),
                idempotencyKey);
    }

    public Map<String, Object> bookBestAvailable(
            String eventKey,
            int qty,
            String bookingRef,
            String categoryKey,
            String zoneId,
            String idempotencyKey,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason) {
        return http.post(
                path(eventKey, "/best-available-book"),
                body(
                        "qty", qty,
                        "bookingRef", bookingRef(bookingRef),
                        "categoryKey", categoryKey,
                        "zoneId", zoneId,
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason),
                idempotencyKey);
    }

    /**
     * Picks and books with the full request.
     *
     * <p>Single attempt.
     *
     * @param eventKey the event key
     * @param request the request body: {@code qty} and {@code bookingRef}, and optionally
     *     {@code categoryKey}, {@code zoneId}, {@code nearLabels} (picks objects close to these ones:
     *     1 to 10 labels), {@code preferAisle} (starts from the aisle), {@code accessibility} (only
     *     objects with at least one of these needs, such as {@code wheelchair}), {@code channelIds},
     *     {@code ignoreChannelRestrictions} and {@code reason}
     * @param idempotencyKey a caller key forwarded to the API, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> bookBestAvailable(
            String eventKey, Map<String, Object> request, String idempotencyKey) {
        return http.post(
                path(eventKey, "/best-available-book"), withBookingRef(request), idempotencyKey);
    }

    /**
     * Push an active hold's expiry out by a fresh window before it lapses.
     *
     * <p>Use this rather than release-and-re-hold when an order takes longer than the
     * checkout window — invoiced sales, a phone order on hold. Releasing first hands the
     * seats to whoever is racing for them in between. A hold that is gone, expired, or at
     * its renewal cap answers 409 {@code cannot_extend}.
     */
    public Map<String, Object> extendHold(String eventKey, String holdId) {
        return http.post(path(eventKey, "/extend"), body("holdId", holdId));
    }

    public Map<String, Object> extendHold(String eventKey, String holdId, Long ttlMs) {
        return http.post(path(eventKey, "/extend"), body("holdId", holdId, "ttlMs", ttlMs));
    }

    public Map<String, Object> extendHold(
            String eventKey,
            String holdId,
            Long ttlMs,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason) {
        return http.post(
                path(eventKey, "/extend"),
                body(
                        "holdId", holdId,
                        "ttlMs", ttlMs,
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason));
    }

    /** Authoritative items and prices. Charge from this, not the browser. */
    public Map<String, Object> retrieveHold(String eventKey, String holdId) {
        return http.get(path(eventKey, "/holds/" + encode(holdId)));
    }

    /**
     * Free held objects before the TTL expires.
     *
     * <p>Releasing the same hold again changes nothing. After a try whose answer got lost,
     * {@code released} can be empty.
     */
    public Map<String, Object> release(String eventKey, List<String> labels, String holdId) {
        return http.postSafeToRepeat(path(eventKey, "/release"), body("labels", labels, "holdId", holdId), null)
                .body();
    }

    public Map<String, Object> book(String eventKey, String holdId, String bookingRef) {
        return sendBooking(path(eventKey, "/book"), body("holdId", holdId, "bookingRef", bookingRef(bookingRef)), null);
    }

    /**
     * Full book request, including optional labels beside a hold id. To book seats set aside with
     * {@link #blockBestAvailable}, send their {@code blockRef} with {@code labels} and without
     * {@code holdId}.
     */
    public Map<String, Object> book(String eventKey, Map<String, Object> request) {
        return sendBooking(path(eventKey, "/book"), withBookingRef(request), null);
    }

    private static Map<String, Object> withBookingRef(Map<String, Object> request) {
        Map<String, Object> normalized = new LinkedHashMap<>(request);
        normalized.put("bookingRef", bookingRef((String) request.get("bookingRef")));
        return normalized;
    }

    public Map<String, Object> book(
            String eventKey,
            String holdId,
            String bookingRef,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason,
            String idempotencyKey) {
        return sendBooking(
                path(eventKey, "/book"),
                body(
                        "holdId", holdId,
                        "bookingRef", bookingRef(bookingRef),
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason),
                idempotencyKey);
    }

    public Map<String, Object> bookLabels(String eventKey, List<String> labels, String bookingRef) {
        return sendBooking(path(eventKey, "/book"), body("labels", labels, "bookingRef", bookingRef(bookingRef)), null);
    }

    public Map<String, Object> bookLabels(
            String eventKey,
            List<String> labels,
            String bookingRef,
            List<String> channelIds,
            Boolean ignoreChannelRestrictions,
            String reason,
            String idempotencyKey) {
        return sendBooking(
                path(eventKey, "/book"),
                body(
                        "labels", labels,
                        "bookingRef", bookingRef(bookingRef),
                        "channelIds", channelIds,
                        "ignoreChannelRestrictions", ignoreChannelRestrictions,
                        "reason", reason),
                idempotencyKey);
    }

    public Map<String, Object> boxOfficeBook(String eventKey, List<String> labels, String bookingRef) {
        return sendBooking(
                path(eventKey, "/box-book"), body("labels", labels, "bookingRef", bookingRef(bookingRef)), null);
    }

    /** Reverse a booking. Requires a key with cancel authority. */
    public Map<String, Object> unbook(String eventKey, List<String> labels, String bookingRef) {
        return http.post(
                path(eventKey, "/unbook"), body("labels", labels, "bookingRef", bookingRef(bookingRef)));
    }

    /** Hold inventory back from sale (house seats, production holds). */
    public Map<String, Object> block(String eventKey, List<String> labels) {
        return http.post(path(eventKey, "/block"), body("labels", labels));
    }

    public Map<String, Object> block(String eventKey, List<String> labels, Long releaseAt) {
        return block(eventKey, labels, releaseAt, null);
    }

    /**
     * Hold inventory back from sale, with a reason kept in the event's log.
     *
     * @param eventKey the event key
     * @param labels the object labels
     * @param releaseAt when the block ends, in epoch milliseconds, or {@code null} for never
     * @param reason the reason, up to 280 characters, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> block(
            String eventKey, List<String> labels, Long releaseAt, String reason) {
        return http.post(
                path(eventKey, "/block"),
                body("labels", labels, "releaseAt", releaseAt, "reason", reason));
    }

    public Map<String, Object> unblock(String eventKey, List<String> labels) {
        return http.post(path(eventKey, "/unblock"), body("labels", labels));
    }

    public Map<String, Object> unblockAll(String eventKey) {
        return http.post(path(eventKey, "/unblock-all"));
    }

    /**
     * Picks the best free objects and blocks them until a set time.
     *
     * <p>Times are epoch milliseconds. Send the same {@code blockRef} with the labels to book these
     * seats later.
     *
     * <p>Single attempt.
     *
     * @param eventKey the event key
     * @param params the request body: {@code qty}, {@code releaseAt} and {@code blockRef}, and
     *     optionally {@code categoryKey}, {@code zoneId}, {@code nearLabels}, {@code preferAisle},
     *     {@code accessibility} (only objects with at least one of these needs, such as
     *     {@code wheelchair}), {@code channelIds}, {@code ignoreChannelRestrictions} and
     *     {@code reason}
     * @return the decoded response
     */
    public Map<String, Object> blockBestAvailable(String eventKey, Map<String, Object> params) {
        return http.post(path(eventKey, "/best-available-block"), params);
    }

    public Map<String, Object> retrieveAvailability(String eventKey) {
        return http.get(path(eventKey, "/availability"));
    }

    public Map<String, Object> updateAvailability(String eventKey, Map<String, Object> rules) {
        return http.post(path(eventKey, "/availability"), body("rules", rules));
    }

    /** One page of booking lifecycle records, newest first. */
    public Map<String, Object> listBookings(
            String eventKey, String query, String state, Integer limit, String cursor) {
        return http.get(
                path(eventKey, "/bookings"),
                body("q", query, "state", state, "limit", limit, "cursor", cursor));
    }

    /**
     * One page of booking lifecycle records, newest first, with every filter.
     *
     * @param eventKey the event key
     * @param filters any of {@code q}, {@code state}, {@code channel} (a sales channel's id, or
     *     {@code public} for seats sold with no channel), {@code from} and {@code to} (booked at or
     *     after, and before, in epoch milliseconds), {@code limit} and {@code cursor}
     * @return the decoded response
     */
    public Map<String, Object> listBookings(String eventKey, Map<String, Object> filters) {
        return http.get(path(eventKey, "/bookings"), filters);
    }

    /** Retrieves a booking lifecycle by its stable reference. */
    public Map<String, Object> retrieveBooking(String eventKey, String bookingRef) {
        return http.get(path(eventKey, "/bookings/" + encode(bookingRef(bookingRef))));
    }

    /**
     * Puts booked objects up for resale.
     *
     * <p>Single attempt.
     *
     * @param eventKey the event key
     * @param params the request body: {@code objects}, and optionally {@code listingId}
     * @return the decoded response
     */
    public Map<String, Object> putUpForResale(String eventKey, Map<String, Object> params) {
        return http.put(path(eventKey, "/actions/put-up-for-resale"), params);
    }

    /**
     * Takes objects off the resale market.
     *
     * <p>Single attempt.
     *
     * @param eventKey the event key
     * @param objects object labels: 1 to 500
     * @return the decoded response
     */
    public Map<String, Object> removeFromResale(String eventKey, List<String> objects) {
        return http.put(path(eventKey, "/actions/remove-from-resale"), body("objects", objects));
    }

    /**
     * Lists the objects on the resale market now.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listResaleListings(String eventKey) {
        return http.get(path(eventKey, "/resale-listings"));
    }

    /**
     * Counts the resale market, and the seats resold since a time.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveResaleSummary(String eventKey) {
        return retrieveResaleSummary(eventKey, null);
    }

    /**
     * Counts the resale market, and the seats resold since a time.
     *
     * <p>Times are epoch milliseconds.
     *
     * @param eventKey the event key
     * @param since count seats resold at or after this time, in epoch milliseconds. Defaults to the
     *     last 24 hours, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> retrieveResaleSummary(String eventKey, Long since) {
        return http.get(path(eventKey, "/resale-summary"), body("since", since));
    }

    /**
     * Lists booking and cancellation activity after a checkpoint, oldest first.
     *
     * <p>Keep the {@code checkpoint} of one answer and send it as {@code after} the next time to
     * read only what is new.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listBookingChanges(String eventKey) {
        return listBookingChanges(eventKey, null, null);
    }

    /**
     * Lists booking and cancellation activity after a checkpoint, oldest first.
     *
     * <p>Keep the {@code checkpoint} of one answer and send it as {@code after} the next time to
     * read only what is new.
     *
     * @param eventKey the event key
     * @param after the {@code checkpoint} or {@code nextAfter} of an earlier answer, or
     *     {@code null}
     * @param limit page size, capped at 200, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> listBookingChanges(String eventKey, Long after, Integer limit) {
        return http.get(path(eventKey, "/booking-changes"), body("after", after, "limit", limit));
    }

    private static String bookingRef(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(
                    "bookingRef is required and must be a non-empty stable reference");
        }
        return normalized;
    }
}
