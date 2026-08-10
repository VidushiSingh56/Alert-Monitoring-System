package com.alerting.notification.channel;

/**
 * Thrown when a channel fails to deliver a message.
 *
 * <p>Failure classification:
 * <ul>
 *   <li>{@code retryable = true} for transient failures the dispatcher should
 *       retry (network errors, timeouts, HTTP 5xx, HTTP 429).</li>
 *   <li>{@code retryable = false} for permanent failures (bad/revoked webhook,
 *       malformed payload) that must not burn the retry budget.</li>
 * </ul>
 *
 * @param httpStatus          the HTTP status code that caused the failure, or -1
 *                            when the failure was not HTTP (e.g. timeout or I/O).
 * @param suggestedRetryDelay preferred delay in millis before retrying (e.g. from
 *                            a {@code Retry-After} header), or -1 for the standard
 *                            exponential backoff.
 */
public class NotificationChannelException extends Exception {

    private final boolean retryable;
    private final int httpStatus;
    private final long suggestedRetryDelay;

    public NotificationChannelException(boolean retryable, int httpStatus, long suggestedRetryDelay,
                                        String message, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
        this.httpStatus = httpStatus;
        this.suggestedRetryDelay = suggestedRetryDelay;
    }

    public NotificationChannelException(boolean retryable, int httpStatus, String message) {
        this(retryable, httpStatus, -1, message, null);
    }

    public NotificationChannelException(boolean retryable, int httpStatus, long suggestedRetryDelay, String message) {
        this(retryable, httpStatus, suggestedRetryDelay, message, null);
    }

    public boolean isRetryable() {
        return retryable;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    /** Retry delay hint in millis, or -1 to use the standard backoff schedule. */
    public long getSuggestedRetryDelay() {
        return suggestedRetryDelay;
    }
}
