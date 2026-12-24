package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Event lifecycle, metadata, reports. */
public final class Events {

    private final SeatLayerHttpClient http;

    Events(SeatLayerHttpClient http) {
        this.http = http;
    }

    /**
     * One page of events.
     *
     * <p>Live availability counts cost one round-trip per event server-side. They are on
     * by default because most callers of a single page want them; turn them off when
     * paging a whole catalogue, where you almost certainly do not.
     */
    public Page<Map<String, Object>> list(EventListOptions options) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("workspaceId", options.workspaceId());
        query.put("externalRef", options.externalRef());
        query.put("limit", options.limit());
        query.put("cursor", options.cursor());
        if (!options.counts()) {
            query.put("counts", "0");
        }
        query.put("seriesKey", options.seriesKey());
        return Page.of(http.get("/v1/events", query), "events");
    }

    public Page<Map<String, Object>> list() {
        return list(EventListOptions.builder().build());
    }

    /**
     * Every event, paging transparently. Counts default off here — you are walking the
     * whole list, so per-event availability is rarely what you want and always what it
     * costs.
     */
    public Iterable<Map<String, Object>> listAll(EventListOptions options) {
        return Page.paginate(cursor -> list(options.withCursor(cursor)));
    }

    public Iterable<Map<String, Object>> listAll() {
        return listAll(EventListOptions.builder().counts(false).build());
    }

    public Map<String, Object> create(String chartId) {
        return http.postWithHeaderReplay("/v1/events", body("chartId", chartId));
    }

    public Map<String, Object> create(String chartId, String name) {
        return http.postWithHeaderReplay("/v1/events", body("chartId", chartId, "name", name));
    }

    public Map<String, Object> create(String chartId, String name, EventHostingRegion region) {
        return http.postWithHeaderReplay(
                "/v1/events", body("chartId", chartId, "name", name, "region", region.value()));
    }

    /** Creates an event with the full request; see {@link #create(Map, String)}. */
    public Map<String, Object> create(Map<String, Object> params) {
        return http.postWithHeaderReplay("/v1/events", params);
    }

    /**
     * Creates an event with the full request.
     *
     * <p>With {@code buyerCheckout: "seatlayer"} SeatLayer checkout takes the payment, and with
     * {@code bookingMode: "free"} nobody pays: both start the event in setup, with sales closed.
     * Without them your server books the seats, and the event is live at once.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param params the request body: {@code chartId}, and optionally {@code name}, {@code slug},
     *     {@code startsAt}, {@code endsAt}, {@code timezone}, {@code venue}, {@code externalRef},
     *     {@code currency}, {@code description}, {@code locale}, {@code posterAssetId},
     *     {@code region}, {@code salesCloseAt} (stops online sales), {@code autoEndAt} (ends the
     *     event), {@code buyerCheckout} ({@code seatlayer} or {@code integrator}),
     *     {@code bookingMode} ({@code paid} or {@code free}) and {@code whoCanBook} ({@code anyone},
     *     {@code guests} or {@code both}: guests first, then everyone; the last two need SeatLayer
     *     checkout or free bookings, else {@code 422 who_can_book_needs_seatlayer_checkout})
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> create(Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay("/v1/events", params, idempotencyKey);
    }

    public Map<String, Object> retrieve(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey));
    }

    /** Reads the Event's exact immutable configuration binding and audit history. */
    public Map<String, Object> retrieveConfigurationBinding(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/event-configuration");
    }

    /**
     * Binds an exact published configuration version, or passes {@code null} to detach.
     *
     * <p>This compare-and-set mutation remains single-attempt because the public operation
     * does not promise exact response replay.
     */
    public Map<String, Object> updateConfigurationBinding(
            String eventKey, long expectedRevision, Map<String, ?> configuration) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("expectedRevision", expectedRevision);
        // Null is meaningful here: it detaches the existing binding and must not
        // be dropped by the optional-field body helper.
        request.put("configuration", configuration);
        return http.put(
                "/v1/events/" + encode(eventKey) + "/event-configuration",
                request);
    }

    /**
     * Changes an event. Only the fields you give change; {@code null}, in a map that allows null
     * values, clears one that can be empty.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param fields any of {@code name}, {@code description}, {@code startsAt}, {@code endsAt},
     *     {@code doorsAt}, {@code timezone}, {@code venue}, {@code currency}, {@code locale} and
     *     {@code externalRef}; the sale times {@code salesOpenAt}, {@code salesCloseAt} and
     *     {@code autoEndAt}; {@code sectionStates}; the limits {@code maxTicketsPerOrder},
     *     {@code maxTicketsPerBuyer} and {@code membersOnly}; and for guest lists
     *     {@code whoCanBook}, {@code seatChoice}, {@code guestLinks}, {@code parties},
     *     {@code teamSeats}, {@code guestDates} and {@code guestInstructions}.
     *     {@code expectedEventRevision} refuses the change with {@code 409 event_revision_conflict}
     *     when someone else changed the event first. {@code notifyBuyers: true} emails ticket
     *     holders about a new time or venue
     * @return the decoded response
     */
    public Map<String, Object> update(String eventKey, Map<String, Object> fields) {
        return http.patch("/v1/events/" + encode(eventKey), fields);
    }

    public Map<String, Object> delete(String eventKey) {
        return http.delete("/v1/events/" + encode(eventKey));
    }

    /** Upload raw PNG, JPEG, or WebP poster bytes (maximum 5 MiB). */
    public Map<String, Object> updatePoster(String eventKey, byte[] bytes, String contentType) {
        return http.putBinary("/v1/events/" + encode(eventKey) + "/poster", bytes, contentType);
    }

    public Map<String, Object> deletePoster(String eventKey) {
        return http.delete("/v1/events/" + encode(eventKey) + "/poster");
    }

    /** Move a live event onto the latest published version of its chart. */
    public Map<String, Object> updateChart(String eventKey) {
        return updateChart(eventKey, null, null);
    }

    public Map<String, Object> updateChart(
            String eventKey, Boolean acknowledgeDroppedAssignments, String reason) {
        return http.post(
                "/v1/events/" + encode(eventKey) + "/update-chart",
                body(
                        "acknowledgeDroppedAssignments", acknowledgeDroppedAssignments,
                        "reason", reason));
    }

    /** Stop buyer sales. Existing holds keep their TTL. */
    public Map<String, Object> close(String eventKey) {
        return http.post("/v1/events/" + encode(eventKey) + "/close");
    }

    /**
     * Opens a paused event's sales again. A date its season cancelled never opens again:
     * {@code 409 season_date_cancelled}.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> reopen(String eventKey) {
        return http.post("/v1/events/" + encode(eventKey) + "/reopen");
    }

    public Map<String, Object> archive(String eventKey) {
        return http.post("/v1/events/" + encode(eventKey) + "/archive");
    }

    /**
     * Restores an archived event.
     *
     * <p>Buyer sales stay paused until you open them again.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> unarchive(String eventKey) {
        return http.post("/v1/events/" + encode(eventKey) + "/unarchive");
    }

    /**
     * Ends an event: no more sales anywhere, the box office included.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> end(String eventKey) {
        return http.post("/v1/events/" + encode(eventKey) + "/end");
    }

    /**
     * Copies an event and its settings, and optionally its blocked seats and channels.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> copy(String eventKey) {
        return copy(eventKey, null, null);
    }

    /**
     * Copies an event and its settings, and optionally its blocked seats and channels.
     *
     * <p>Times are epoch milliseconds. Pass {@code null} for {@code startsAt} to leave the copy
     * without a start. {@code Map.of} takes no null values; use a {@code HashMap} for them.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: any of {@code name}, {@code slug}, {@code startsAt},
     *     {@code copyBlocks} and {@code copyChannels}; or {@code null}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> copy(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(
                "/v1/events/" + encode(eventKey) + "/duplicate", params, idempotencyKey);
    }

    public Map<String, Object> retrieveHoldTtl(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/hold-ttl");
    }

    public Map<String, Object> updateHoldTtl(String eventKey, Long holdTtlMs) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("holdTtlMs", holdTtlMs);
        return http.post("/v1/events/" + encode(eventKey) + "/hold-ttl", request);
    }

    /** Lists the event's ticket releases, including current quota consumption. */
    public Map<String, Object> listTicketReleases(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/releases");
    }

    /**
     * Replaces the event's complete, ordered ticket-release list.
     *
     * <p>Each map is a release input. Do not send response-only fields such as
     * {@code position}, {@code soldOutAt}, {@code consumed}, or {@code remaining}; the server
     * derives those from the ordered replacement and live inventory.
     */
    public Map<String, Object> updateTicketReleases(
            String eventKey, List<? extends Map<String, ?>> releases) {
        return http.put(
                "/v1/events/" + encode(eventKey) + "/releases",
                body("releases", releases));
    }

    /** Ends one ticket release immediately. This mutation is intentionally single-attempt. */
    public Map<String, Object> closeTicketRelease(String eventKey, String releaseId) {
        return http.post(
                "/v1/events/" + encode(eventKey) + "/releases/" + encode(releaseId) + "/close");
    }

    public Map<String, Object> retrieveReport(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/report");
    }

    public Map<String, Object> retrieveLog(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/log");
    }

    public Map<String, Object> retrieveLog(String eventKey, Integer limit, Long before) {
        return http.get(
                "/v1/events/" + encode(eventKey) + "/log",
                body("limit", limit, "before", before));
    }

    /**
     * Retrieves who takes payment for the event, and what blocks a change.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventBuyerCheckout(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/buyer-checkout");
    }

    /**
     * Chooses SeatLayer checkout or your own checkout for the event.
     *
     * <p>Single attempt; the {@code expectedRevision} compare-and-set makes a repeat safe to
     * reconcile.
     *
     * @param eventKey the event key
     * @param params the request body: {@code buyerCheckout} and {@code expectedRevision}
     * @return the decoded response
     */
    public Map<String, Object> replaceEventBuyerCheckout(String eventKey, Map<String, Object> params) {
        return http.put("/v1/events/" + encode(eventKey) + "/buyer-checkout", params);
    }

    /**
     * Retrieves the event's payment gateway and the gateways it could use.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventPaymentGateway(String eventKey) {
        return retrieveEventPaymentGateway(eventKey, null);
    }

    /**
     * Retrieves the event's payment gateway and the gateways it could use.
     *
     * @param eventKey the event key
     * @param currency check the options against this currency instead of the event's, or
     *     {@code null}
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventPaymentGateway(String eventKey, String currency) {
        return http.get(
                "/v1/events/" + encode(eventKey) + "/payment-gateway", body("currency", currency));
    }

    /**
     * Replaces the event's payment gateway, sending no request body.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> replaceEventPaymentGateway(String eventKey) {
        return replaceEventPaymentGateway(eventKey, null);
    }

    /**
     * Assigns one of the organization's connected payment gateways to the event.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the optional request body ({@code connectionId}, {@code provider}), or
     *     {@code null}
     * @return the decoded response
     */
    public Map<String, Object> replaceEventPaymentGateway(String eventKey, Map<String, Object> params) {
        return http.put("/v1/events/" + encode(eventKey) + "/payment-gateway", params);
    }

    /**
     * Retrieves what the event still needs before its next sales step.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventSalesReadiness(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/sales/readiness");
    }

    /**
     * Records a test order as the event's sales preflight.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code orderId}
     * @return the decoded response
     */
    public Map<String, Object> preflightEventSales(String eventKey, Map<String, Object> params) {
        return http.post("/v1/events/" + encode(eventKey) + "/sales/preflight", params);
    }

    /**
     * Moves the event's sales to testable, live, paused or ended. A date its season cancelled
     * never opens again: moving it to {@code testable} or {@code live} answers
     * {@code 409 season_date_cancelled}.
     *
     * <p>Single attempt; the {@code expectedRevision} compare-and-set makes a repeat safe to
     * reconcile.
     *
     * @param eventKey the event key
     * @param params the request body: {@code to} and {@code expectedRevision}, and optionally
     *     {@code reason}
     * @return the decoded response
     */
    public Map<String, Object> transitionEventSales(String eventKey, Map<String, Object> params) {
        return http.post("/v1/events/" + encode(eventKey) + "/sales/transition", params);
    }

    /**
     * Retrieves the event's booking fee.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventBookingFee(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/booking-fee");
    }

    /**
     * Sets or clears the event's booking fee.
     *
     * <p>Single attempt, never retried automatically. To clear the fee, send
     * {@code bookingFeeMinor} as {@code null} in a map that allows null values.
     *
     * <p>A {@code bookingFeeRule} makes the fee depend on the price or the ticket type, with
     * {@code bookingFeeMinor} as its fixed part. It takes any of {@code percentBp} (basis points:
     * 500 is 5%), {@code lowestMinor}, {@code highestMinor} and {@code types}, a list of
     * {@code categoryKey}, {@code tierId}, {@code fixedMinor} and {@code percentBp}. Send it as
     * {@code null} to go back to the fixed part alone; left out, a saved rule stays while the number
     * does not change.
     *
     * @param eventKey the event key
     * @param params the request body: {@code bookingFeeMinor}, and optionally {@code bookingFeeRule}
     * @return the decoded response
     */
    public Map<String, Object> replaceEventBookingFee(String eventKey, Map<String, Object> params) {
        return http.put("/v1/events/" + encode(eventKey) + "/booking-fee", params);
    }

    /**
     * Lists the event's discount codes.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventDiscountCodes(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/discount-codes");
    }

    /**
     * Creates a discount code for the event.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code code} and {@code kind} ({@code percent} or
     *     {@code amount}), and optionally {@code percent} (1 to 100) or {@code amountMinor},
     *     {@code startsAt}, {@code endsAt}, {@code maxUses}, {@code active}, {@code ticketTypes} (a list
     *     of {@code categoryKey} and {@code tierId}: the only types the code works for),
     *     {@code minTickets} (tickets an order needs for it) and {@code oncePerCustomer}
     * @return the decoded response
     */
    public Map<String, Object> createEventDiscountCode(String eventKey, Map<String, Object> params) {
        return http.post("/v1/events/" + encode(eventKey) + "/discount-codes", params);
    }

    /**
     * Changes or pauses a discount code.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param codeId the discount code id
     * @param params the request body: the fields to change, as for {@link #createEventDiscountCode},
     *     or {@code state} ({@code active} or {@code paused}); {@code null}, in a map that allows null
     *     values, removes a limit
     * @return the decoded response
     */
    public Map<String, Object> updateEventDiscountCode(
            String eventKey, String codeId, Map<String, Object> params) {
        return http.patch(
                "/v1/events/" + encode(eventKey) + "/discount-codes/" + encode(codeId), params);
    }

    /**
     * Ends a discount code for good.
     *
     * <p>Single attempt; ending an ended code again has the same result.
     *
     * @param eventKey the event key
     * @param codeId the discount code id
     * @return the decoded response
     */
    public Map<String, Object> endEventDiscountCode(String eventKey, String codeId) {
        return http.post(
                "/v1/events/" + encode(eventKey) + "/discount-codes/" + encode(codeId) + "/end");
    }

    /**
     * Deletes a discount code nobody has used. The API answers 204 No Content.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param codeId the discount code id
     */
    public void deleteEventDiscountCode(String eventKey, String codeId) {
        http.delete("/v1/events/" + encode(eventKey) + "/discount-codes/" + encode(codeId));
    }

    /**
     * Reads the event's ticket-type prices and their revision.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventPricing(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/pricing");
    }

    /**
     * Replaces the event's ticket-type prices.
     *
     * <p>Send every category once. The expected revision stops two writers overwriting each other.
     *
     * <p>Each of {@code categories} takes {@code key}, and optionally {@code price} and
     * {@code tiers}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code expectedRevision} and {@code categories}
     * @return the decoded response
     */
    public Map<String, Object> updateEventPricing(String eventKey, Map<String, Object> params) {
        return http.put("/v1/events/" + encode(eventKey) + "/pricing", params);
    }

    /**
     * Lists the seats that have their own price.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listSeatPrices(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/seat-prices");
    }

    /**
     * Sets or clears the price of single seats.
     *
     * <p>Send only the seats that change. Clears apply before sets.
     *
     * <p>Each of {@code set} takes {@code labels}, and optionally {@code price} and {@code tiers}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code expectedRevision}, and optionally {@code set} and
     *     {@code clear}
     * @return the decoded response
     */
    public Map<String, Object> updateSeatPrices(String eventKey, Map<String, Object> params) {
        return http.patch("/v1/events/" + encode(eventKey) + "/seat-prices", params);
    }

    /**
     * Clears every seat's own price.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param expectedRevision revision from the latest price read
     * @return the decoded response
     */
    public Map<String, Object> deleteSeatPrices(String eventKey, int expectedRevision) {
        return http.deleteWithBody(
                "/v1/events/" + encode(eventKey) + "/seat-prices",
                body("expectedRevision", expectedRevision));
    }

    /**
     * Lists the event's group discounts.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventGroupDiscounts(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/group-discounts");
    }

    /**
     * Replaces the event's group discounts.
     *
     * <p>A discount left out is gone; orders that used it stay as they are.
     *
     * <p>Each of {@code groupDiscounts} takes {@code minTickets} and {@code kind}, and optionally
     * {@code id}, {@code percent}, {@code amountMinor}, {@code ticketTypes}, {@code startsAt} and
     * {@code endsAt}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param groupDiscounts every group discount of the event: up to 10
     * @return the decoded response
     */
    public Map<String, Object> replaceEventGroupDiscounts(
            String eventKey, List<Map<String, Object>> groupDiscounts) {
        return http.put(
                "/v1/events/" + encode(eventKey) + "/group-discounts",
                body("groupDiscounts", groupDiscounts));
    }

    /**
     * Reads the event's group booking settings.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventGroupBookings(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/group-bookings");
    }

    /**
     * Changes the event's group booking settings.
     *
     * <p>A setting left out stays as it is. Pass {@code null} for {@code firstPaymentPercent} when
     * a group pays for every seat at once. {@code Map.of} takes no null values; use a
     * {@code HashMap} for them.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: any of {@code enabled}, {@code minSeats}, {@code maxSeats},
     *     {@code firstPaymentPercent}, {@code payByDays} and {@code maxUnpaidSeats}
     * @return the decoded response
     */
    public Map<String, Object> updateEventGroupBookings(
            String eventKey, Map<String, Object> params) {
        return http.put("/v1/events/" + encode(eventKey) + "/group-bookings", params);
    }

    /**
     * Lists the event's groups with what is paid and still to pay.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventGroups(String eventKey) {
        return http.get("/v1/events/" + encode(eventKey) + "/group-bookings/groups");
    }

    /**
     * Emails a group's leader a new link and ends the old one.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param groupId the group id
     * @return the decoded response
     */
    public Map<String, Object> sendGroupLeaderLink(String eventKey, String groupId) {
        return http.post(
                "/v1/events/" + encode(eventKey) + "/group-bookings/groups/" + encode(groupId)
                        + "/new-link");
    }

    /**
     * Lists the tickets let in at the door, newest first.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventCheckIns(String eventKey) {
        return listEventCheckIns(eventKey, null, null);
    }

    /**
     * Lists the tickets let in at the door, newest first.
     *
     * @param eventKey the event key
     * @param cursor the {@code nextCursor} of the page before, or {@code null}
     * @param limit page size. Defaults to 25 and is capped at 100, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> listEventCheckIns(String eventKey, String cursor, Integer limit) {
        return http.get(
                "/v1/events/" + encode(eventKey) + "/check-ins",
                body("cursor", cursor, "limit", limit));
    }
}
