# SeatLayer Java SDK: seat booking, reserved seating and season ticket API

[![CI](https://github.com/seatlayer/seatlayer-java/actions/workflows/ci.yml/badge.svg)](https://github.com/seatlayer/seatlayer-java/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.seatlayer/seatlayer-java.svg)](https://central.sonatype.com/artifact/io.seatlayer/seatlayer-java)
[![License: MIT](https://img.shields.io/badge/license-MIT-111827.svg)](LICENSE)

SeatLayer's official SDK for Java and Kotlin brings seat booking, box office sales and season
tickets to Spring and any other JVM backend on Java 17 and newer. It is built on the JDK's own HTTP
client and HMAC classes, so it adds no Jackson, OkHttp or other runtime dependency to your build.

## What SeatLayer is

SeatLayer is reserved-seat ticketing and seating software: organizers sell with hosted checkout,
a box office, door check-in and season tickets, and platforms add the same seat maps, with 3D
seat views, through the SeatLayer SDK and API. One chart drives the 2D map, the 3D venue and the
view from each seat (3D for venues up to 60,000 seats; the 2D map benchmarked at 200,000 seats).

[Website](https://seatlayer.io/) · [For developers](https://seatlayer.io/developers/) ·
[Season tickets](https://seatlayer.io/season-tickets/) · [Pricing](https://seatlayer.io/pricing/) ·
[Live demo](https://seatlayer.io/demo/)

[SeatLayer artifact on Maven Central](https://central.sonatype.com/artifact/io.seatlayer/seatlayer-java) ·
[Java server SDK guide](https://docs.seatlayer.io/server-sdk/java/) ·
[SeatLayer developer platform](https://seatlayer.io/developers/) ·
[SeatLayer JavaScript seat map SDK](https://www.npmjs.com/package/@seatlayer/js) ·
[Server API reference](https://docs.seatlayer.io/server-api/events/)

> **Server-side only.** This library authenticates with your secret key. Never ship it in an
> Android app or anything a ticket buyer can reach. Browser and mobile surfaces get short-lived,
> origin-bound tokens that you mint here.

**How it works:** the buyer picks and holds seats in your website or app with your public key. Your server then reads the hold, takes the payment through your own provider, and books the seats with this SDK and your secret key.

**Start here:** [Quickstart](https://docs.seatlayer.io/start/quickstart/) · [Holds and checkout](https://docs.seatlayer.io/buyer-sdk/holds-and-checkout/) · [Java server SDK guide](https://docs.seatlayer.io/server-sdk/java/) · [SDK catalog](https://docs.seatlayer.io/sdk-catalog.json) · [Pricing](https://seatlayer.io/pricing/): 100 sold seats free every month, then 10¢ down to 5¢ per sold seat. No subscription, and purchased credits never expire. Test mode is free.

## Install the Java and Kotlin seat booking SDK

```xml
<dependency>
  <groupId>io.seatlayer</groupId>
  <artifactId>seatlayer-java</artifactId>
  <version>1.0.0</version>
</dependency>
```

```groovy
implementation 'io.seatlayer:seatlayer-java:1.0.0'
```

Published on Maven Central as `io.seatlayer:seatlayer-java`, so no
extra repository declaration is needed. Requires Java 17 or newer. **Zero runtime dependencies**: the SDK uses
`java.net.http.HttpClient` and `javax.crypto.Mac` from the JDK plus a small hand-written JSON
codec, so it never forces a Jackson or OkHttp version on an application that already has one.

### Versions

From 1.0.0 on, a 1.x update can add calls, options and answer fields, but it never removes or
renames one, so your code keeps working. An update may drop a Java version that its makers no longer
support.

**Coming from 0.x?** Set the version to `1.0.0`. The
[changelog](https://github.com/seatlayer/seatlayer-java/blob/main/CHANGELOG.md) says what to check
in your code.

## Quick start

```java
import io.seatlayer.EventHostingRegion;
import io.seatlayer.SeatLayer;
import java.util.Map;

SeatLayer seatlayer = new SeatLayer(System.getenv("SEATLAYER_SECRET_KEY"));

// 1. Materialize a published catalog template as a draft for this organiser.
// Replace this placeholder with a template id from your catalog.
Map<String, Object> chart = (Map<String, Object>) seatlayer.templates()
    .instantiateTemplate("your-published-template").get("meta");
seatlayer.charts().publish((String) chart.get("id"));

// 2. Create an event on it.
Map<String, Object> event =
    (Map<String, Object>) seatlayer.events().create(Map.of(
        "chartId", chart.get("id"),
        "name", "Spring Gala",
        "currency", "EUR", // omit to inherit the workspace currency
        "region", EventHostingRegion.WESTERN_EUROPE.value() // India: ASIA_PACIFIC
    )).get("meta");

// 3. Sell four seats over the phone.
Map<String, Object> held = seatlayer.inventory().holdBestAvailable((String) event.get("key"), 4);
// … take payment against held.get("items"), which carry authoritative prices …
seatlayer.inventory().book((String) event.get("key"), (String) held.get("holdId"), "order-8842");
```

## Event hosting region

Put `region` in the map passed to `events().create()` based on the **event venue**, not your API
server or office. It controls the initial placement of the Event's live inventory;
an existing Event cannot be moved later. Omit it to inherit the workspace default (`western-europe` for new accounts).
Use the typed `workspaces().create(name, region)` and
`workspaces().updateDefaultRegion(workspaceId, region)` overloads; updates affect only future Events.

- `western-europe`, `eastern-europe`, `north-america-east`, `north-america-west`, `south-america`
- `asia-pacific`, `northeast-asia`, `southeast-asia`, `oceania`, `africa`, `middle-east`

The hint is best effort, not a data-residency guarantee. See the
[full Event region guide](https://docs.seatlayer.io/server-api/event-regions/).

## Season tickets (Fixed Renewable Seasons)

`seatlayer.seasons()` has all 104 season operations: seasons and their packages,
dates and package prices (per price type, set with `priceTypeKey`: `adult`,
`child`, `concession`, `senior` or `student`), sales windows, checkout tests,
buyer sessions and booking, holder imports and the holder list, season orders,
renewals (offers, quotes, intents, checkouts and hosted renewal links), date
changes and cancellations, season seats, bulk refunds with their jobs, sales and
seat reports, CSV exports, audit and support export. The bulk refund of a
cancelled date is `refundSeasonPerformance`, the release of lapsed renewal offers
is `releaseSeasonLapsedOffers`, and their jobs are read with `listSeasonBulkJobs`
and `retrieveSeasonBulkJob`.

Before you open sales, run one test hold, booking and cancellation with their
webhooks, then call `validateSeasonBuyerRehearsal(seasonKey)`. It finds those test
records itself, so it takes no body. With your own checkout, until a test like this or a checkout test has passed, opening sales answers with a `checkout_test_missing` warning. A season
hold lists each date's seat, category and quantity but no price: when you run your
own checkout, you set the package price and take the payment, and you issue the
tickets.

```java
Map<String, Object> checked = seatlayer.seasons().validateSeason(Map.of(
    "sourcePerformanceGroupKeys", List.of("pg_subscription_run")));
Map<String, Object> created = seatlayer.seasons().createSeason(Map.of(
    "name", "2027 subscription",
    "sourcePerformanceGroupKeys", List.of("pg_subscription_run")),
    "season-create-2027");
```

A `202` answer means the work was accepted and is still running: keep the returned
operation id and poll `retrieveSeasonLifecycle()` until it finishes. Bookings,
cancellations and renewal commits are sent once by the SDK, so
give each one your own stable id; sending the same id again is safe. A buyer session is sent once too, and repeating it is not safe: if its answer is lost, revoke
what was created and create one new session.

When SeatLayer takes the Season's payments, renew a holder with no hosted page:
read the price, start a checkout, and send the holder to `payment.url`. For a
renewal taken by phone or at the box office, `createSeasonRenewalIntent` records
the holder's intent before you commit the offer. A decline can carry the
holder's reason.

```java
Map<String, Object> quote = seatlayer.seasons().retrieveSeasonRenewalQuote(seasonKey, offerId);
if (quote.get("problem") == null) {
    Map<String, Object> started = seatlayer.seasons().createSeasonRenewalCheckout(
        seasonKey, offerId,
        Map.of("returnUrl", "https://tickets.yourclub.example/renewed"),
        "renew-" + offerId);
    // Send the holder to the "url" under started.get("payment").
}
seatlayer.holders().declineHolderRenewalOffer(
    "holder_123", offerId, Map.of("reason", "Moving away"));
```

### Season seats

Season seats are the seats a season sets aside on every date before its sales open. A season
buyer's hold then doesn't have to ask each date, and single-ticket buyers see those seats as
unavailable. They are off for every season until you send `"inventoryMode", "block"` to
`createSeason` or `updateSeason`. The season needs one package, and its sales must not have opened.

```java
seatlayer.seasons().updateSeason(seasonKey,
    Map.of("expectedRevision", revision, "inventoryMode", "block"), null);

Map<String, Object> answer = seatlayer.seasons().setAsideSeasonBlock(seasonKey, Map.of(
    "expectedRevision", revision,
    "keepForSingleTickets", Map.of("sectionIds", List.of("sec_family"))), null);
Map<?, ?> job = (Map<?, ?>) answer.get("job");
while ("planning".equals(job.get("state")) || "running".equals(job.get("state"))) {
    Thread.sleep(2000);
    job = (Map<?, ?>) seatlayer.seasons()
        .retrieveSeasonBulkJob(seasonKey, (String) job.get("jobId")).get("job");
}
Map<?, ?> block = (Map<?, ?>) seatlayer.seasons().retrieveSeasonBlock(seasonKey).get("block");

// Release unsold season seats to single sale. Leave out "at" to release now.
seatlayer.seasons().releaseSeasonBlock(seasonKey, Map.of(
    "expectedRevision", block.get("revision"),
    "scope", Map.of("all", true),
    "at", "2026-12-01T09:00:00Z"), null);
```

- On an active season, block mode turns on by itself once every date has the seats, and
  `season.block.ready` is sent once. On a draft, `publishSeason` turns it on.
  `season.block.released` is sent once a release has run.
- In block mode, a date cancel (`createSeasonAmendment`, kind `cancel`) or
  `markSeasonPerformancePast` first takes the date off every season seat. Until that finishes the
  answer is a `202`: check it with `Seasons.isDateLeavePending(answer)`, then send the same request
  again after `Retry-After`.
- Refusals come through `SeatLayerException` with `code()`, and nothing changes. For example
  `409 season_block_packages` (more than one package), `409 season_block_on_sale` (sales have
  opened), or `409 block_not_ready` from `openSeasonSales` before block mode is on.
- A partner's seat on a date (one a sales channel sells there) stays out of the block. It is
  listed in the block's `notFreeOnEveryDate` with reason `channel`.

The [Season seats docs](https://docs.seatlayer.io/server-api/seasons/#season-seats) list every refusal.

## Orders, holders, event sales, and event series

`orders()` reads orders across events and seasons and handles one event's
refunds, cancellations, and ticket emails. `holders()` covers Season ticket
holders, their tickets and transfers, and the customer list. Event checkout,
payment gateway, sales readiness, booking fee, and discount codes are on
`events()`, and `eventSeries()` plans many dated events from one schedule.

```java
Map<String, Object> readiness = seatlayer.events().retrieveEventSalesReadiness("summer-gala");
seatlayer.events().transitionEventSales("summer-gala", Map.of(
    "to", "live",
    "expectedRevision", 4));

Map<String, Object> orders = seatlayer.orders().listEventOrders("summer-gala");
String csv = seatlayer.orders().exportEventOrdersCsv("summer-gala");
seatlayer.orders().refundEventOrder(
    "summer-gala", "ord_1042", Map.of("amountMinor", 500), "refund-ord_1042");

seatlayer.holders().createHolderTransfer("holder-1042", Map.of(
    "ticketIds", List.of("tkt_1"),
    "toEmail", "friend@example.com"), null);
```

Request bodies are maps in the API's own field names. To send an explicit
`null`, such as clearing a booking fee, use a map that allows null values
(`LinkedHashMap`). The three CSV exports (`seasons().exportSeasonHoldersCsv`,
`seasons().exportSeasonOrdersCsv`, `orders().exportEventOrdersCsv`) return the
CSV text as a `String`. `seasons().deleteSeasonPlan` and
`events().deleteEventDiscountCode` return nothing: the API answers 204.

## Test vs live

Keys carry their own mode. `sk_test_…` keys can only touch test-mode events and `sk_live_…` only
live ones; crossing them returns `403 mode_mismatch`, surfaced as `SeatLayerAuthException` with
`isModeMismatch()`.

```java
SeatLayer seatlayer = new SeatLayer(System.getenv("SEATLAYER_SECRET_KEY"));
if ("production".equals(System.getenv("ENV")) && !"live".equals(seatlayer.mode())) {
    throw new IllegalStateException("Refusing to boot production against test-mode seating data.");
}
```

## Book reserved seats from Java

**Buyer picks seats in the browser.** Your frontend holds them; your backend confirms the price and
books. Never price from what the browser sent you: `retrieveHold` is authoritative.

```java
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

Map<String, Object> hold = seatlayer.inventory().retrieveHold(eventKey, holdId);
List<Map<String, Object>> items = (List<Map<String, Object>>) hold.get("items");
Set<String> currencies = items.stream()
    .map(item -> (String) item.get("currency"))
    .collect(Collectors.toSet());
if (currencies.size() != 1) {
    throw new IllegalStateException("A hold must use one currency");
}
String currency = currencies.iterator().next();
BigDecimal total = items.stream()
    .map(item -> new BigDecimal(item.get("unitPrice").toString())
        .multiply(new BigDecimal(item.getOrDefault("quantity", 1).toString())))
    .reduce(BigDecimal.ZERO, BigDecimal::add);
// … charge `total` in `currency` …
seatlayer.inventory().book(eventKey, holdId, charge.id());
```

**Your backend picks the seats.** Phone orders, box office, comps.

```java
// Payment already taken: book outright, so nothing is stranded if a second call fails.
seatlayer.inventory().bookBestAvailable(eventKey, 2, "phone-1183");

// Or name the seats yourself.
seatlayer.inventory().boxOfficeBook(eventKey, List.of("A-1", "A-2"), "comp-14");
```

## Guest lists and prices

Put named guests on an event and give each one a personal link to choose their seats. `guests()`
adds them one by one, from a file or from a tool that sends you rows, gives them seats, and tells
you what changed. The event says who may book: `guests` (only the people on its list) or `both`
(guests choose first, then everyone), with SeatLayer checkout or free bookings.

```java
Map<String, Object> created = seatlayer.events().create(Map.of(
    "chartId", chartId,
    "name", "Members evening",
    "bookingMode", "free",
    "whoCanBook", "guests"));
String eventKey = (String) ((Map<?, ?>) created.get("meta")).get("key");

seatlayer.guests().addEventGuests(eventKey, Map.of(
    "guests", List.of(Map.of("name", "Sarah", "email", "sarah@example.com", "seatsAllowed", 2)),
    "send", "email"), null);   // SeatLayer emails each new guest their link

Map<String, Object> chosen = seatlayer.guests().listEventGuests(eventKey, Map.of("status", "chosen"));
```

Change what an event's tickets cost, or give single seats their own price. The revision you last
read stops two writers overwriting each other.

```java
Map<String, Object> pricing = seatlayer.events().retrieveEventPricing(eventKey);
seatlayer.events().updateEventPricing(eventKey, Map.of(
    "expectedRevision", pricing.get("revision"),
    "categories", List.of(   // every category, once
        Map.of("key", "stalls", "price", 45),
        Map.of("key", "balcony", "price", 30))));
```

`events()` also has group discounts (`replaceEventGroupDiscounts`), group bookings
(`updateEventGroupBookings`), and the tickets scanned at the door (`listEventCheckIns`).
`inventory().listBookingChanges` lists each new booking and cancellation once, and
`inventory().putUpForResale` puts a booked seat back on the market.
`customers().createCustomerHandoff` signs your own members in to their SeatLayer pages.

## Private and partner sales

Channels reserve inventory for a partner, member group, presale, or other private allocation. A
buyer access session is short-lived and origin-bound, so the browser receives only the allocation
it is allowed to sell; your secret key remains on your server.

```java
seatlayer.channels().create(
        eventKey, "Venue members", null, null, null, "private", null, null);

seatlayer.channels().updateAssignments(
        eventKey, List.of("A-1", "A-2"), 1L, "ch_members", null, null);

Map<String, Object> access = seatlayer.channels().createBuyerAccessSession(
        eventKey,
        false,
        "https://members.example",
        List.of("ch_members"),
        null,
        2,
        null,
        null,
        null,
        null);
```

Pass the returned token to the buyer SDK. Trusted backend sale overloads accept `channelIds`, an
explicit privileged `ignoreChannelRestrictions` flag, and an audit `reason`.

## Listing and pagination

`list()` returns one `Page` plus a cursor. When you want everything, `listAll()` pages for you and
yields as you consume it. It is a lazy `Iterable` rather than a `List`, because the point of paginating
is to *not* hold an unbounded result set in memory.

```java
// One page, your own paging.
Page<Map<String, Object>> page = seatlayer.events().list(
    EventListOptions.builder().limit(50).build());
page.items();
page.nextCursor();   // Optional.empty() once exhausted

// Or let the SDK walk it.
for (Map<String, Object> event : seatlayer.events().listAll()) {
    sync(event);
}
```

Listing events includes live availability `counts` by default, which costs the server one
round-trip **per event**. `listAll()` turns them off automatically, since walking a whole catalogue is
exactly when you don't want that, and you can control it explicitly:

```java
seatlayer.events().list(EventListOptions.builder().limit(50).counts(false).build());
```

Add `.seriesKey("ser_1")` to list only the dates of one event series.

## Keeping a hold alive

When an order takes longer than the checkout window (an invoice, a phone sale), extend rather than
release and re-hold. Releasing first hands the seats to whoever is racing for them in between.

```java
try {
    seatlayer.inventory().extendHold(eventKey, holdId, 10 * 60_000L);
} catch (SeatLayerConflictException e) {
    // Gone, expired, or at its renewal cap: the buyer has to re-pick.
}
```

## Embedding the control room

Your secret key never reaches a browser. Mint a scoped token instead.

```java
Map<String, Object> session = seatlayer.sessions().createManageSession(
    eventKey,
    "https://box-office.yourplatform.com",
    List.of("event:view", "event:block"),
    3600);
```

`capabilities` is **required** by this SDK even though the raw API safely defaults an omitted list
to view-only (`event:view`). Keeping the argument required makes browser authority visible at every
call site. Grant the smallest set the page needs. `event:cancel` puts a booking back on sale; it
does not refund anyone. To refund an order that SeatLayer's checkout took, grant `event:refund`.

## Webhooks

Verify every delivery against the **raw** body. Re-serialising it changes the bytes and
verification will fail.

```java
import io.seatlayer.Webhook;
import io.seatlayer.WebhookVerificationException;

// Spring: declare the parameter as byte[], never a parsed object
@PostMapping("/webhooks/seatlayer")
public ResponseEntity<Void> handle(
        @RequestBody byte[] payload,
        @RequestHeader(value = "X-SeatLayer-Timed-Signature", required = false) String signature) {

    Map<String, Object> event;
    try {
        event = Webhook.verifyTimed(
            payload, signature, System.getenv("SEATLAYER_WEBHOOK_SECRET"));
    } catch (WebhookVerificationException e) {
        return ResponseEntity.status(401).build();
    }

    // SeatLayer sends an event again when your endpoint did not answer, so ignore
    // an occurrenceId you have already handled.
    if (alreadyProcessed((String) event.get("occurrenceId"))) {
        return ResponseEntity.ok().build();
    }

    process(event);
    return ResponseEntity.ok().build();
}
```

`Webhook.verifyTimed` refuses a delivery signed more than five minutes ago, so a captured one cannot
be sent to you again later. Pass a `Duration` as the last argument for another limit.
`Webhook.verify` still checks the older `X-SeatLayer-Signature` header, which has no time in it.
`webhooks().sendTest(webhookId)` sends a test delivery to your address and returns what it answered.

## Errors

```java
try {
    seatlayer.inventory().holdBestAvailable(eventKey, 6);
} catch (SeatLayerConflictException e) {
    if (e.isSoldOut()) {
        return showAlternativeDates();      // a business outcome, not a bug
    }
    throw e;
} catch (SeatLayerRateLimitException e) {
    return retryAfter(e.retryAfterSeconds());
} catch (SeatLayerAuthException e) {
    if (e.isModeMismatch()) {
        throw new IllegalStateException("Test key pointed at a live event, or the reverse.");
    }
    throw e;
}
```

Every exception carries `status()`, `code()`, `body()`, and `requestId()`. Quote the request id in
support requests. All are unchecked, so they do not force `throws` clauses through your call stack.

## Reliability

**When the API is slow or away.** The SDK sends a call again after a dropped connection, a time-out,
and a 408, 429 or 5xx answer. By default it sends it up to five times and waits about 0.5, 1, 2 and
4 seconds in between, or as long as `Retry-After` says (up to 60 seconds after a 429, up to 10 after
other answers). The first try of a read gets 5 seconds, because a server that is just starting can
keep one request waiting while it answers the next one at once. Every other try gets `timeout`, and
the whole call `totalTimeout`. Only the wait a 429 asks for may go past the default total; a total
you set yourself is never passed.

**What is safe to send again.**

| Call | After a lost answer or a 5xx |
| --- | --- |
| Reads | Sent again |
| The 52 changes with exact header replay (below), refunds among them | Sent again with the same `Idempotency-Key`. While the first try is still running, the SDK waits for its answer |
| `inventory().hold`, `inventory().holdBestAvailable` | Sent again with a key made for that call, so you get the hold the first try made. A hold with `replaceHoldId` is sent once |
| `inventory().book`, `inventory().bookLabels`, `inventory().boxOfficeBook` | Sent again: one `bookingRef` books each seat once |
| `seasons().bookSeasonHold`, `performanceGroups().bookHold`, `seasons().commitSeasonRenewalOffer`, `seasons().cancelSeasonBooking` | Sent again: your action id names the booking, the renewal or the cancel, so it is made once |
| `inventory().release` | Sent again |
| Every other change, and `request` with a change | Sent once |

A change that is sent once still goes out again when it never reached the API (the connection was
refused) and after a 429, because the API did nothing in both cases.

**When every try fails.** You get the last failure: a `SeatLayerException` with the API's `status()`
and `code()`, or a `SeatLayerConnectionException` when there was no usable answer. After a
`SeatLayerConnectionException` or a 5xx the change may still have been made. For the 52 changes the
error has `idempotencyKey()`: send the same call with that key to finish it. For a booking send the
same `bookingRef` again, and for a season or run booking the same action id too. For any other
change, read the state first.

**Exact header replay.** Fifty-two mutations use it:

- `charts().create`, `charts().copy`, `templates().instantiateTemplate`, `events().create`,
  `workspaces().create`, and `performanceGroups().create`
- 28 on `seasons()`: `createSeason`, `updateSeason`, `deleteSeason`, `createSeasonPlan`,
  `updateSeasonPlan`, `deleteSeasonPlan`, `publishSeason`, `duplicateSeasonToLive`,
  `createSeasonHolderImport`, `createSeasonHolderImportFromSeason`, `createSeasonRenewalOffers`,
  `createSeasonAmendment`, `createSeasonPerformances`, `attachSeasonPerformances`,
  `deleteSeasonPerformance`, `markSeasonPerformancePast`, `createSeasonCheckoutTest`,
  `replaceSeasonPackagePrices`, `replaceSeasonStandingAreas`, `replaceSeasonTables`,
  `createSeasonChannel`, `attachSeasonPlanPerformance`, `deleteSeasonPlanPerformance`,
  `refundSeasonOrder`, `cancelSeasonOrder`, `cancelSeasonOrderDate`, `refundSeasonPerformance`,
  `releaseSeasonLapsedOffers`, `createSeasonRenewalCheckout`, `setAsideSeasonBlock`, and
  `releaseSeasonBlock`
- `holders().updateHolder`, `holders().createHolderTransfer`, `holders().createHolderReturn`,
  `holders().createHolderRenewalCheckout`, `orders().refundEventOrder`, and
  `orders().cancelEventOrder`
- `eventSeries().createEventSeries`, `eventSeries().addEventSeriesDates`, and
  `eventSeries().updateEventSeries`
- `events().copy`, `guests().addEventGuests`, `guests().importEventGuests`,
  `guests().sendEventGuestLinks`, `guests().remindEventGuests`, and
  `guests().giveEventGuestsToPartner`

They generate an `Idempotency-Key` when absent and send that key on every try. Overloads
that accept a key let you provide a stable provisioning key instead; pass `null` to have one
generated.

```java
SeatLayer.builder()
    .secretKey(System.getenv("SEATLAYER_SECRET_KEY"))
    .maxRetries(5)                           // the most times one call is sent; 1 turns repeats off
    .timeout(Duration.ofSeconds(30))         // one try
    .totalTimeout(Duration.ofSeconds(60))    // the whole call, with every try and wait
    .build();
```

## Escape hatch

For surface this SDK does not wrap yet. Raw calls use the same auth and error mapping. Raw reads are
sent again like any read. Raw changes are sent once, because the SDK cannot know that an unknown
operation is safe to repeat:

```java
seatlayer.request("POST", "/v1/events/ev_1/some-new-route", null, Map.of("qty", 2));
```

## API surface

The client exposes these resources. Performance Groups cover runs, sessions, holds, and bookings;
Seasons cover catalogue, plan, sales, buyer-session, booking, renewal, occurrence, reporting,
outbox, and support operations.

| Resource | Methods |
| --- | --- |
| `charts()` | `list` `listAll` `create` `retrieve` `update` `delete` `copy` `archive` `unarchive` `publish` `createPanoramaManifestJob` `retrievePanoramaManifestJob` |
| `templates()` | `instantiateTemplate` |
| `events()` | `list` `listAll` `create` `retrieve` `retrieveConfigurationBinding` `updateConfigurationBinding` `update` `delete` `updateChart` `close` `reopen` `archive` `retrieveHoldTtl` `updateHoldTtl` `listTicketReleases` `updateTicketReleases` `closeTicketRelease` `retrieveReport` `retrieveLog` `retrieveEventBuyerCheckout` `replaceEventBuyerCheckout` `retrieveEventPaymentGateway` `replaceEventPaymentGateway` `retrieveEventSalesReadiness` `preflightEventSales` `transitionEventSales` `retrieveEventBookingFee` `replaceEventBookingFee` `listEventDiscountCodes` `createEventDiscountCode` `updateEventDiscountCode` `endEventDiscountCode` `deleteEventDiscountCode` `updatePoster` `deletePoster` `unarchive` `end` `copy` `retrieveEventPricing` `updateEventPricing` `listSeatPrices` `updateSeatPrices` `deleteSeatPrices` `listEventGroupDiscounts` `replaceEventGroupDiscounts` `retrieveEventGroupBookings` `updateEventGroupBookings` `listEventGroups` `sendGroupLeaderLink` `listEventCheckIns` |
| `guests()` | `addEventGuests` `listEventGuests` `retrieveEventGuest` `updateEventGuest` `deleteEventGuest` `rotateEventGuestLink` `importEventGuests` `retrieveEventGuestSummary` `exportEventGuestsCsv` `retrieveEventGuestGroups` `replaceEventGuestGroups` `createEventGuestParty` `updateEventGuestParty` `deleteEventGuestParty` `deleteEventGuestPartyMember` `sendEventGuestLinks` `remindEventGuests` `releaseEventGuestSeats` `replaceEventGuestSeats` `giveEventGuestSeats` `giveEventGuestsBestSeats` `giveEventGuestsToPartner` `listEventGuestHistory` `listEventGuestSources` `createEventGuestSource` `updateEventGuestSource` `deleteEventGuestSource` `retrieveEventGuestSourceSample` `rotateEventGuestSourceHook` `listGuestEvents` |
| `eventSeries()` | `createEventSeries` `listEventSeries` `retrieveEventSeries` `addEventSeriesDates` `updateEventSeries` |
| `orders()` | `listOrders` `retrieveOrder` `listOrderTickets` `listEventOrders` `retrieveEventOrder` `exportEventOrdersCsv` `refundEventOrder` `cancelEventOrder` `resendEventOrderTickets` |
| `holders()` | `listCustomers` `retrieveHolder` `updateHolder` `revokeHolderSessions` `listHolderSeasons` `listHolderTickets` `retrieveHolderTicket` `createHolderTransfer` `listHolderTransfers` `cancelHolderTransfer` `acceptHolderTransfer` `createHolderReturn` `createHolderRenewalCheckout` `declineHolderRenewalOffer` |
| `customers()` | `createCustomerHandoff` `revokeCustomerHandoffs` |
| `channels()` | `list` `create` `update` `updateAssignments` `listAllocation` `retrieveAccessPreview` `retrieveReport` `pause` `unpause` `archive` `createBuyerAccessSession` `listBuyerAccessSessions` `revokeBuyerAccessSession` `createAccessLink` `listAccessLinks` `rotateAccessLink` `revokeAccessLink` |
| `inventory()` | `hold` `holdBestAvailable` `bookBestAvailable` `extendHold` `retrieveHold` `release` `book` `bookLabels` `boxOfficeBook` `unbook` `block` `unblock` `unblockAll` `retrieveAvailability` `updateAvailability` `listBookings` `retrieveBooking` `blockBestAvailable` `putUpForResale` `removeFromResale` `listResaleListings` `retrieveResaleSummary` `listBookingChanges` |
| `sessions()` | `createManageSession` `revokeManageSession` `createDesignerSession` `revokeDesignerSession` |
| `webhooks()` | `list` `create` `update` `delete` `listDeliveries` `sendTest` `rotateSecret` `replayDelivery` |
| `workspaces()` | `list` `create` `retrieve` `update` `updateDefaultRegion` |
| `performanceGroups()` | `list` `create` `retrieve` `delete` `activate` `close` `retrieveLifecycle` `createBuyerAccessSession` `listBuyerAccessSessions` `revokeBuyerAccessSession` `retrieveHold` `bookHold` `retrieveBooking` `update` |
| `seasons()` | 104 operations for catalogue and Plan lifecycle, performances, package prices, standing areas, whole tables, sales channels and their private links, sales windows, checkout tests, buyer access and booking, holders and holder imports, Season orders, renewals, hosted renewals and renewal checkouts, occurrence returns and amendments, bulk refunds, lapsed offer releases and jobs, reports and CSV exports, audit, outbox, and support export |

The client itself has `retrieveMe()`, which checks the key and reads what it belongs to, and
`ready()`.

Full reference: [SeatLayer Java server SDK guide](https://docs.seatlayer.io/server-sdk/java/)

## Frequently asked questions

### What does the SeatLayer API do for a ticketing platform?

SeatLayer gives your Java backend one API for seating charts, live seat holds, booking, box office
sales and season tickets, with official SDKs in Node.js, Python, PHP, Java, Go, Ruby and .NET.
Buyers pick seats on the same SeatLayer map on the web, iOS, Android, Flutter and React Native, and
your server books what they hold with your own order id, so a retried booking never sells a seat
twice. You pay only for sold seats: 100 a month are free, then 10¢ down to 5¢ a seat, with no
subscription, and holds and test mode cost nothing. Its measured results are under Scale evidence
below.

### How much does the SeatLayer API cost?

Building and testing is free: test mode has no time limit, needs no card and uses no credits. Live,
with your own checkout, you pay one credit per confirmed sold seat: the first 100 sold seats each
month are free, then 10¢ down to 5¢ a seat, with no subscription, and purchased credits never
expire. Designing charts, showing the map, holds and releases never use a credit. An event that
sells through SeatLayer's checkout costs $0.50 per ticket instead, and your first 25 tickets are
free.

### How do I book seats from Java?

Create a client with your secret key, read the buyer's hold with `inventory().retrieveHold(...)` to
get the real seats and prices, take the payment, then call
`inventory().book(eventKey, holdId, bookingRef)` with your own order id as `bookingRef`. For phone
orders, the box office and comps, `inventory().bookBestAvailable(...)` picks and books the best available seats in one call, with no browser involved. Keep that `bookingRef` for the order: it finds the
booking again in `inventory().listBookings(...)` and cancels it with `inventory().unbook(...)`.

### How do I stop two buyers taking the same seat?

In the SeatLayer picker, a buyer's seats are held when they go to checkout; with the headless `SeatingChart`, your page calls `hold()`. The hold keeps those seats for that buyer for a set time, which you can change
per event, and every other buyer sees them taken. Your server reads the hold with
`inventory().retrieveHold(...)`, charges from the prices it returns rather than anything the browser
sent, and books it; `inventory().extendHold(...)` gives a slow checkout more time without letting
the seats go. If a booking call times out, check `inventory().listBookings(...)` for that `bookingRef`, or repeat the exact same
booking with the same hold and `bookingRef`: seats already booked under it are not sold again,
though the repeat can return an empty booked list.

### Can I use my own payment provider?

Yes. Nothing in this SDK takes a payment: your server charges the hold's total through the provider
you already use, then books the seats with your order id as `bookingRef`, and SeatLayer never
touches the money. If you would rather SeatLayer run the checkout for an event
(`events().replaceEventBuyerCheckout(...)`), buyers pay through one of 14 payment gateways,
including Stripe, PayPal and Square, straight into your own account.

### How do I sell season tickets and renewals through an API?

The season API is in this SDK: `seatlayer.seasons()` has all 104 season operations. You create a
season from its dates with `createSeason`, the buyer chooses one seat in the browser `SeasonPicker`
and the season hold takes it on every date at once, and your server books it with `bookSeasonHold`;
for the next season, `createSeasonRenewalOffers` offers each holder the same seat.
`setAsideSeasonBlock` sets season seats aside on every date before sales open, and with your own
checkout each season seat uses one SDK credit per date, like any other sold seat.

### Does it work with Spring and Kotlin?

Yes. For webhooks, declare the Spring handler parameter as `@RequestBody byte[]` so `Webhook.verify`
gets the raw body, never a parsed object. The library needs Java 17 or newer, works the same from
Kotlin, and uses the JDK's HTTP client and HMAC classes, so it never forces a Jackson or OkHttp
version on your build. Its exceptions are unchecked, so they add no `throws` clauses to your code.

## Continue your Java integration

- [Follow the Java server SDK guide](https://docs.seatlayer.io/server-sdk/java/)
  for installation, authentication, and the full hold-to-booking flow.
- [Handle errors, retries, and safe booking repeats](https://docs.seatlayer.io/server-sdk/reliability/)
  before connecting a production order flow.
- [Verify SeatLayer webhooks](https://docs.seatlayer.io/server-sdk/webhooks/)
  to react to holds, expiry, and bookings on your server.
- [Browse the SeatLayer server API reference](https://docs.seatlayer.io/server-api/events/)
  for every endpoint behind this SDK.
- [Generate clients from the SeatLayer OpenAPI description](https://docs.seatlayer.io/openapi.json)
  or explore the raw API surface.
- [Point AI coding agents at the SeatLayer docs index](https://docs.seatlayer.io/llms.txt)
  (`llms.txt`) for an agent-readable map of the documentation.
- [Explore every SeatLayer SDK on GitHub](https://github.com/seatlayer)
  across web, mobile, and server.
- [Season ticket API guide](https://seatlayer.io/guides/season-ticket-api/): build a season end to end.
- [Box office](https://seatlayer.io/box-office/): sell at the counter from the same live seats.
- [SDK and API overview](https://seatlayer.io/developers/) and [pricing](https://seatlayer.io/pricing/).

## SeatLayer SDK ecosystem

| Surface | Package or source |
|---|---|
| JavaScript | [`@seatlayer/js`](https://www.npmjs.com/package/@seatlayer/js) |
| React | [`@seatlayer/react`](https://www.npmjs.com/package/@seatlayer/react) |
| Vue | [`@seatlayer/vue`](https://www.npmjs.com/package/@seatlayer/vue) |
| Angular | [`@seatlayer/angular`](https://www.npmjs.com/package/@seatlayer/angular) |
| React Native | [`@seatlayer/react-native`](https://www.npmjs.com/package/@seatlayer/react-native) |
| iOS | [`seatlayer-ios`](https://github.com/seatlayer/seatlayer-ios) |
| Flutter | [`seatlayer`](https://pub.dev/packages/seatlayer) |
| Android | [`seatlayer-android`](https://github.com/seatlayer/seatlayer-android) |
| Server SDKs | [Node.js, Python, PHP, Ruby, .NET, Java, and Go](https://docs.seatlayer.io/server-sdk/install/) |
| Node.js (server) | [`@seatlayer/server`](https://www.npmjs.com/package/@seatlayer/server) |
| Python (server) | [`seatlayer`](https://pypi.org/project/seatlayer/) |
| PHP (server) | [`seatlayer/seatlayer-php`](https://packagist.org/packages/seatlayer/seatlayer-php) |
| Ruby (server) | [`seatlayer`](https://rubygems.org/gems/seatlayer) |
| .NET (server) | [`SeatLayer`](https://www.nuget.org/packages/SeatLayer) |
| Java (server) | [`io.seatlayer:seatlayer-java`](https://central.sonatype.com/artifact/io.seatlayer/seatlayer-java) (this artifact) |
| Go (server) | [`github.com/seatlayer/seatlayer-go`](https://pkg.go.dev/github.com/seatlayer/seatlayer-go) |

## Scale evidence

Benchmarked on public 100,000-, 150,000- and 200,000-seat venue fixtures on 15 September 2026: 200,000 seats chart-ready in 1.95 s, desktop, local production build. For stadium-size on-sales, SeatLayer Enterprise adds a virtual waiting room inside your own page. In a full-scale benchmark on 15 December 2026, 100,000 buyers arrived for one 36,000-seat event within 11 minutes, with zero server errors. Method, fixtures and run files: https://github.com/seatlayer/seatlayer-performance. Live 200,000-seat stadium demo: https://app.seatlayer.io/demo/play/century-stadium-200k.

## Development

```bash
mvn verify   # compile, test, and build the main/sources/javadoc jars
```

Publishing to Maven Central is documented in [RELEASE.md](RELEASE.md). Signing lives in a
`release` profile, so an ordinary `mvn verify` needs no GPG key.

## License

MIT
