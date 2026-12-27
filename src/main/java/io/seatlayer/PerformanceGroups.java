package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.List;
import java.util.Map;

/**
 * Fixed multi-performance runs, trusted hold inspection, and host-authorized booking.
 *
 * <p>This is a secret-key resource. Pass only the one-time token returned from
 * {@link #createBuyerAccessSession(String, String, boolean)} to PerformanceGroupPicker in a browser.
 */
public final class PerformanceGroups {

    private final SeatLayerHttpClient http;

    PerformanceGroups(SeatLayerHttpClient http) {
        this.http = http;
    }

    private static String path(String performanceGroupKey, String suffix) {
        return "/v1/performance-groups/" + encode(performanceGroupKey) + suffix;
    }

    public Map<String, Object> list() {
        return http.get("/v1/performance-groups");
    }

    public Map<String, Object> list(
            String workspaceId, String externalRef, String state, Integer limit, String cursor) {
        return http.get(
                "/v1/performance-groups",
                body(
                        "workspaceId", workspaceId,
                        "externalRef", externalRef,
                        "state", state,
                        "limit", limit,
                        "cursor", cursor));
    }

    /** Create a draft run with exact idempotency replay. */
    public Map<String, Object> create(String name, List<String> eventKeys) {
        return create(name, eventKeys, null, null);
    }

    public Map<String, Object> create(
            String name, List<String> eventKeys, String externalRef, String idempotencyKey) {
        return http.postWithHeaderReplay(
                "/v1/performance-groups",
                body("name", name, "eventKeys", eventKeys, "externalRef", externalRef),
                idempotencyKey);
    }

    /**
     * Creates a draft run with the full request.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param params the request body: {@code name} and {@code eventKeys}, and optionally
     *     {@code externalRef}, {@code inclusionMode} ({@code fixed}, the default, sells the whole run;
     *     with {@code flexible_dates} a buyer chooses some of the dates), {@code selectionMode}
     *     ({@code same_seat} on every date, or {@code per_performance}), {@code audience}
     *     ({@code private}, {@code unlisted} or {@code public}) and {@code checkoutMode}
     *     ({@code seatlayer}: SeatLayer checkout sells it; or {@code integrator})
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> create(Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay("/v1/performance-groups", params, idempotencyKey);
    }

    public Map<String, Object> retrieve(String performanceGroupKey) {
        return http.get(path(performanceGroupKey, ""));
    }

    /**
     * Updates a performance group's name and sales settings.
     *
     * <p>The expected revision stops two writers overwriting each other. {@code selectionMode} is
     * {@code same_seat} or {@code per_performance}. {@code audience} is {@code private},
     * {@code unlisted} or {@code public}. {@code salesState} is {@code closed}, {@code open} or
     * {@code paused}. {@code checkoutMode} is {@code seatlayer} or {@code integrator}. Pass
     * {@code null} for {@code externalRef} or {@code checkoutMode} to clear it. {@code Map.of}
     * takes no null values; use a {@code HashMap} for them.
     *
     * <p>Single attempt.
     *
     * @param performanceGroupKey the performance group key
     * @param params the request body: {@code expectedRevision}, and optionally {@code name},
     *     {@code externalRef}, {@code selectionMode}, {@code audience}, {@code salesState} and
     *     {@code checkoutMode}
     * @return the decoded response
     */
    public Map<String, Object> update(String performanceGroupKey, Map<String, Object> params) {
        return http.patch(path(performanceGroupKey, ""), params);
    }

    /** Delete a draft only; activated runs remain available for audit. */
    public void delete(String performanceGroupKey) {
        http.delete(path(performanceGroupKey, ""));
    }

    /** Start activation. Poll retrieveLifecycle when the returned operation is not terminal. */
    public Map<String, Object> activate(String performanceGroupKey, int expectedRevision) {
        return http.post(path(performanceGroupKey, "/activate"), body("expectedRevision", expectedRevision));
    }

    /** Stop new group sales. Poll retrieveLifecycle until the close becomes terminal. */
    public Map<String, Object> close(String performanceGroupKey, int expectedRevision) {
        return http.post(path(performanceGroupKey, "/close"), body("expectedRevision", expectedRevision));
    }

    public Map<String, Object> retrieveLifecycle(String performanceGroupKey, String operationId) {
        return http.get(path(performanceGroupKey, "/lifecycle/" + encode(operationId)));
    }

    /**
     * Reveal one origin-bound browser bearer. This call is deliberately single-attempt.
     */
    public Map<String, Object> createBuyerAccessSession(
            String performanceGroupKey, String allowedOrigin, boolean includePublic) {
        return createBuyerAccessSession(
                performanceGroupKey, allowedOrigin, includePublic, null, null, null, null, null);
    }

    public Map<String, Object> createBuyerAccessSession(
            String performanceGroupKey,
            String allowedOrigin,
            boolean includePublic,
            Map<String, List<String>> channelIdsByEvent,
            Integer expiresInSeconds,
            Integer maxQuantity,
            String buyerRef,
            String partnerRef) {
        return http.post(
                path(performanceGroupKey, "/buyer-access-sessions"),
                body(
                        "allowedOrigin", allowedOrigin,
                        "includePublic", includePublic,
                        "channelIdsByEvent", channelIdsByEvent,
                        "expiresInSeconds", expiresInSeconds,
                        "maxQuantity", maxQuantity,
                        "buyerRef", buyerRef,
                        "partnerRef", partnerRef));
    }

    public Map<String, Object> listBuyerAccessSessions(String performanceGroupKey) {
        return listBuyerAccessSessions(performanceGroupKey, null);
    }

    public Map<String, Object> listBuyerAccessSessions(String performanceGroupKey, Integer limit) {
        return http.get(path(performanceGroupKey, "/buyer-access-sessions"), body("limit", limit));
    }

    public Map<String, Object> revokeBuyerAccessSession(String performanceGroupKey, String sessionId) {
        return http.delete(path(performanceGroupKey, "/buyer-access-sessions/" + encode(sessionId)));
    }

    public Map<String, Object> retrieveHold(String performanceGroupKey, String operationId) {
        return http.get(path(performanceGroupKey, "/holds/" + encode(operationId)));
    }

    /**
     * Books a committed group hold after your payment.
     *
     * <p>{@code bookActionId} names the booking, so the SDK sends it again after a lost answer and
     * it is made once. Keep both ids for a call of your own later, and poll {@code retrieveBooking}
     * while the returned booking is pending.
     */
    public Map<String, Object> bookHold(
            String performanceGroupKey, String operationId, String bookActionId, String bookingRef) {
        return http.postSafeToRepeat(
                path(performanceGroupKey, "/holds/" + encode(operationId) + "/book"),
                body("bookActionId", bookActionId, "bookingRef", bookingRef),
                null).body();
    }

    public Map<String, Object> retrieveBooking(String performanceGroupKey, String actionId) {
        return http.get(path(performanceGroupKey, "/bookings/" + encode(actionId)));
    }
}
