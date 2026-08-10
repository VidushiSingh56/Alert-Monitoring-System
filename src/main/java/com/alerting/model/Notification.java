package com.alerting.model;

import java.time.Instant;
import java.util.List;

public record Notification(
        Long id,
        long alertId,
        String message,
        Instant createdAt,
        List<NotificationDelivery> deliveries
) {

    /** Convenience constructor when delivery details are not loaded. */
    public Notification(Long id, long alertId, String message, Instant createdAt) {
        this(id, alertId, message, createdAt, List.of());
    }
}
