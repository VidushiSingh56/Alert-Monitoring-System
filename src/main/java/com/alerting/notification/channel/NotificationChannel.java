package com.alerting.notification.channel;

/**
 * A pluggable notification delivery channel. Implementations are registered in
 * {@link com.alerting.notification.NotificationDispatcher} and are invoked from
 * dedicated delivery worker threads — never from the event consumer.
 */
public interface NotificationChannel {

    /** Stable channel identifier, persisted in notification_deliveries.channel. */
    String id();

    /** Whether this channel has enough configuration to attempt delivery. */
    boolean isConfigured();

    /**
     * Attempts to deliver the message.
     *
     * @throws NotificationChannelException on failure; the {@code retryable} flag
     *                                      tells the dispatcher whether to retry.
     */
    DeliveryResult send(NotificationMessage message) throws NotificationChannelException;

    /** Releases any held resources (e.g. HTTP clients). */
    default void close() {
    }
}
