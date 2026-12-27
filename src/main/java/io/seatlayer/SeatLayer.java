package io.seatlayer;

import java.time.Duration;
import java.util.Map;
import java.util.function.DoubleConsumer;

/**
 * The SeatLayer client.
 *
 * <p>Secret-key only. This class must never run anywhere a ticket buyer can reach it —
 * browser surfaces get short-lived scoped tokens minted via {@link #sessions()}.
 *
 * <pre>{@code
 * SeatLayer seatlayer = new SeatLayer(System.getenv("SEATLAYER_SECRET_KEY"));
 * Map<String, Object> held = seatlayer.inventory().holdBestAvailable("summer-gala", 4);
 * }</pre>
 */
public final class SeatLayer {

    private final SeatLayerHttpClient http;
    private final Charts charts;
    private final Channels channels;
    private final Customers customers;
    private final Events events;
    private final EventSeries eventSeries;
    private final Guests guests;
    private final Holders holders;
    private final Inventory inventory;
    private final Orders orders;
    private final PerformanceGroups performanceGroups;
    private final Seasons seasons;
    private final Sessions sessions;
    private final Templates templates;
    private final Webhooks webhooks;
    private final Workspaces workspaces;

    public SeatLayer(String secretKey) {
        this(builder().secretKey(secretKey));
    }

    private SeatLayer(Builder builder) {
        this.http = new SeatLayerHttpClient(
                builder.secretKey,
                builder.baseUrl,
                new Retry.Limits(builder.maxRetries, builder.timeout, builder.totalTimeout),
                builder.transport,
                builder.sleeper);
        this.charts = new Charts(http);
        this.channels = new Channels(http);
        this.customers = new Customers(http);
        this.events = new Events(http);
        this.eventSeries = new EventSeries(http);
        this.guests = new Guests(http);
        this.holders = new Holders(http);
        this.inventory = new Inventory(http);
        this.orders = new Orders(http);
        this.performanceGroups = new PerformanceGroups(http);
        this.seasons = new Seasons(http);
        this.sessions = new Sessions(http);
        this.templates = new Templates(http);
        this.webhooks = new Webhooks(http);
        this.workspaces = new Workspaces(http);
    }

    public static Builder builder() {
        return new Builder();
    }

    public Charts charts() {
        return charts;
    }

    /** Private allocations, reporting, and origin-bound buyer access. */
    public Channels channels() {
        return channels;
    }

    /**
     * Sign-in links that take your own members to your ticket site.
     *
     * @return the customers resource
     */
    public Customers customers() {
        return customers;
    }

    public Events events() {
        return events;
    }

    /**
     * Event series: dated events planned from one schedule and changed together.
     *
     * @return the event series resource
     */
    public EventSeries eventSeries() {
        return eventSeries;
    }

    /**
     * Guest lists: the people invited to an event and how they choose their seats.
     *
     * @return the guests resource
     */
    public Guests guests() {
        return guests;
    }

    /**
     * Season ticket holders, their tickets and transfers, and the customer list.
     *
     * @return the holders resource
     */
    public Holders holders() {
        return holders;
    }

    public Inventory inventory() {
        return inventory;
    }

    /**
     * Orders across events and seasons, and one event's orders, refunds and cancellations.
     *
     * @return the orders resource
     */
    public Orders orders() {
        return orders;
    }

    /** Fixed multi-performance lifecycle and host-side booking coordination. */
    public PerformanceGroups performanceGroups() {
        return performanceGroups;
    }

    /** Fixed Renewable Season catalogue, lifecycle, renewal, and support operations. */
    public Seasons seasons() {
        return seasons;
    }

    public Sessions sessions() {
        return sessions;
    }

    /** Published catalog templates that can be materialized as chart drafts. */
    public Templates templates() {
        return templates;
    }

    public Webhooks webhooks() {
        return webhooks;
    }

    public Workspaces workspaces() {
        return workspaces;
    }

    /** {@code "live"} or {@code "test"}, derived from the key prefix. */
    public String mode() {
        return http.mode();
    }

    /** Dependency-aware readiness probe. */
    public Map<String, Object> ready() {
        return http.get("/health/ready");
    }

    /** Dependency-aware readiness probe with the Durable Object check enabled on demand. */
    public Map<String, Object> ready(boolean deep) {
        return http.get("/health/ready", deep ? Map.of("deep", "1") : Map.of());
    }

    /**
     * Checks the secret key and reads the organization, mode and scopes it belongs to.
     *
     * @return the decoded response
     */
    public Map<String, Object> retrieveMe() {
        return http.get("/v1/me");
    }

    /**
     * Escape hatch for surface this SDK does not wrap yet. Reads retain transport
     * retries; raw mutations are sent once without an Idempotency-Key.
     */
    public Map<String, Object> request(
            String method, String path, Map<String, Object> query, Map<String, Object> body) {
        return http.request(method, path, query, body);
    }

    /** Builder for base URL, retries, timeout, and a custom transport. */
    public static final class Builder {
        private String secretKey;
        private String baseUrl = SeatLayerHttpClient.DEFAULT_BASE_URL;
        private int maxRetries = SeatLayerHttpClient.DEFAULT_MAX_RETRIES;
        private Duration timeout = SeatLayerHttpClient.DEFAULT_TIMEOUT;
        private Duration totalTimeout;
        private SeatLayerHttpClient.Transport transport;
        private DoubleConsumer sleeper;

        public Builder secretKey(String value) {
            this.secretKey = value;
            return this;
        }

        public Builder baseUrl(String value) {
            this.baseUrl = value;
            return this;
        }

        /** The most times one call is sent, the first time included. Default 5. */
        public Builder maxRetries(int value) {
            this.maxRetries = value;
            return this;
        }

        /** The time limit of one try. Default 30 seconds. */
        public Builder timeout(Duration value) {
            this.timeout = moreThanNothing(value);
            return this;
        }

        /**
         * The time limit of the whole call, with every try and every wait. Default 60 seconds,
         * or the limit of one try when you made that longer.
         */
        public Builder totalTimeout(Duration value) {
            this.totalTimeout = moreThanNothing(value);
            return this;
        }

        private static Duration moreThanNothing(Duration value) {
            if (value.isZero() || value.isNegative()) {
                throw new IllegalArgumentException("A time limit must be more than zero: " + value);
            }
            return value;
        }

        Builder transport(SeatLayerHttpClient.Transport value) {
            this.transport = value;
            return this;
        }

        /** Called with the seconds to wait before a next try, in place of sleeping. */
        Builder sleeper(DoubleConsumer value) {
            this.sleeper = value;
            return this;
        }

        public SeatLayer build() {
            return new SeatLayer(this);
        }
    }
}
