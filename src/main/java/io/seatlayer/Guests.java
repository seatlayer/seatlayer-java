package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.List;
import java.util.Map;

/**
 * Guest lists: the people invited to an event, their links, parties, groups and seats, and the tools
 * they come from.
 *
 * <p>Turn an event into a guest-list event with {@code whoCanBook} on {@link Events#create}. Guest
 * lists need an event on SeatLayer checkout or a free one.
 */
public final class Guests {

    private final SeatLayerHttpClient http;

    Guests(SeatLayerHttpClient http) {
        this.http = http;
    }

    private static String path(String eventKey, String suffix) {
        return "/v1/events/" + encode(eventKey) + suffix;
    }

    /**
     * Adds up to 1,000 guests to an event's guest list, or updates them.
     *
     * <p>The same email or the same reference is the same guest, never a second one. Rows that
     * changed nothing come back in {@code problems}. {@code send} is {@code email} or {@code none}.
     * {@code send} decides whether SeatLayer emails new guests their link; left out, the event's
     * own setting decides.
     *
     * <p>Each of {@code guests} takes {@code name} and {@code email}, and optionally {@code phone},
     * {@code group}, {@code seatsAllowed}, {@code language}, {@code reference}, {@code party},
     * {@code partyChooser}, {@code seats}, {@code extra}, {@code partner} and {@code dates}.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: {@code guests}, and optionally {@code send}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> addEventGuests(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(path(eventKey, "/guests"), params, idempotencyKey);
    }

    /**
     * Lists an event's guests, one page at a time.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventGuests(String eventKey) {
        return listEventGuests(eventKey, null);
    }

    /**
     * Lists an event's guests, one page at a time.
     *
     * <p>{@code status} is {@code invited}, {@code opened}, {@code chosen}, {@code cancelled} or
     * {@code not_chosen}. {@code backInSource} is {@code pending}. {@code datesChosen} is
     * {@code all}, {@code some} or {@code none}.
     *
     * @param eventKey the event key
     * @param filters the query: any of {@code status}, {@code group}, {@code source},
     *     {@code party}, {@code q}, {@code changed}, {@code givenByTeam}, {@code inParty},
     *     {@code backInSource}, {@code partner}, {@code datesChosen}, {@code date}, {@code limit}
     *     and {@code cursor}
     * @return the decoded response
     */
    public Map<String, Object> listEventGuests(String eventKey, Map<String, Object> filters) {
        return http.get(path(eventKey, "/guests"), filters);
    }

    /**
     * Reads one guest.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventGuest(String eventKey, String guestId) {
        return http.get(path(eventKey, "/guests/" + encode(guestId)));
    }

    /**
     * Changes a guest's details.
     *
     * <p>A new email address gives the guest a new link, and the old one stops. Pass {@code null}
     * to clear a value, or for {@code partner} to take the guest back. {@code Map.of} takes no null
     * values; use a {@code HashMap} for them.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @param params the request body: any of {@code name}, {@code email}, {@code phone},
     *     {@code group}, {@code seatsAllowed}, {@code language}, {@code extra}, {@code partner} and
     *     {@code dates}
     * @return the decoded response
     */
    public Map<String, Object> updateEventGuest(
            String eventKey, String guestId, Map<String, Object> params) {
        return http.patch(path(eventKey, "/guests/" + encode(guestId)), params);
    }

    /**
     * Removes a guest: their seats are freed and their link stops.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     */
    public void deleteEventGuest(String eventKey, String guestId) {
        http.delete(path(eventKey, "/guests/" + encode(guestId)));
    }

    /**
     * Gives a guest a new link; the old one stops working.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @return the decoded response
     */
    public Map<String, Object> rotateEventGuestLink(String eventKey, String guestId) {
        return http.post(path(eventKey, "/guests/" + encode(guestId) + "/link"));
    }

    /**
     * Imports a guest file's rows, or checks them first.
     *
     * <p>With {@code dryRun} the answer says what the rows would do, and nothing changes. When the
     * answer has {@code pending}, send the same rows again with a new key. {@code send} is
     * {@code email} or {@code none}. {@code send} decides whether SeatLayer emails new guests their
     * link; left out, the event's own setting decides.
     *
     * <p>Each of {@code rows} takes {@code name} and {@code email}, and optionally {@code phone},
     * {@code group}, {@code seatsAllowed}, {@code language}, {@code reference}, {@code party},
     * {@code partyChooser}, {@code seats}, {@code extra}, {@code partner} and {@code dates}.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: {@code rows}, and optionally {@code removeMissing},
     *     {@code send}, {@code dryRun} and {@code fileName}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> importEventGuests(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(path(eventKey, "/guests/import"), params, idempotencyKey);
    }

    /**
     * Counts an event's guests by state, source and group.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventGuestSummary(String eventKey) {
        return http.get(path(eventKey, "/guests/summary"));
    }

    /**
     * Downloads an event's guest list as CSV.
     *
     * @param eventKey the event key
     * @return the CSV text
     */
    public String exportEventGuestsCsv(String eventKey) {
        return http.getText(path(eventKey, "/guests.csv"), null);
    }

    /**
     * Reads where each guest group may sit.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventGuestGroups(String eventKey) {
        return http.get(path(eventKey, "/guest-groups"));
    }

    /**
     * Replaces where each guest group may sit.
     *
     * <p>A group left out has no rule afterwards.
     *
     * <p>Each of {@code groups} takes {@code group}, {@code seatTypes} and {@code seatsEach}, and
     * optionally {@code opensAt}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param groups every group rule of the event
     * @return the decoded response
     */
    public Map<String, Object> replaceEventGuestGroups(
            String eventKey, List<Map<String, Object>> groups) {
        return http.put(path(eventKey, "/guest-groups"), body("groups", groups));
    }

    /**
     * Makes a party of guests who choose together.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code guestIds} and {@code chooserId}
     * @return the decoded response
     */
    public Map<String, Object> createEventGuestParty(String eventKey, Map<String, Object> params) {
        return http.post(path(eventKey, "/parties"), params);
    }

    /**
     * Lets another person in a party choose.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param partyId the party id
     * @param chooserId the guest in the party who chooses from now on
     * @return the decoded response
     */
    public Map<String, Object> updateEventGuestParty(
            String eventKey, String partyId, String chooserId) {
        return http.patch(
                path(eventKey, "/parties/" + encode(partyId)), body("chooserId", chooserId));
    }

    /**
     * Ends a party; each person then chooses alone.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param partyId the party id
     */
    public void deleteEventGuestParty(String eventKey, String partyId) {
        http.delete(path(eventKey, "/parties/" + encode(partyId)));
    }

    /**
     * Takes a guest out of a party.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param partyId the party id
     * @param guestId the guest id
     */
    public void deleteEventGuestPartyMember(String eventKey, String partyId, String guestId) {
        http.delete(path(eventKey, "/parties/" + encode(partyId) + "/members/" + encode(guestId)));
    }

    /**
     * Emails guests their links now.
     *
     * <p>Name the guests by id or by filter. A send bigger than the daily email allowance goes out
     * over the next days.
     *
     * <p>{@code filter} takes {@code status}, {@code group}, {@code source}, {@code party},
     * {@code q}, {@code changed}, {@code givenByTeam}, {@code inParty}, {@code backInSource} and
     * {@code partner}; {@code changed}, {@code givenByTeam} and {@code inParty} are {@code 1}.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: any of {@code guestIds} and {@code filter}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> sendEventGuestLinks(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(path(eventKey, "/guests/send"), params, idempotencyKey);
    }

    /**
     * Reminds guests who have not chosen.
     *
     * <p>A guest gets at most one reminder a week.
     *
     * <p>{@code filter} takes {@code status}, {@code group}, {@code source}, {@code party},
     * {@code q}, {@code changed}, {@code givenByTeam}, {@code inParty}, {@code backInSource} and
     * {@code partner}; {@code changed}, {@code givenByTeam} and {@code inParty} are {@code 1}.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: any of {@code guestIds} and {@code filter}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> remindEventGuests(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(
                path(eventKey, "/guests/reminders"), params, idempotencyKey);
    }

    /**
     * Frees a guest's seats, so they choose again.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @return the decoded response
     */
    public Map<String, Object> releaseEventGuestSeats(String eventKey, String guestId) {
        return http.post(path(eventKey, "/guests/" + encode(guestId) + "/release"));
    }

    /**
     * Moves a guest to other seats in one step.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @param seats seat labels the guest has afterwards
     * @return the decoded response
     */
    public Map<String, Object> replaceEventGuestSeats(
            String eventKey, String guestId, List<String> seats) {
        return http.post(
                path(eventKey, "/guests/" + encode(guestId) + "/move"), body("seats", seats));
    }

    /**
     * Gives one guest these seats.
     *
     * <p>Seats the guest already has are kept.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @param seats seat labels: 1 to 20
     * @return the decoded response
     */
    public Map<String, Object> giveEventGuestSeats(
            String eventKey, String guestId, List<String> seats) {
        return http.post(
                path(eventKey, "/guests/" + encode(guestId) + "/seats"), body("seats", seats));
    }

    /**
     * Gives the best free seats to guests who have none.
     *
     * <p>One call works through 50 guests at most. While {@code next} is not null, call again with
     * it as {@code cursor}.
     *
     * <p>{@code filter} takes {@code status}, {@code group}, {@code source}, {@code party},
     * {@code q}, {@code changed}, {@code givenByTeam}, {@code inParty}, {@code backInSource} and
     * {@code partner}; {@code changed}, {@code givenByTeam} and {@code inParty} are {@code 1}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: any of {@code guestIds}, {@code filter} and {@code cursor}
     * @return the decoded response
     */
    public Map<String, Object> giveEventGuestsBestSeats(
            String eventKey, Map<String, Object> params) {
        return http.post(path(eventKey, "/guests/seat"), params);
    }

    /**
     * Gives guests to a partner, or takes them back.
     *
     * <p>A guest in a party brings the whole party. With {@code dryRun} nothing changes. Pass
     * {@code null} for {@code partner} to take the guests back. {@code Map.of} takes no null
     * values; use a {@code HashMap} for them.
     *
     * <p>Header replay: the same idempotency key is reused on every retry.
     *
     * @param eventKey the event key
     * @param params the request body: {@code guestIds} and {@code partner}, and optionally
     *     {@code dryRun}
     * @param idempotencyKey a stable key, or {@code null} to generate one
     * @return the decoded response
     */
    public Map<String, Object> giveEventGuestsToPartner(
            String eventKey, Map<String, Object> params, String idempotencyKey) {
        return http.postWithHeaderReplay(path(eventKey, "/guests/partner"), params, idempotencyKey);
    }

    /**
     * Lists what happened to a guest, and who did it.
     *
     * @param eventKey the event key
     * @param guestId the guest id
     * @return the decoded response
     */
    public Map<String, Object> listEventGuestHistory(String eventKey, String guestId) {
        return http.get(path(eventKey, "/guests/" + encode(guestId) + "/history"));
    }

    /**
     * Lists where an event's guests come from.
     *
     * @param eventKey the event key
     * @return the decoded response
     */
    public Map<String, Object> listEventGuestSources(String eventKey) {
        return http.get(path(eventKey, "/guest-sources"));
    }

    /**
     * Makes a hook address another tool sends guests to.
     *
     * <p>The secret is returned once. {@code kind} is {@code hook}. {@code check} is
     * {@code signature}, {@code token} or {@code secret}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param params the request body: {@code kind}, and optionally {@code check}
     * @return the decoded response
     */
    public Map<String, Object> createEventGuestSource(String eventKey, Map<String, Object> params) {
        return http.post(path(eventKey, "/guest-sources"), params);
    }

    /**
     * Pauses or resumes a source, changes how its calls are checked, or matches its fields.
     *
     * <p>{@code state} is {@code active} or {@code paused}. {@code check} is {@code signature},
     * {@code token} or {@code secret}.
     *
     * <p>{@code mapping} takes {@code email}, and optionally {@code reference}, {@code name},
     * {@code firstName}, {@code lastName}, {@code group}, {@code language}, {@code seatsAllowed},
     * {@code extra} and {@code cancel}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param sourceId the source id
     * @param params the request body: any of {@code state}, {@code check} and {@code mapping}
     * @return the decoded response
     */
    public Map<String, Object> updateEventGuestSource(
            String eventKey, String sourceId, Map<String, Object> params) {
        return http.patch(path(eventKey, "/guest-sources/" + encode(sourceId)), params);
    }

    /**
     * Stops a source for good; its guests stay on the list.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param sourceId the source id
     * @return the decoded response
     */
    public Map<String, Object> deleteEventGuestSource(String eventKey, String sourceId) {
        return http.delete(path(eventKey, "/guest-sources/" + encode(sourceId)));
    }

    /**
     * Reads the first message a tool sent, to match its fields.
     *
     * @param eventKey the event key
     * @param sourceId the source id
     * @return the decoded response
     */
    public Map<String, Object> retrieveEventGuestSourceSample(String eventKey, String sourceId) {
        return http.get(path(eventKey, "/guest-sources/" + encode(sourceId) + "/sample"));
    }

    /**
     * Gives a hook address a new address and secret.
     *
     * <p>The secret is returned once.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param eventKey the event key
     * @param sourceId the source id
     * @return the decoded response
     */
    public Map<String, Object> rotateEventGuestSourceHook(String eventKey, String sourceId) {
        return http.post(path(eventKey, "/guest-sources/" + encode(sourceId) + "/rotate-hook"));
    }

    /**
     * Lists recent guest changes, as webhooks send them.
     *
     * @return the decoded response
     */
    public Map<String, Object> listGuestEvents() {
        return listGuestEvents(null, null, null);
    }

    /**
     * Lists recent guest changes, as webhooks send them.
     *
     * <p>{@code event} is {@code guest.added}, {@code guest.seat_chosen},
     * {@code guest.seat_changed}, {@code guest.released} or {@code guest.removed}.
     *
     * @param event only changes of this kind, such as {@code guest.seat_chosen}, or {@code null}
     * @param eventKey only changes on this event, or {@code null}
     * @param limit how many. Defaults to 25 and is capped at 100, or {@code null}
     * @return the decoded response
     */
    public Map<String, Object> listGuestEvents(String event, String eventKey, Integer limit) {
        return http.get(
                "/v1/guest-events", body("event", event, "eventKey", eventKey, "limit", limit));
    }
}
