package io.seatlayer;

import static io.seatlayer.SeatLayerHttpClient.body;
import static io.seatlayer.SeatLayerHttpClient.encode;

import java.util.List;
import java.util.Map;

/** Manage webhook subscriptions. To VERIFY a delivery, see {@link Webhook}. */
public final class Webhooks {

    private final SeatLayerHttpClient http;

    Webhooks(SeatLayerHttpClient http) {
        this.http = http;
    }

    public Map<String, Object> list() {
        return http.get("/v1/webhooks");
    }

    public Map<String, Object> create(String url, List<String> events) {
        return http.post("/v1/webhooks", body("url", url, "events", events));
    }

    public Map<String, Object> update(String webhookId, Map<String, Object> fields) {
        return http.patch("/v1/webhooks/" + encode(webhookId), fields);
    }

    public Map<String, Object> delete(String webhookId) {
        return http.delete("/v1/webhooks/" + encode(webhookId));
    }

    /**
     * Sends a test delivery and reads what your address answered, in {@code test}.
     *
     * <p>A webhook that waits for its first test, or that SeatLayer paused after too many failures,
     * turns on when the test works.
     *
     * <p>This is {@code verifyWebhook} in the API reference. {@link Webhook} has the methods that
     * check a delivery's signature.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param webhookId the webhook id
     * @return the decoded response
     */
    public Map<String, Object> sendTest(String webhookId) {
        return http.post("/v1/webhooks/" + encode(webhookId) + "/verify");
    }

    /**
     * Replaces a webhook's signing secret.
     *
     * <p>The new secret is returned once; the webhook and its history stay as they are.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param webhookId the webhook id
     * @return the decoded response
     */
    public Map<String, Object> rotateSecret(String webhookId) {
        return http.post("/v1/webhooks/" + encode(webhookId) + "/rotate-secret");
    }

    public Map<String, Object> listDeliveries(String webhookId) {
        return http.get("/v1/webhooks/" + encode(webhookId) + "/deliveries");
    }

    public Map<String, Object> listDeliveries(
            String webhookId, Integer limit, String status, Long before) {
        return http.get(
                "/v1/webhooks/" + encode(webhookId) + "/deliveries",
                body("limit", limit, "status", status, "before", before));
    }

    /**
     * Sends one stored delivery again, to its own webhook only.
     *
     * <p>Single attempt, never retried automatically.
     *
     * @param webhookId the webhook id
     * @param deliveryId the delivery id
     * @return the decoded response
     */
    public Map<String, Object> replayDelivery(String webhookId, String deliveryId) {
        return http.post(
                "/v1/webhooks/" + encode(webhookId) + "/deliveries/" + encode(deliveryId)
                        + "/retry");
    }
}
