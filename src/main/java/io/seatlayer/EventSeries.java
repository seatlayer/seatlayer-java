package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.Map;

/**
 * Event series: many dated events planned from one schedule and changed together.
 *
 * <p>A series is addressed by its SeatLayer event key.
 */
public final class EventSeries {

    private final SeatLayerHttpClient http;

    EventSeries(SeatLayerHttpClient http) {
        this.http = http;
    }

    private static String path(String eventKey, String suffix) {
        return "/v1/event-series/" + encode(eventKey) + suffix;
    }

    /**
     * Plans an event series from a schedule, or makes it as a job.
     *
     * <p>Header replay: the same idempotency key is reused on every retry. The API answers
     * 202 when the dates are made as a job. A series from an event that never started and was
     * given up answers {@code 409 create_abandoned} for that key every time: send the request
     * again with a new idempotency key.
     *
     * <p>Every date carries the series name as its name. Give {@code name} and {@code chartKey},
     * or {@code fromEventKey}: an event you already set up becomes the first date under its own
     * key, and every other date is a copy of it (floor plan, prices, checkout, poster and its own
     * seat blocks, none of its orders, holds or sales). The series takes the event's name, zone
     * and floor plan.
     *
     * @param params the request body: {@code name}, {@code chartKey} and {@code schedule}, or
     *     {@code fromEventKey} and {@code schedule}, plus any optional fields such as {@code dryRun}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> createEventSeries(Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay("/v1/event-series", params, idempotencyKey);
    }

    /**
     * Lists the first page of event series.
     *
     * @return the decoded response
     */
    public Map<String, Object> listEventSeries() {
        return listEventSeries(null, null);
    }

    /**
     * Lists event series. Null arguments are not sent.
     *
     * @param limit the page size, or {@code null} for the server default
     * @param cursor the cursor from the previous page, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> listEventSeries(Integer limit, String cursor) {
        return http.get("/v1/event-series", body("limit", limit, "cursor", cursor));
    }

    /**
     * Retrieves an event series, its dates and its job.
     *
     * @param eventKey the series' event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventSeries(String eventKey) {
        return http.get(path(eventKey, ""));
    }

    /**
     * Adds dates to an event series, copied from its first date.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the series' event key
     * @param params the request body: one of {@code schedule}, {@code dates}, or
     *     {@code retryFailed: true} to make again every date that failed to be made (up to 100;
     *     {@code 422 nothing_to_retry} when none did, {@code 409 series_busy} while another change
     *     runs)
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> addEventSeriesDates(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(path(eventKey, "/dates"), params, idempotencyKey);
    }

    /**
     * Changes the name, prices or sales of every upcoming date in the series.
     *
     * <p>{@code prices} takes {@code categories}: only the categories whose price changes (for a
     * tiered category, only the tiers sent). Every price left out keeps each date's own value.
     *
     * <p>{@code sales: "on"} never opens a date its season cancelled: that date is a failed item
     * of the job ({@code season_date_cancelled}), counted in the job's {@code failed} but not in
     * {@code failedDates}, which are the dates that could not be made.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the series' event key
     * @param params the request body: any of {@code name}, {@code prices}, {@code sales},
     *     {@code salesOpenAt} (opens sales on every upcoming date at this time, not together with
     *     {@code sales}; {@code null}, in a map that allows null values, removes it) and
     *     {@code website} ({@code on} or {@code off}: shows the series on your SeatLayer website, or
     *     keeps it off)
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> updateEventSeries(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.mutationWithHeaderReplay("PATCH", path(eventKey, ""), params, idempotencyKey);
    }
}
