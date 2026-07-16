package com.alerting.model;

import java.time.Instant;
import java.util.UUID;

public record Event(
        Long id,
        UUID eventId,
        String service,
        String eventType,
        String reason,
        String eventStatus,
        Instant createdAt
) {
}
