package io.seatlayer;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * When one call goes out again, and how long it waits first.
 *
 * <p>Kept apart from the transport so the rules can be read in one place. Every SeatLayer
 * server SDK follows the same ones. Times are in seconds.
 */
final class Retry {

    /** What sending a call again can do. */
    enum Repeat {
        /** It could happen twice, so it is sent again only when the API certainly did not act on it. */
        ONCE,
        /** Nothing. A read changes nothing. */
        READ,
        /** Nothing. The API answers a known {@code Idempotency-Key} with the first answer. */
        HEADER_REPLAY,
        /**
         * Nothing. The request itself names what it did: a booking reference, a hold's own key,
         * the hold to release.
         */
        SAFE
    }

    /**
     * The limits of a client.
     *
     * @param tries the most times one call is sent
     * @param timeout the time limit of one try
     * @param chosenTotal the time limit of the whole call, or {@code null} for the default. Only
     *     the wait a 429 asks for may go past the default, and nothing goes past a chosen one.
     */
    record Limits(int tries, Duration timeout, Duration chosenTotal) {

        double total() {
            Duration longer = timeout.compareTo(DEFAULT_TOTAL) > 0 ? timeout : DEFAULT_TOTAL;
            return seconds(chosenTotal != null ? chosenTotal : longer);
        }
    }

    private static final Duration DEFAULT_TOTAL = Duration.ofSeconds(60);

    /** The wait before the second try. It doubles with every further try. */
    private static final double FIRST_WAIT = 0.5;
    private static final double LONGEST_BACKOFF = 8;

    /** A rate limit that names no wait. */
    private static final double RATE_LIMIT_WAIT = 1;

    /**
     * The longest Retry-After the client sleeps through on its own. A rate-limit window rolls
     * over within a minute. A longer wait goes back to the caller as the exception, which
     * carries the number, instead of blocking a request handler for it.
     */
    private static final double MAX_RATE_LIMIT_WAIT = 60;
    private static final double MAX_UNAVAILABLE_WAIT = 10;

    /**
     * The first try of a read gets this long, then a second one goes out with the full time
     * limit. A server that is just starting can keep one request waiting for many seconds while
     * it answers the next one at once.
     */
    private static final double FIRST_READ_TIMEOUT = 5;

    /** A try with less time than this left is not worth starting. */
    private static final double SHORTEST_TRY = 1;

    private final Repeat repeat;
    private final Limits limits;
    private final boolean cutFirstRead;
    private final long started = System.nanoTime();
    private double total;
    private int sent;

    /** Tries that got no usable answer. An answer that the first try is still running is not one. */
    private int failures;
    private int stillRunning;
    private SeatLayerException crashed;

    Retry(Repeat repeat, Limits limits, boolean cutFirstRead) {
        this.repeat = repeat;
        this.limits = limits;
        this.cutFirstRead = cutFirstRead && repeat == Repeat.READ;
        this.total = limits.total();
    }

    /** Counts one more try and returns its time limit. */
    Duration start() {
        sent++;
        double limit = Math.min(seconds(limits.timeout()), left());
        if (cutFirstRead && sent == 1 && !isLastTry()) {
            limit = Math.min(limit, FIRST_READ_TIMEOUT);
        }
        // More than nothing even when the time is up: the first try always goes out.
        return Duration.ofMillis(Math.max(1, Math.round(limit * 1000)));
    }

    /** The answer to a call that was sent more than once may be about an earlier try. */
    boolean isRepeated() {
        return sent > 1;
    }

    /** The wait before the next try after a failed connection, or {@code null} to give up. */
    Double afterConnectionError(boolean neverSent) {
        boolean again = !isLastTry() && (repeat != Repeat.ONCE || neverSent);
        failures++;
        return again ? affordable(withJitter(backoff(failures))) : null;
    }

    /**
     * The wait before the next try after an error answer, or {@code null} to give up.
     *
     * @throws SeatLayerException an earlier error that says more than this one
     */
    Double afterApiError(SeatLayerException error, Double retryAfter) {
        if (repeat == Repeat.HEADER_REPLAY && "idempotency_in_progress".equals(error.code())) {
            // An earlier try is still running, and its answer will be this call's answer. After
            // a 500 nothing is running any more: the 500 is the news.
            if (crashed != null) {
                throw crashed;
            }
            stillRunning++;
            return affordable(answerWait(error.status(), Math.min(stillRunning, 4), retryAfter));
        }

        boolean again = !isLastTry() && isWorthwhile(error);
        failures++;
        if (error.status() == 500) {
            crashed = error;
        }
        Double wait = again ? answerWait(error.status(), failures, retryAfter) : null;
        if (wait != null && error.status() == 429 && limits.chosenTotal() == null) {
            total += wait;
        }
        return affordable(wait);
    }

    private boolean isLastTry() {
        return failures >= limits.tries() - 1;
    }

    /**
     * 429 and 5xx are transient by definition. A 4xx is the API saying the request itself is
     * wrong, and sending it again only delays the error the caller needs to see.
     */
    private boolean isWorthwhile(SeatLayerException error) {
        // A refused call did nothing, whatever it was.
        if (error.status() == 429) {
            return true;
        }
        // After any other failure a call that could happen twice is not repeated.
        if (repeat == Repeat.ONCE) {
            return false;
        }
        // The API knows when even the same key must not be sent again.
        if (repeat == Repeat.HEADER_REPLAY && Boolean.FALSE.equals(error.body().get("retryable"))) {
            return false;
        }
        return error.status() == 408 || (error.status() >= 500 && error.status() < 600);
    }

    /** Null when the API asked for more than the client waits. */
    private static Double answerWait(int status, int failures, Double retryAfter) {
        double own = backoff(failures);
        if (retryAfter == null) {
            return withJitter(status == 429 ? Math.max(own, RATE_LIMIT_WAIT) : own);
        }
        double longest = status == 429 ? MAX_RATE_LIMIT_WAIT : MAX_UNAVAILABLE_WAIT;
        return retryAfter <= longest ? withJitter(Math.max(own, retryAfter)) : null;
    }

    private Double affordable(Double wait) {
        return wait != null && left() - wait >= SHORTEST_TRY ? wait : null;
    }

    private double left() {
        return total - (System.nanoTime() - started) / 1e9;
    }

    private static double backoff(int failures) {
        return Math.min(LONGEST_BACKOFF, FIRST_WAIT * Math.pow(2, failures - 1));
    }

    /**
     * Up to a quarter longer, at most a second, so clients that failed at the same moment do
     * not come back at the same moment.
     */
    private static Double withJitter(double wait) {
        return wait + ThreadLocalRandom.current().nextDouble() * Math.min(wait / 4, 1);
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }
}
