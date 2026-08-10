package com.alerting.model;

import java.time.Instant;

/**
 * Delivery attempt state for a single (notification, channel) pair. One row
 * accumulates retries: attemptCount increments on each failure, status is
 * SENT once a channel accepts the message, FAILED once retries are exhausted.
 */
public record NotificationDelivery(
        Long id,
        long notificationId,
        String channel,
        String status,
        int attemptCount,
        String lastError,
        Instant createdAt,
        Instant updatedAt,
        Instant deliveredAt
) {
}
