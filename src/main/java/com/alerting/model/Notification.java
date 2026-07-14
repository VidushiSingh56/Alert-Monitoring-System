package com.alerting.model;

import java.time.Instant;

public record Notification(
        Long id,
        long alertId,
        String message,
        Instant createdAt
) {
}
