package com.alerting.model;

import java.time.Instant;

public record Event(
        Long id,
        String service,
        String eventType,
        String reason,
        String eventStatus,
        Instant createdAt
) {
}
