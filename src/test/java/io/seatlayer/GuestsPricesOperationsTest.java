package io.seatlayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The calls added in 0.11.0: each sends exactly the request its contract describes. */
final class GuestsPricesOperationsTest {

    private static final String BASE = "https://api.seatlayer.io";

    private record Call(String method, String url, Map<String, String> headers, String body) {
    }

    @FunctionalInterface
    private interface Operation {
        void run(SeatLayer sdk, Map<String, Object> body);
    }

    /** One call, the request it must send, its JSON body or null, and its Idempotency-Key or null. */
    private record Case(String name, Operation call, String request, String body, String key) {
        @Override
        public String toString() {
            return name;
        }
    }

    private final List<Call> calls = new ArrayList<>();

    private SeatLayer client(SeatLayerHttpClient.Response... responses) {
        Deque<SeatLayerHttpClient.Response> queue = new ArrayDeque<>(List.of(responses));
        return SeatLayer.builder()
                .secretKey("sk_test_abc")
                .transport((method, url, headers, requestBody) -> {
                    calls.add(new Call(method, url, Map.copyOf(headers), requestBody));
                    return queue.remove();
                })
                .build();
    }

    private static SeatLayerHttpClient.Response answer(int status, String body) {
        return new SeatLayerHttpClient.Response(status, body, Map.of("retry-after", "0"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(String field, Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get(field);
    }

    /** The request with its query fields sorted: a filter map has no order of its own. */
    private static List<String> ordered(String request) {
        return Stream.of(request.split("[?&]")).sorted().toList();
    }

    static Stream<Case> cases() {
        return Stream.of(
                new Case("retrieveMe",
                        (sdk, body) -> sdk.retrieveMe(),
                        "GET /v1/me",
                        null,
                        null),
                new Case("createPanoramaManifestJob",
                        (sdk, body) -> sdk.charts().createPanoramaManifestJob("c/1", body),
                        "POST /v1/charts/c%2F1/panorama-manifests",
                        "{\"text\":\"scope,key\\n\",\"format\":\"csv\","
                                + "\"expectedUpdatedAt\":1798848000000}",
                        null),
                new Case("retrievePanoramaManifestJob",
                        (sdk, body) -> sdk.charts().retrievePanoramaManifestJob("c/1", "job/1"),
                        "GET /v1/charts/c%2F1/panorama-manifests/job%2F1",
                        null,
                        null),
                new Case("copyEvent",
                        (sdk, body) -> sdk.events().copy("ev a/1", body, "copy-event-1"),
                        "POST /v1/events/ev%20a%2F1/duplicate",
                        "{\"name\":\"New name\",\"slug\":\"gala-2\",\"startsAt\":null,"
                                + "\"copyBlocks\":false,\"copyChannels\":true}",
                        "copy-event-1"),
                new Case("endEvent",
                        (sdk, body) -> sdk.events().end("ev a/1"),
                        "POST /v1/events/ev%20a%2F1/end",
                        null,
                        null),
                new Case("unarchiveEvent",
                        (sdk, body) -> sdk.events().unarchive("ev a/1"),
                        "POST /v1/events/ev%20a%2F1/unarchive",
                        null,
                        null),
                new Case("retrieveEventPricing",
                        (sdk, body) -> sdk.events().retrieveEventPricing("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/pricing",
                        null,
                        null),
                new Case("updateEventPricing",
                        (sdk, body) -> sdk.events().updateEventPricing("ev a/1", body),
                        "PUT /v1/events/ev%20a%2F1/pricing",
                        "{\"expectedRevision\":7,\"categories\":[{\"key\":\"std\","
                                + "\"price\":30},{\"key\":\"vip\",\"price\":null},{\"key\":\"circle\","
                                + "\"tiers\":[{\"id\":\"adult\",\"price\":40},{\"id\":\"child\","
                                + "\"price\":20.5}]}]}",
                        null),
                new Case("listSeatPrices",
                        (sdk, body) -> sdk.events().listSeatPrices("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/seat-prices",
                        null,
                        null),
                new Case("updateSeatPrices",
                        (sdk, body) -> sdk.events().updateSeatPrices("ev a/1", body),
                        "PATCH /v1/events/ev%20a%2F1/seat-prices",
                        "{\"expectedRevision\":7,\"set\":[{\"labels\":[\"A-1\",\"A-2\"],"
                                + "\"price\":0},{\"labels\":[\"B-1\"],\"tiers\":{\"adult\":150}}],"
                                + "\"clear\":[\"C-1\"]}",
                        null),
                new Case("deleteSeatPrices",
                        (sdk, body) -> sdk.events().deleteSeatPrices("ev a/1", 7),
                        "DELETE /v1/events/ev%20a%2F1/seat-prices",
                        "{\"expectedRevision\":7}",
                        null),
                new Case("listEventGroupDiscounts",
                        (sdk, body) -> sdk.events().listEventGroupDiscounts("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/group-discounts",
                        null,
                        null),
                new Case("replaceEventGroupDiscounts",
                        (sdk, body) ->
                                sdk.events().replaceEventGroupDiscounts("ev a/1", rows("groupDiscounts", body)),
                        "PUT /v1/events/ev%20a%2F1/group-discounts",
                        "{\"groupDiscounts\":[{\"minTickets\":4,\"kind\":\"percent\","
                                + "\"percent\":10},{\"id\":\"gd_1\",\"minTickets\":10,"
                                + "\"kind\":\"amount\",\"amountMinor\":1000,"
                                + "\"ticketTypes\":[{\"categoryKey\":\"stalls\",\"tierId\":null},"
                                + "{\"categoryKey\":\"circle\",\"tierId\":\"adult\"}],"
                                + "\"startsAt\":1798848000000,\"endsAt\":null}]}",
                        null),
                new Case("retrieveEventGroupBookings",
                        (sdk, body) -> sdk.events().retrieveEventGroupBookings("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/group-bookings",
                        null,
                        null),
                new Case("updateEventGroupBookings",
                        (sdk, body) -> sdk.events().updateEventGroupBookings("ev a/1", body),
                        "PUT /v1/events/ev%20a%2F1/group-bookings",
                        "{\"enabled\":true,\"minSeats\":10,\"maxSeats\":30,"
                                + "\"firstPaymentPercent\":null,\"payByDays\":14,\"maxUnpaidSeats\":0}",
                        null),
                new Case("listEventGroups",
                        (sdk, body) -> sdk.events().listEventGroups("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/group-bookings/groups",
                        null,
                        null),
                new Case("sendGroupLeaderLink",
                        (sdk, body) -> sdk.events().sendGroupLeaderLink("ev a/1", "grp/1"),
                        "POST /v1/events/ev%20a%2F1/group-bookings/groups/grp%2F1/new-link",
                        null,
                        null),
                new Case("listEventCheckIns",
                        (sdk, body) -> sdk.events().listEventCheckIns("ev a/1", "c/1", 10),
                        "GET /v1/events/ev%20a%2F1/check-ins?cursor=c%2F1&limit=10",
                        null,
                        null),
                new Case("blockBestAvailable",
                        (sdk, body) -> sdk.inventory().blockBestAvailable("ev a/1", body),
                        "POST /v1/events/ev%20a%2F1/best-available-block",
                        "{\"qty\":3,\"releaseAt\":1798848000000,\"blockRef\":\"offer-1\","
                                + "\"categoryKey\":\"stalls\",\"zoneId\":\"zone-1\","
                                + "\"nearLabels\":[\"A-1\"],\"preferAisle\":true,"
                                + "\"channelIds\":[\"ch_1\"],\"ignoreChannelRestrictions\":true,"
                                + "\"reason\":\"Reseat\"}",
                        null),
                new Case("putUpForResale",
                        (sdk, body) -> sdk.inventory().putUpForResale("ev a/1", body),
                        "PUT /v1/events/ev%20a%2F1/actions/put-up-for-resale",
                        "{\"objects\":[\"A-1\",\"A-2\"],\"listingId\":\"listing-1\"}",
                        null),
                new Case("removeFromResale",
                        (sdk, body) ->
                                sdk.inventory().removeFromResale("ev a/1", List.of("A-1", "A-2")),
                        "PUT /v1/events/ev%20a%2F1/actions/remove-from-resale",
                        "{\"objects\":[\"A-1\",\"A-2\"]}",
                        null),
                new Case("listResaleListings",
                        (sdk, body) -> sdk.inventory().listResaleListings("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/resale-listings",
                        null,
                        null),
                new Case("retrieveResaleSummary",
                        (sdk, body) ->
                                sdk.inventory().retrieveResaleSummary("ev a/1", 1798848000000L),
                        "GET /v1/events/ev%20a%2F1/resale-summary?since=1798848000000",
                        null,
                        null),
                new Case("listInventoryBookingChanges",
                        (sdk, body) -> sdk.inventory().listBookingChanges("ev a/1", 41L, 10),
                        "GET /v1/events/ev%20a%2F1/booking-changes?after=41&limit=10",
                        null,
                        null),
                new Case("rotateWebhookSecret",
                        (sdk, body) -> sdk.webhooks().rotateSecret("wh/1"),
                        "POST /v1/webhooks/wh%2F1/rotate-secret",
                        null,
                        null),
                new Case("replayWebhookDelivery",
                        (sdk, body) -> sdk.webhooks().replayDelivery("wh/1", "del/1"),
                        "POST /v1/webhooks/wh%2F1/deliveries/del%2F1/retry",
                        null,
                        null),
                new Case("updatePerformanceGroup",
                        (sdk, body) -> sdk.performanceGroups().update("pg/1", body),
                        "PATCH /v1/performance-groups/pg%2F1",
                        "{\"expectedRevision\":7,\"name\":\"New name\",\"externalRef\":null,"
                                + "\"selectionMode\":\"same_seat\",\"audience\":\"public\","
                                + "\"salesState\":\"open\",\"checkoutMode\":\"integrator\"}",
                        null),
                new Case("createCustomerHandoff",
                        (sdk, body) -> sdk.customers().createCustomerHandoff(body),
                        "POST /v1/customer-handoffs",
                        "{\"email\":\"priya@example.com\",\"name\":\"New name\","
                                + "\"memberId\":\"8821\",\"returnPath\":\"/spring-gala\","
                                + "\"host\":\"tickets.example.com\"}",
                        null),
                new Case("revokeCustomerHandoffs",
                        (sdk, body) -> sdk.customers().revokeCustomerHandoffs(body),
                        "POST /v1/customer-handoffs/revoke",
                        "{\"memberId\":\"8821\",\"email\":\"priya@example.com\"}",
                        null),
                new Case("addEventGuests",
                        (sdk, body) ->
                                sdk.guests().addEventGuests("ev a/1", body, "add-event-guests-1"),
                        "POST /v1/events/ev%20a%2F1/guests",
                        "{\"guests\":[{\"name\":\"Sarah Mitchell\","
                                + "\"email\":\"sarah@example.com\",\"phone\":\"+44 20 7946 0000\","
                                + "\"group\":\"Diamond\",\"seatsAllowed\":2,\"language\":\"ko\","
                                + "\"reference\":\"CRM-1\",\"party\":\"table 4\",\"partyChooser\":true,"
                                + "\"seats\":[\"H-14-25\"],\"extra\":{\"Country\":\"Korea\"},"
                                + "\"partner\":\"porg_1\",\"dates\":[\"2027-02-01\"]},"
                                + "{\"name\":\"Alex Kim\",\"email\":\"alex@example.com\","
                                + "\"phone\":null,\"dates\":null}],\"send\":\"none\"}",
                        "add-event-guests-1"),
                new Case("listEventGuests",
                        (sdk, body) -> sdk.guests().listEventGuests("ev a/1", Map.ofEntries(
                                Map.entry("status", "not_chosen"),
                                Map.entry("group", "Diamond"),
                                Map.entry("source", "api"),
                                Map.entry("party", "pty_1"),
                                Map.entry("q", "sar ah"),
                                Map.entry("changed", 1),
                                Map.entry("givenByTeam", 1),
                                Map.entry("inParty", 1),
                                Map.entry("backInSource", "pending"),
                                Map.entry("partner", "none"),
                                Map.entry("datesChosen", "some"),
                                Map.entry("date", "2027-02-01"),
                                Map.entry("limit", 10),
                                Map.entry("cursor", "c/1"))),
                        "GET /v1/events/ev%20a%2F1/guests?status=not_chosen&group=Diamond&"
                                + "source=api&party=pty_1&q=sar+ah&changed=1&givenByTeam=1&inParty=1&"
                                + "backInSource=pending&partner=none&datesChosen=some&date=2027-02-01&"
                                + "limit=10&cursor=c%2F1",
                        null,
                        null),
                new Case("retrieveEventGuest",
                        (sdk, body) -> sdk.guests().retrieveEventGuest("ev a/1", "gst/1"),
                        "GET /v1/events/ev%20a%2F1/guests/gst%2F1",
                        null,
                        null),
                new Case("updateEventGuest",
                        (sdk, body) -> sdk.guests().updateEventGuest("ev a/1", "gst/1", body),
                        "PATCH /v1/events/ev%20a%2F1/guests/gst%2F1",
                        "{\"name\":\"New name\",\"email\":\"priya@example.com\","
                                + "\"phone\":null,\"group\":\"Diamond\",\"seatsAllowed\":2,"
                                + "\"language\":null,\"extra\":{\"Country\":null,\"Diet\":\"vegan\"},"
                                + "\"partner\":null,\"dates\":[\"ev_1\"]}",
                        null),
                new Case("deleteEventGuest",
                        (sdk, body) -> sdk.guests().deleteEventGuest("ev a/1", "gst/1"),
                        "DELETE /v1/events/ev%20a%2F1/guests/gst%2F1",
                        null,
                        null),
                new Case("rotateEventGuestLink",
                        (sdk, body) -> sdk.guests().rotateEventGuestLink("ev a/1", "gst/1"),
                        "POST /v1/events/ev%20a%2F1/guests/gst%2F1/link",
                        null,
                        null),
                new Case("importEventGuests",
                        (sdk, body) ->
                                sdk.guests().importEventGuests("ev a/1", body, "import-event-guests-1"),
                        "POST /v1/events/ev%20a%2F1/guests/import",
                        "{\"rows\":[{\"name\":\"Sarah Mitchell\","
                                + "\"email\":\"sarah@example.com\",\"phone\":\"+44 20 7946 0000\","
                                + "\"group\":\"Diamond\",\"seatsAllowed\":2,\"language\":\"ko\","
                                + "\"reference\":\"CRM-1\",\"party\":\"table 4\",\"partyChooser\":true,"
                                + "\"seats\":[\"H-14-25\"],\"extra\":{\"Country\":\"Korea\"},"
                                + "\"partner\":\"porg_1\",\"dates\":[\"2027-02-01\"]},"
                                + "{\"name\":\"Alex Kim\",\"email\":\"alex@example.com\","
                                + "\"phone\":null,\"dates\":null}],\"removeMissing\":true,"
                                + "\"send\":\"none\",\"dryRun\":true,\"fileName\":\"guests.xlsx\"}",
                        "import-event-guests-1"),
                new Case("retrieveEventGuestSummary",
                        (sdk, body) -> sdk.guests().retrieveEventGuestSummary("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/guests/summary",
                        null,
                        null),
                new Case("exportEventGuestsCsv",
                        (sdk, body) -> sdk.guests().exportEventGuestsCsv("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/guests.csv",
                        null,
                        null),
                new Case("retrieveEventGuestGroups",
                        (sdk, body) -> sdk.guests().retrieveEventGuestGroups("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/guest-groups",
                        null,
                        null),
                new Case("replaceEventGuestGroups",
                        (sdk, body) ->
                                sdk.guests().replaceEventGuestGroups("ev a/1", rows("groups", body)),
                        "PUT /v1/events/ev%20a%2F1/guest-groups",
                        "{\"groups\":[{\"group\":\"Diamond\",\"seatTypes\":[\"vip\"],"
                                + "\"seatsEach\":2,\"opensAt\":1798848000000},{\"group\":null,"
                                + "\"seatTypes\":null,\"seatsEach\":1}]}",
                        null),
                new Case("createEventGuestParty",
                        (sdk, body) -> sdk.guests().createEventGuestParty("ev a/1", body),
                        "POST /v1/events/ev%20a%2F1/parties",
                        "{\"guestIds\":[\"gst_1\",\"gst_2\"],\"chooserId\":\"gst_1\"}",
                        null),
                new Case("updateEventGuestParty",
                        (sdk, body) ->
                                sdk.guests().updateEventGuestParty("ev a/1", "pty/1", "gst_1"),
                        "PATCH /v1/events/ev%20a%2F1/parties/pty%2F1",
                        "{\"chooserId\":\"gst_1\"}",
                        null),
                new Case("deleteEventGuestParty",
                        (sdk, body) -> sdk.guests().deleteEventGuestParty("ev a/1", "pty/1"),
                        "DELETE /v1/events/ev%20a%2F1/parties/pty%2F1",
                        null,
                        null),
                new Case("deleteEventGuestPartyMember",
                        (sdk, body) ->
                                sdk.guests().deleteEventGuestPartyMember("ev a/1", "pty/1", "gst/1"),
                        "DELETE /v1/events/ev%20a%2F1/parties/pty%2F1/members/gst%2F1",
                        null,
                        null),
                new Case("sendEventGuestLinks",
                        (sdk, body) ->
                                sdk.guests().sendEventGuestLinks("ev a/1", body, "send-event-guest-links-1"),
                        "POST /v1/events/ev%20a%2F1/guests/send",
                        "{\"filter\":{\"status\":\"not_chosen\",\"group\":\"Diamond\","
                                + "\"changed\":1}}",
                        "send-event-guest-links-1"),
                new Case("remindEventGuests",
                        (sdk, body) ->
                                sdk.guests().remindEventGuests("ev a/1", body, "remind-event-guests-1"),
                        "POST /v1/events/ev%20a%2F1/guests/reminders",
                        "{\"filter\":{\"status\":\"not_chosen\",\"group\":\"Diamond\","
                                + "\"changed\":1}}",
                        "remind-event-guests-1"),
                new Case("releaseEventGuestSeats",
                        (sdk, body) -> sdk.guests().releaseEventGuestSeats("ev a/1", "gst/1"),
                        "POST /v1/events/ev%20a%2F1/guests/gst%2F1/release",
                        null,
                        null),
                new Case("replaceEventGuestSeats",
                        (sdk, body) ->
                                sdk.guests().replaceEventGuestSeats("ev a/1", "gst/1", List.of("H-14-25", "H-14-26")),
                        "POST /v1/events/ev%20a%2F1/guests/gst%2F1/move",
                        "{\"seats\":[\"H-14-25\",\"H-14-26\"]}",
                        null),
                new Case("giveEventGuestSeats",
                        (sdk, body) ->
                                sdk.guests().giveEventGuestSeats("ev a/1", "gst/1", List.of("H-14-25", "H-14-26")),
                        "POST /v1/events/ev%20a%2F1/guests/gst%2F1/seats",
                        "{\"seats\":[\"H-14-25\",\"H-14-26\"]}",
                        null),
                new Case("giveEventGuestsBestSeats",
                        (sdk, body) -> sdk.guests().giveEventGuestsBestSeats("ev a/1", body),
                        "POST /v1/events/ev%20a%2F1/guests/seat",
                        "{\"filter\":{\"status\":\"not_chosen\",\"group\":\"Diamond\","
                                + "\"changed\":1},\"cursor\":\"c/1\"}",
                        null),
                new Case("giveEventGuestsToPartner",
                        (sdk, body) ->
                                sdk.guests().giveEventGuestsToPartner("ev a/1", body, "give-event-guests-to-partner-1"),
                        "POST /v1/events/ev%20a%2F1/guests/partner",
                        "{\"guestIds\":[\"gst_1\",\"gst_2\"],\"partner\":null,\"dryRun\":true}",
                        "give-event-guests-to-partner-1"),
                new Case("listEventGuestHistory",
                        (sdk, body) -> sdk.guests().listEventGuestHistory("ev a/1", "gst/1"),
                        "GET /v1/events/ev%20a%2F1/guests/gst%2F1/history",
                        null,
                        null),
                new Case("listEventGuestSources",
                        (sdk, body) -> sdk.guests().listEventGuestSources("ev a/1"),
                        "GET /v1/events/ev%20a%2F1/guest-sources",
                        null,
                        null),
                new Case("createEventGuestSource",
                        (sdk, body) -> sdk.guests().createEventGuestSource("ev a/1", body),
                        "POST /v1/events/ev%20a%2F1/guest-sources",
                        "{\"kind\":\"hook\",\"check\":\"signature\"}",
                        null),
                new Case("updateEventGuestSource",
                        (sdk, body) -> sdk.guests().updateEventGuestSource("ev a/1", "src/1", body),
                        "PATCH /v1/events/ev%20a%2F1/guest-sources/src%2F1",
                        "{\"state\":\"paused\",\"check\":\"signature\","
                                + "\"mapping\":{\"email\":\"answers.email\","
                                + "\"firstName\":\"answers.first\",\"lastName\":\"answers.last\","
                                + "\"extra\":{\"Country\":\"answers.country\"},"
                                + "\"cancel\":{\"path\":\"status\",\"value\":\"cancelled\"}}}",
                        null),
                new Case("deleteEventGuestSource",
                        (sdk, body) -> sdk.guests().deleteEventGuestSource("ev a/1", "src/1"),
                        "DELETE /v1/events/ev%20a%2F1/guest-sources/src%2F1",
                        null,
                        null),
                new Case("retrieveEventGuestSourceSample",
                        (sdk, body) ->
                                sdk.guests().retrieveEventGuestSourceSample("ev a/1", "src/1"),
                        "GET /v1/events/ev%20a%2F1/guest-sources/src%2F1/sample",
                        null,
                        null),
                new Case("rotateEventGuestSourceHook",
                        (sdk, body) -> sdk.guests().rotateEventGuestSourceHook("ev a/1", "src/1"),
                        "POST /v1/events/ev%20a%2F1/guest-sources/src%2F1/rotate-hook",
                        null,
                        null),
                new Case("listGuestEvents",
                        (sdk, body) -> sdk.guests().listGuestEvents("guest.added", "ev_1", 10),
                        "GET /v1/guest-events?event=guest.added&eventKey=ev_1&limit=10",
                        null,
                        null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @SuppressWarnings("unchecked")
    void sendsTheRequestItsContractDescribes(Case want) {
        Map<String, Object> body =
                want.body() == null ? null : (Map<String, Object>) Json.read(want.body());
        want.call().run(client(answer(200, "{}")), body);

        assertEquals(1, calls.size());
        Call sent = calls.get(0);
        assertEquals(
                ordered(want.request()),
                ordered(sent.method() + " " + sent.url().substring(BASE.length())));
        assertEquals(body, sent.body() == null ? null : Json.read(sent.body()));
        assertEquals(want.key(), sent.headers().get("Idempotency-Key"));
    }

    @Test
    void sendsNullsAsNullAndNoBodyWhenThereIsNothingToSay() {
        SeatLayer sdk = client(answer(200, "{}"), answer(200, "{}"));
        Map<String, Object> clear = new HashMap<>();
        clear.put("group", null);
        sdk.guests().updateEventGuest("ev_1", "gst_1", clear);
        sdk.events().copy("ev_1");

        assertEquals("{\"group\":null}", calls.get(0).body());
        assertNull(calls.get(1).body());
        assertNotNull(calls.get(1).headers().get("Idempotency-Key"));
    }

    @Test
    void readsWithoutFiltersAskForTheFirstPage() {
        SeatLayer sdk = client(
                answer(200, "{}"), answer(200, "{}"), answer(200, "{}"), answer(200, "{}"), answer(200, "{}"));
        sdk.guests().listEventGuests("ev_1");
        sdk.guests().listGuestEvents();
        sdk.events().listEventCheckIns("ev_1");
        sdk.inventory().listBookingChanges("ev_1");
        sdk.inventory().retrieveResaleSummary("ev_1");

        assertEquals(
                List.of(
                        "/v1/events/ev_1/guests",
                        "/v1/guest-events",
                        "/v1/events/ev_1/check-ins",
                        "/v1/events/ev_1/booking-changes",
                        "/v1/events/ev_1/resale-summary"),
                calls.stream().map(call -> call.url().substring(BASE.length())).toList());
    }

    @Test
    void returnsTheCsvAsText() {
        String csv = "name,email\nSarah,sarah@example.com\n";
        assertEquals(csv, client(answer(200, csv)).guests().exportEventGuestsCsv("ev_1"));
    }

    @Test
    void retriesAGuestBatchWithOneKey() {
        client(answer(503, "{}"), answer(201, "{}")).guests().addEventGuests(
                "ev_1", Map.of("guests", List.of(Map.of("name", "Sarah", "email", "sarah@example.com"))), null);

        assertEquals(2, calls.size());
        assertNotNull(calls.get(0).headers().get("Idempotency-Key"));
        assertEquals(calls.get(0).headers().get("Idempotency-Key"), calls.get(1).headers().get("Idempotency-Key"));
    }

    static Stream<Consumer<SeatLayer>> singleAttempts() {
        return Stream.of(
                sdk -> sdk.guests().createEventGuestSource("ev_1", Map.of("kind", "hook")),
                sdk -> sdk.webhooks().rotateSecret("wh_1"),
                sdk -> sdk.customers().createCustomerHandoff(Map.of("email", "priya@example.com")),
                sdk -> sdk.events().updateSeatPrices(
                        "ev_1", Map.of("expectedRevision", 1, "clear", List.of("A-1"))));
    }

    @ParameterizedTest
    @MethodSource("singleAttempts")
    void neverSendsASecretOrAPriceChangeTwice(Consumer<SeatLayer> call) {
        SeatLayer sdk = client(answer(503, "{}"), answer(200, "{}"));
        assertThrows(SeatLayerException.class, () -> call.accept(sdk));
        assertEquals(1, calls.size());
    }
}
