package io.seatlayer;

/**
 * The request got no usable answer: DNS, TLS, a dropped connection, or no answer in time. A
 * change may still have been made.
 */
public class SeatLayerConnectionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private String idempotencyKey;

    SeatLayerConnectionException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * The key the failed call carried, or {@code null} when it was not one the API replays. Send
     * the same call with this key to finish it: the API does it at most once.
     */
    public String idempotencyKey() {
        return idempotencyKey;
    }

    void setIdempotencyKey(String value) {
        this.idempotencyKey = value;
    }
}
