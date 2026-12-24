package io.seatlayer;

import java.util.Map;

/**
 * Signs customers in to your ticket site from your own website, and out again.
 */
public final class Customers {

    private final SeatLayerHttpClient http;

    Customers(SeatLayerHttpClient http) {
        this.http = http;
    }

    /**
     * Makes a one-use link that signs a customer in to your ticket site.
     *
     * <p>Send only an email address your own site has confirmed. The link works once, for 60
     * seconds.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param params the request body: {@code email}, and optionally {@code name}, {@code memberId},
     *     {@code returnPath} and {@code host}
     * @return the decoded response
     */
    public Map<String, Object> createCustomerHandoff(Map<String, Object> params) {
        return http.post("/v1/customer-handoffs", params);
    }

    /**
     * Signs a customer out of your ticket site and ends their unused links.
     *
     * <p>Name the customer by {@code memberId} or by {@code email}.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param params the request body: any of {@code memberId} and {@code email}
     * @return the decoded response
     */
    public Map<String, Object> revokeCustomerHandoffs(Map<String, Object> params) {
        return http.post("/v1/customer-handoffs/revoke", params);
    }
}
